package app.listentogether.platform

import app.listentogether.core.Log
import java.io.File

/**
 * JNA 的临时目录兜底。
 *
 * JNA 第一次加载时要把 jar 里的 `jnidispatch.dll` 解压到临时目录；如果进程的 TEMP 不可写
 * （受限启动、只读配置等），JNA 会整个加载失败，连带 DPI / 亚克力全部失灵——日志里表现为
 * `awareness=unknown systemDpi=0`、`glass: HWND not found`，窗口就退回不透明。
 *
 * 这里在**任何 JNA 类被初始化之前**挑一个可写目录塞给 `jna.tmpdir`：
 * 打包目录 → 当前目录 → 用户目录 → 系统 TEMP，能写文件的那个胜出。
 */
object JnaBootstrap {

    fun ensureTmpDir(): String {
        // 已经被外部显式指定就不抢
        if (!System.getProperty("jna.tmpdir").isNullOrBlank()) return "preset"

        val candidates = buildList {
            // 正常情况下就用系统 TEMP，不往程序目录里写东西
            System.getProperty("java.io.tmpdir")?.let { add(File(it)) }
            add(File(System.getProperty("user.home") ?: ".", ".resonant-fennec/jnatmp"))
            val appPath = System.getProperty("jpackage.app-path")
            if (!appPath.isNullOrBlank()) {
                File(appPath).parentFile?.let { add(File(it, "jnatmp")) }
            }
            add(File(System.getProperty("user.dir") ?: ".", "jnatmp"))
        }

        for (dir in candidates) {
            val ok = runCatching {
                dir.mkdirs()
                val probe = File(dir, ".write-probe-${System.nanoTime()}")
                probe.writeText("ok")
                probe.delete()
                dir.isDirectory
            }.getOrDefault(false)
            if (ok) {
                System.setProperty("jna.tmpdir", dir.absolutePath)
                Log.i("jna.tmpdir=${dir.absolutePath}")
                return dir.absolutePath
            }
        }
        Log.i("jna.tmpdir=unavailable（所有候选目录都不可写）")
        return "unavailable"
    }
}
