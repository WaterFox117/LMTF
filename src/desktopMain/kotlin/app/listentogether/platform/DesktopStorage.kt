package app.listentogether.platform

import app.listentogether.core.Log
import app.listentogether.core.Storage
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Windows / Linux / macOS 的用户目录与缓存。
 *
 * 关键点：某些环境下 %APPDATA% 不可写（受限令牌、漫游目录重定向、杀软拦截等），
 * 以前这里直接抛异常且异常被上层 runCatching 吞掉，表现为「登录后重启要重新扫码」「点播放没反应」。
 * 现在启动时逐个探测候选目录，选第一个真正能写的，并把选择结果写进日志。
 */
class DesktopStorage : Storage {

    private val probeNotes = mutableListOf<String>()
    private val exeDir: Path? = desktopAppBaseDir()?.toPath()
    /** 便携版 zip 根目录放一个 portable.flag，数据固定写到同目录的 userdata。 */
    private val portableMode: Boolean = exeDir?.resolve("portable.flag")?.let { Files.isRegularFile(it) } ?: false
    private val dataDirPointer: Path? = exeDir?.resolve("data_dir.txt")
    private val cacheDirPointer: Path? = exeDir?.resolve("cache_dir.txt")
    /** 读配置时是否还允许回退到旧目录；便携版和自定义目录明确指定后就不再跨目录找登录态。 */
    private var explicitRoot: Boolean = false
    private val root: Path = pickRoot()
    /** 安装器写入的 cache_dir.txt（非便携模式且目录可写时作为初始默认缓存位置）。 */
    private val installerCacheRoot: Path? = resolveInstallerCacheDir()

    @Volatile
    private var customCacheRoot: Path? = null

    @Volatile
    private var useBuiltInDefaultCache: Boolean = false

    private val cacheDirLock = Any()

    @Volatile
    private var verifiedCacheDir: Path? = null

    private fun activeCacheDir(): Path = when {
        customCacheRoot != null -> customCacheRoot!!
        !useBuiltInDefaultCache && installerCacheRoot != null -> installerCacheRoot
        else -> root.resolve("cache")
    }

    init {
        val logFile = runCatching { root.resolve("app.log") }.getOrNull()
        Log.sink = { line -> appendLine(logFile, line) }
        Log.i("DesktopStorage root=$root")
        probeNotes.forEach { Log.i("storage probe: $it") }
        Log.i("env APPDATA=${System.getenv("APPDATA")} LOCALAPPDATA=${System.getenv("LOCALAPPDATA")} user.home=${System.getProperty("user.home")}")
    }

    override fun appDir(): String = root.toString()

    override fun readText(name: String): String? {
        val file = root.resolve(name)
        if (!Files.isRegularFile(file)) {
            // 旧版本把数据写在临时目录 / 其他候选目录时再回退；便携版或自定义目录不跨目录找。
            if (explicitRoot) return null
            val alt = fallbackRoots().map { it.resolve(name) }.firstOrNull { Files.isRegularFile(it) }
            if (alt == null) return null
            return runCatching { Files.readString(alt, StandardCharsets.UTF_8) }.getOrNull()
        }
        return runCatching { Files.readString(file, StandardCharsets.UTF_8) }.getOrNull()
    }

    override fun writeText(name: String, text: String) {
        Files.createDirectories(root)
        val target = root.resolve(name)
        val tmp = root.resolve("$name.tmp")
        Files.writeString(tmp, text, StandardCharsets.UTF_8)
        runCatching {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }.onFailure {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    override fun cacheDir(): String = activeCacheDir().toString()

    override fun isDefaultCacheDir(): Boolean = activeCacheDir().normalize() == root.resolve("cache").normalize()

    override fun setCacheDir(path: String): Boolean {
        val raw = path.trim()
        if (raw.equals(Storage.DEFAULT_CACHE_DIR, ignoreCase = true)) {
            customCacheRoot = null
            useBuiltInDefaultCache = true
            verifiedCacheDir = null
            Log.i("cacheDir 恢复内置默认：${activeCacheDir()}")
            return true
        }
        if (raw.isEmpty()) {
            customCacheRoot = null
            useBuiltInDefaultCache = false
            verifiedCacheDir = null
            Log.i("cacheDir 恢复默认：${activeCacheDir()}")
            return true
        }
        val expanded = expandEnv(raw)
        val candidate = runCatching { Path.of(expanded).toAbsolutePath().normalize() }.getOrNull() ?: return false
        val err = probeError(candidate)
        if (err != null) {
            Log.e("自定义缓存目录不可写 $candidate（$err）")
            return false
        }
        customCacheRoot = candidate
        useBuiltInDefaultCache = false
        verifiedCacheDir = candidate
        Log.i("cacheDir 切换为：$candidate")
        return true
    }

    override fun cachePath(name: String): String {
        val cache = runCatching {
            val dir = activeCacheDir()
            if (verifiedCacheDir == dir && Files.isDirectory(dir)) {
                dir
            } else {
                synchronized(cacheDirLock) {
                    if (verifiedCacheDir == dir && Files.isDirectory(dir)) {
                        dir
                    } else {
                        Files.createDirectories(dir)
                        ensureWritable(dir)
                        verifiedCacheDir = dir
                        dir
                    }
                }
            }
        }.getOrElse { error ->
            Log.e("cache dir 不可写，改用临时目录", error)
            val dir = Path.of(System.getProperty("java.io.tmpdir"), "ResonantFennec", "cache")
            Files.createDirectories(dir)
            dir
        }
        val safe = name.replace("\\", "/").split('/').filter { it.isNotBlank() && it != ".." && it != "." }
        var path = cache
        safe.forEach { path = path.resolve(it) }
        runCatching { Files.createDirectories(path.parent) }
        return path.toString()
    }

    override fun cacheSizeBytes(): Long {
        val cache = activeCacheDir()
        if (!Files.exists(cache)) return 0L
        return runCatching {
            Files.walk(cache).use { stream ->
                stream.filter { Files.isRegularFile(it) }.mapToLong { runCatching { Files.size(it) }.getOrDefault(0L) }.sum()
            }
        }.getOrDefault(0L)
    }

    override fun clearCache() {
        val cache = activeCacheDir()
        if (!Files.exists(cache)) return
        runCatching {
            Files.walk(cache).use { stream ->
                stream.sorted(Comparator.reverseOrder()).forEach { p ->
                    if (p != cache) runCatching { Files.deleteIfExists(p) }
                }
            }
        }
    }

    private fun pickRoot(): Path {
        if (portableMode) {
            explicitRoot = true
            val portable = exeDir!!.resolve("userdata")
            val error = probeError(portable)
            if (error == null) return portable
            probeNotes.add("便携数据目录不可写 $portable（$error）")
        } else {
            // 安装器写入的 data_dir.txt（用户安装时选的路径）；缺省时继续用 APPDATA。
            val pointer = dataDirPointer
            if (pointer != null && Files.isRegularFile(pointer)) {
                val raw = readPointerText(pointer)
                val expanded = expandEnv(raw)
                if (expanded.isNotBlank()) {
                    val custom = runCatching { Path.of(expanded) }.getOrNull()
                    if (custom != null) {
                        val error = probeError(custom)
                        if (error == null) {
                            explicitRoot = true
                            return custom
                        }
                        probeNotes.add("自定义数据目录不可写 $custom（$error）")
                    }
                }
            }
        }
        val candidates = candidateRoots()
        for (candidate in candidates) {
            val error = probeError(candidate)
            if (error == null) {
                if (candidate != candidates.first()) probeNotes.add("使用备用目录 $candidate")
                migrateLegacyDataIfNeeded(candidate)
                return candidate
            }
            probeNotes.add("跳过 $candidate（$error）")
        }
        return candidates.first()
    }

    /** 首次升级到 ResonantFennec 目录时，从旧 ListenTogether 目录非破坏性地拷贝配置与插件数据，不丢登录态和聊天记录。 */
    private fun migrateLegacyDataIfNeeded(target: Path) {
        if (Files.isRegularFile(target.resolve("config.json"))) return
        val legacySource = legacyCandidateRoots().firstOrNull { legacy ->
            legacy != target && (Files.isRegularFile(legacy.resolve("config.json")) || Files.isDirectory(legacy.resolve("plugins")))
        } ?: return
        runCatching {
            val oldConfig = legacySource.resolve("config.json")
            if (Files.isRegularFile(oldConfig) && !Files.exists(target.resolve("config.json"))) {
                Files.copy(oldConfig, target.resolve("config.json"))
            }
            val oldPlugins = legacySource.resolve("plugins")
            val newPlugins = target.resolve("plugins")
            if (Files.isDirectory(oldPlugins) && !Files.exists(newPlugins)) {
                Files.walk(oldPlugins).use { stream ->
                    stream.forEach { src ->
                        val rel = oldPlugins.relativize(src)
                        val dst = newPlugins.resolve(rel)
                        if (Files.isDirectory(src)) {
                            Files.createDirectories(dst)
                        } else if (Files.isRegularFile(src) && !Files.exists(dst)) {
                            Files.createDirectories(dst.parent)
                            Files.copy(src, dst)
                        }
                    }
                }
            }
            probeNotes.add("已从旧目录平滑迁移用户数据：$legacySource -> $target")
        }.onFailure { err ->
            probeNotes.add("旧目录迁移跳过（${err.message}），读取时仍会自动回退")
        }
    }

    private fun resolveInstallerCacheDir(): Path? {
        if (portableMode) return null
        val pointer = cacheDirPointer ?: return null
        if (!Files.isRegularFile(pointer)) return null
        val raw = readPointerText(pointer)
        val expanded = expandEnv(raw)
        if (expanded.isBlank()) return null
        val candidate = runCatching { Path.of(expanded).toAbsolutePath().normalize() }.getOrNull() ?: return null
        val error = probeError(candidate)
        if (error != null) {
            probeNotes.add("安装器指定的缓存目录不可写 $candidate（$error）")
            return null
        }
        probeNotes.add("采用安装器指定的缓存目录：$candidate")
        return candidate
    }

    /** 读取安装器生成的路径指针文件：同时兼容标准 UTF-8（含/不含 BOM）与老版 VBScript 写入的 UTF-16 LE。 */
    private fun readPointerText(file: Path): String {
        val bytes = runCatching { Files.readAllBytes(file) }.getOrNull() ?: return ""
        if (bytes.isEmpty()) return ""
        val decoded = when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            else -> String(bytes, StandardCharsets.UTF_8)
        }
        return decoded.lineSequence().firstOrNull()?.trim()?.trimStart('\uFEFF').orEmpty()
    }

    private fun expandEnv(raw: String): String {
        if (raw.isBlank()) return raw
        var value = raw.trim().trim('"')
        if (value.startsWith("~")) value = System.getProperty("user.home") + value.removePrefix("~")
        return Regex("%([^%]+)%").replace(value) { match ->
            System.getenv(match.groupValues[1]) ?: match.value
        }
    }

    /** 返回 null 表示可写，否则返回失败原因。 */
    private fun probeError(dir: Path): String? = try {
        Files.createDirectories(dir)
        ensureWritable(dir)
        null
    } catch (e: Exception) {
        (e::class.simpleName ?: "Error") + ": " + (e.message ?: "")
    }

    private fun candidateRoots(): List<Path> {
        val home = System.getProperty("user.home")
        val list = mutableListOf<Path>()
        // 优先新品牌用户目录：这样即使重新解压 zip / 覆盖程序目录，登录态和缓存也不会被一起删掉。
        System.getenv("APPDATA")?.takeIf { it.isNotBlank() }?.let { list.add(Path.of(it, "ResonantFennec")) }
        System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { list.add(Path.of(it, "ResonantFennec")) }
        list.add(Path.of(home, ".resonant-fennec"))
        // 便携模式兜底：放在程序目录的上一级，重新解压覆盖 ResonantFennec-windows-x64 时不会被删。
        exeSideRoot()?.let { list.add(it) }
        exeDirRoot()?.let { list.add(it) }
        System.getenv("TEMP")?.takeIf { it.isNotBlank() }?.let { list.add(Path.of(it, "ResonantFennec")) }
        list.add(Path.of(System.getProperty("java.io.tmpdir"), "ResonantFennec"))
        // 兼容旧版本 ListenTogether 目录（自动回退读取）
        list.addAll(legacyCandidateRoots())
        return list.distinct()
    }

    private fun legacyCandidateRoots(): List<Path> {
        val home = System.getProperty("user.home")
        val list = mutableListOf<Path>()
        System.getenv("APPDATA")?.takeIf { it.isNotBlank() }?.let { list.add(Path.of(it, "ListenTogether")) }
        System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { list.add(Path.of(it, "ListenTogether")) }
        list.add(Path.of(home, ".listentogether"))
        System.getenv("TEMP")?.takeIf { it.isNotBlank() }?.let { list.add(Path.of(it, "ListenTogether")) }
        list.add(Path.of(System.getProperty("java.io.tmpdir"), "ListenTogether"))
        return list.distinct()
    }

    /** 程序目录的上一级 + userdata：解压出来的版本文件夹被整个替换时，这里的登录态还在。 */
    private fun exeSideRoot(): Path? = runCatching {
        desktopAppBaseDir()?.toPath()?.parent?.resolve("userdata")
    }.getOrNull()

    /** 程序目录本身的 userdata（最后兜底，兼容老版本）。 */
    private fun exeDirRoot(): Path? = runCatching {
        desktopAppBaseDir()?.toPath()?.resolve("userdata")
    }.getOrNull()

    private fun fallbackRoots(): List<Path> = candidateRoots().filter { it != root }

    /** 真正落一次盘再删掉，比 Files.isWritable 可靠（沙箱 ACL 下 isWritable 会误报 false）。 */
    private fun ensureWritable(dir: Path) {
        val probe = dir.resolve(".lt-write-probe-${Thread.currentThread().id}-${System.nanoTime()}")
        try {
            Files.writeString(probe, "1", StandardCharsets.UTF_8)
        } finally {
            runCatching { Files.deleteIfExists(probe) }
        }
    }

    private fun canWrite(dir: Path): Boolean = runCatching {
        Files.createDirectories(dir)
        ensureWritable(dir)
        true
    }.getOrDefault(false)

    private fun appendLine(file: Path?, line: String) {
        if (file != null) {
            runCatching {
                Files.createDirectories(file.parent)
                Files.writeString(file, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            }
        }
        // 临时目录再写一份，方便找不到数据目录时也能拿到日志
        runCatching {
            val tmp = Path.of(System.getProperty("java.io.tmpdir"), "resonant-fennec.log")
            Files.writeString(tmp, line + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        }
        println(line)
    }
}

/** 程序根目录：jpackage 打包版是 exe 所在目录（便携版也就是解压目录），开发时退回当前工作目录。 */
internal fun desktopAppBaseDir(): File? = runCatching {
    val appPath = System.getProperty("jpackage.app-path")
    if (!appPath.isNullOrBlank()) File(appPath).absoluteFile.parentFile else File(System.getProperty("user.dir"))
}.getOrNull()
