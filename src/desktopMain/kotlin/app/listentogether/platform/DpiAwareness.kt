package app.listentogether.platform

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference

/**
 * Windows 的进程级 DPI 感知设置。
 *
 * 必须在创建任何 AWT / Swing / Compose 窗口 **之前** 调用（放在 main 第一行）。
 * 如果不是 Per-Monitor V2 aware，在 125% / 150% / 175% 缩放或混合 DPI 多屏的电脑上，
 * Windows 会按缩放把窗口的 HWND 放大，但 Compose/Skia 仍然按 100% 的逻辑尺寸创建绘制表面，
 * 表现就是：界面只画在左上角一块（例如 1200×740），其余区域是透明的（看到桌面/白色），
 * 窗口看起来是“半张”。
 */
object DpiAwareness {

    /** DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2，Windows 10 1703+ 的特殊句柄值 -4。 */
    private const val PER_MONITOR_AWARE_V2 = -4L

    private interface User32Dpi : Library {
        fun SetProcessDpiAwarenessContext(context: Pointer): Boolean
        fun MonitorFromPoint(pt: WinDef.POINT, flags: Int): Pointer
        fun GetDpiForSystem(): Int
    }

    private interface Shcore : Library {
        /** 0 = unaware, 1 = system aware, 2 = per-monitor aware；返回 0 表示成功。 */
        fun SetProcessDpiAwareness(value: Int): Int
        fun GetProcessDpiAwareness(hprocess: Pointer?, awareness: IntByReference): Int
        fun GetScaleFactorForMonitor(hmonitor: Pointer, scale: IntByReference): Int
    }

    private val user32: User32Dpi? by lazy {
        runCatching { Native.load("user32", User32Dpi::class.java) }.getOrNull()
    }
    private val shcore: Shcore? by lazy {
        runCatching { Native.load("shcore", Shcore::class.java) }.getOrNull()
    }

    /**
     * 显式设为 Per-Monitor V2；如果进程已经被 manifest / 兼容性设置锁定，则保持原样。
     * 返回结果仅用于日志（already-set 表示系统已经设置过，实际级别看窗口的 scale 日志）。
     */
    fun apply(): String {
        val v2 = user32?.let { u ->
            runCatching {
                u.SetProcessDpiAwarenessContext(Pointer(PER_MONITOR_AWARE_V2))
            }.getOrDefault(false)
        } ?: false
        if (v2) return "PerMonitorV2"

        // 老系统（Win8.1 / 早期 Win10）没有 SetProcessDpiAwarenessContext，退回 shcore。
        val perMonitor = shcore?.let { s ->
            runCatching { s.SetProcessDpiAwareness(2) == 0 }.getOrDefault(false)
        } ?: false
        if (perMonitor) return "PerMonitor"

        return "already-set"
    }

    /** 当前进程实际的 DPI 感知级别（0 unaware / 1 system / 2 per-monitor），用于诊断。 */
    fun processAwareness(): String {
        val s = shcore ?: return "unknown"
        val ref = IntByReference(-1)
        val hr = runCatching { s.GetProcessDpiAwareness(null, ref) }.getOrDefault(-1)
        if (hr != 0) return "unknown"
        return when (ref.value) {
            0 -> "unaware"
            1 -> "system"
            2 -> "per-monitor"
            else -> "unknown"
        }
    }

    /** 进程视角的系统 DPI：DPI unaware 时会被虚拟化成 96，aware 时是真实值（如 168）。 */
    fun systemDpi(): Int =
        user32?.let { runCatching { it.GetDpiForSystem() }.getOrDefault(0) } ?: 0

    /**
     * 主显示器的真实缩放因子（如 1.75）。`GetScaleFactorForMonitor` 不参与 DPI 虚拟化，
     * 即使进程被系统强制当成 DPI unaware（AWT scale=1.0），这里仍能读到真实的 175%。
     */
    fun monitorScaleFactor(): Float {
        val u = user32 ?: return 0f
        val s = shcore ?: return 0f
        val hmon = runCatching { u.MonitorFromPoint(WinDef.POINT(0, 0), 1) }.getOrNull() ?: return 0f
        val ref = IntByReference(0)
        val hr = runCatching { s.GetScaleFactorForMonitor(hmon, ref) }.getOrDefault(-1)
        if (hr != 0 || ref.value <= 0) return 0f
        return ref.value / 100f
    }
}
