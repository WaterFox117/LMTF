package app.listentogether.server.plugin

import org.slf4j.LoggerFactory
import java.io.File
import java.net.URLClassLoader
import java.util.ServiceLoader

/**
 * 从 `<启动目录>/plugins` 扫描服务端插件 jar。
 *
 * 一个 jar 可以只实现服务端接口，也可以和服务端接口一起通过
 * `ServiceLoader` 公开；单个 jar 失败只记日志，不影响其它插件和房间服务。
 */
object ServerPluginLoader {

    private val log = LoggerFactory.getLogger("ResonantFennec-Server")

    /** 插件目录：`-Drf.plugins=` > `-Dlmtf.plugins=` > `RF_PLUGINS` > `LMTF_PLUGINS` > 相对启动目录的 `plugins/`。 */
    fun pluginsDir(): File {
        val configured = System.getProperty("rf.plugins")?.takeIf { it.isNotBlank() }
            ?: System.getProperty("lmtf.plugins")?.takeIf { it.isNotBlank() }
            ?: System.getenv("RF_PLUGINS")?.takeIf { it.isNotBlank() }
            ?: System.getenv("LMTF_PLUGINS")?.takeIf { it.isNotBlank() }
        return if (configured != null) File(configured) else File("plugins")
    }

    fun load(manager: ServerPluginManager, pluginsDir: File, serverVersion: String): Int {
        if (!pluginsDir.exists()) {
            val created = runCatching { pluginsDir.mkdirs() }.getOrDefault(false)
            log.info("server plugin 目录{}：{}（把插件 jar 放到这里）", if (created) "已创建" else "创建失败", pluginsDir.absolutePath)
            if (!created) return 0
        }
        val jars = pluginsDir.listFiles { file -> file.isFile && file.extension.equals("jar", ignoreCase = true) }
            ?: return 0
        var loaded = 0
        for (jar in jars.sortedBy { it.name }) {
            runCatching {
                val loader = URLClassLoader(
                    arrayOf(jar.toURI().toURL()),
                    ServerPluginLoader::class.java.classLoader,
                )
                val services = ServiceLoader.load(ServerPlugin::class.java, loader)
                var found = 0
                for (plugin in services) {
                    found++
                    val dataDir = File(pluginsDir, "data/${safeDirName(plugin.id)}")
                    dataDir.mkdirs()
                    if (manager.register(plugin, dataDir.absolutePath, serverVersion)) loaded++
                }
                if (found == 0) log.info("server plugin {} 里没有找到 ServerPlugin 实现", jar.name)
            }.onFailure { error ->
                log.warn("server plugin 加载失败 {}", jar, error)
            }
        }
        log.info("server plugin 扫描完成 dir={} loaded={}", pluginsDir.absolutePath, loaded)
        return loaded
    }

    private fun safeDirName(id: String): String {
        val safe = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (safe.isBlank() || safe == "." || safe == "..") "plugin" else safe
    }
}
