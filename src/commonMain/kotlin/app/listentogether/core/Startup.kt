package app.listentogether.core

/**
 * 启动耗时打点。只在 app.log 里留一行一条，方便对比「冷启动慢在哪」：
 *
 * ```
 * startup config +120 ms
 * startup plugins +180 ms
 * startup state +240 ms
 * startup window-shown +900 ms
 * startup first-frame +1100 ms
 * ```
 *
 * t0 在第一次访问 [Startup] 时记录（Main 一进入就打一次）。
 */
object Startup {
    private val t0 = System.nanoTime()

    fun mark(label: String) {
        val ms = (System.nanoTime() - t0) / 1_000_000
        Log.i("startup $label +$ms ms")
    }
}
