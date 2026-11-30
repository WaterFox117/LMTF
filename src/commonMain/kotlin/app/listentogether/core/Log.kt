package app.listentogether.core

import app.listentogether.core.platform.Platform

/**
 * 极简日志门面。桌面端在 DesktopStorage 初始化时注入文件 sink（数据目录 app.log 与临时目录各写一份），
 * 这样打包后的程序出问题时用户可以直接把日志发出来，而不是“点了没反应”。
 */
object Log {
    @Volatile
    var sink: ((String) -> Unit)? = null

    fun i(msg: String) {
        val line = timestamp() + " " + msg
        val s = sink
        if (s != null) runCatching { s(line) } else println(line)
    }

    fun e(msg: String, t: Throwable? = null) {
        if (t == null) {
            i(msg)
        } else {
            i(msg + " -> " + (t::class.simpleName ?: "Throwable") + ": " + (t.message ?: ""))
        }
    }

    private fun timestamp(): String {
        val now = Platform.nowEpochMs()
        val sec = now / 1000
        val ms = now % 1000
        return "[$sec.${ms.toString().padStart(3, '0')}]"
    }
}
