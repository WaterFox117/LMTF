package app.listentogether.platform

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import app.listentogether.core.Log
import java.awt.Window

/**
 * Windows 的亚克力模糊（Acrylic）。
 *
 * Compose Desktop 只能画自己的内容，做不出“透到桌面并模糊”的效果；
 * 这里调用 DWM 的 SetWindowCompositionAttribute 给整个窗口加一层亚克力，
 * 再把窗口裁剪成圆角，配合半透明的 Compose 面板就是液态玻璃。
 */
object WindowsGlass {

    private const val WCA_ACCENT_POLICY = 19
    private const val ACCENT_DISABLED = 0
    private const val ACCENT_ENABLE_ACRYLICBLURBEHIND = 4
    private const val ACCENT_FLAG_DRAW_BORDER = 2

    @Structure.FieldOrder("accentState", "accentFlags", "gradientColor", "animationId")
    class AccentPolicy : Structure() {
        @JvmField var accentState: Int = 0
        @JvmField var accentFlags: Int = 0
        @JvmField var gradientColor: Int = 0
        @JvmField var animationId: Int = 0
    }

    @Structure.FieldOrder("attribute", "data", "sizeOfData")
    class WindowCompositionAttributeData : Structure() {
        @JvmField var attribute: Int = 0
        @JvmField var data: Pointer? = null
        @JvmField var sizeOfData: Int = 0
    }

    private interface ComposerAttr : Library {
        fun SetWindowCompositionAttribute(hwnd: HWND, data: WindowCompositionAttributeData): Int
    }

    private interface Gdi32 : Library {
        fun CreateRoundRectRgn(x1: Int, y1: Int, x2: Int, y2: Int, w: Int, h: Int): Pointer
    }

    private interface User32Ex : Library {
        fun SetWindowRgn(hwnd: HWND, rgn: Pointer, redraw: Boolean): Int
    }

    private interface DwmApi : Library {
        fun DwmSetWindowAttribute(hwnd: HWND, attr: Int, value: Pointer, size: Int): Int
    }

    /** DWMWA_WINDOW_CORNER_PREFERENCE：Win11 才有，让 DWM 自己把整个窗口（连同亚克力）裁圆角。 */
    private const val DWMWA_WINDOW_CORNER_PREFERENCE = 33
    private const val DWMWCP_ROUND = 2

    private val composerAttr: ComposerAttr? = runCatching { Native.load("user32", ComposerAttr::class.java) }.getOrNull()
    private val gdi32: Gdi32? = runCatching { Native.load("gdi32", Gdi32::class.java) }.getOrNull()
    private val user32Ex: User32Ex? = runCatching { Native.load("user32", User32Ex::class.java) }.getOrNull()
    private val dwmapi: DwmApi? = runCatching { Native.load("dwmapi", DwmApi::class.java) }.getOrNull()

    /**
     * @param tint ABGR 颜色（0xAABBGGRR）。深色主题用 0x8C0B0912，浅色用 0x9CFFFFFF。
     * @return 是否成功应用
     */
    fun apply(window: Window, tint: Int, radiusPx: Int): Boolean {
        val hwnd = hwndOf(window)
        if (hwnd == null) {
            Log.e("glass: HWND not found (title='${runCatching { (window as? java.awt.Frame)?.title }.getOrNull()}')")
            return false
        }
        // 圆角交给 roundCorners（Win11 走 DWM，Win10 退回窗口区域）
        roundCorners(window, radiusPx)
        return try {
            val c = composerAttr
            if (c == null) {
                Log.e("glass: user32.SetWindowCompositionAttribute unavailable (JNA load failed)")
                return false
            }
            val policy = AccentPolicy().apply {
                accentState = ACCENT_ENABLE_ACRYLICBLURBEHIND
                accentFlags = ACCENT_FLAG_DRAW_BORDER
                gradientColor = tint
                animationId = 0
            }
            policy.write()
            val data = WindowCompositionAttributeData().apply {
                attribute = WCA_ACCENT_POLICY
                this.data = policy.pointer
                sizeOfData = policy.size()
            }
            data.write()
            c.SetWindowCompositionAttribute(hwnd, data)
            true
        } catch (t: Throwable) {
            // 以前的版本把异常吞成 false，日志里只剩 apply=false，定位不到原因。
            Log.e("glass: SetWindowCompositionAttribute threw", t)
            false
        }
    }

    /** 关掉亚克力（切到深色主题时不需要）。 */
    fun clear(window: Window): Boolean {
        val hwnd = hwndOf(window) ?: return false
        return runCatching {
            val c = composerAttr ?: return false
            val policy = AccentPolicy().apply { accentState = ACCENT_DISABLED }
            policy.write()
            val data = WindowCompositionAttributeData().apply {
                attribute = WCA_ACCENT_POLICY
                this.data = policy.pointer
                sizeOfData = policy.size()
            }
            data.write()
            c.SetWindowCompositionAttribute(hwnd, data)
            true
        }.getOrDefault(false)
    }

    private const val GWL_EXSTYLE = -20
    private const val WS_EX_TOOLWINDOW = 0x00000080
    private const val WS_EX_NOACTIVATE = 0x08000000
    private const val WS_EX_TRANSPARENT = 0x00000020

    /**
     * 把窗口变成桌面浮层：不进任务栏、不进 Alt+Tab、点击也不抢焦点。
     * 灵动岛需要这个——它只是一层「现在在放什么」的指示器，不该被当成第二个应用窗口。
     */
    fun overlay(window: Window): Boolean = runCatching {
        val hwnd = hwndOfWindow(window) ?: run {
            Log.e("overlay: HWND not found")
            return@runCatching false
        }
        val user32 = User32.INSTANCE
        val exStyle = user32.GetWindowLong(hwnd, GWL_EXSTYLE)
        user32.SetWindowLong(hwnd, GWL_EXSTYLE, exStyle or WS_EX_TOOLWINDOW or WS_EX_NOACTIVATE)
        Log.i("overlay exStyle=${Integer.toHexString(exStyle)} -> ${Integer.toHexString(exStyle or WS_EX_TOOLWINDOW or WS_EX_NOACTIVATE)}")
        true
    }.getOrElse { error ->
        Log.e("overlay 失败", error)
        false
    }

    /** 直接取 AWT 窗口的 HWND：同一进程里有多个 SunAwtFrame 时，按标题/类名找会找错窗口。 */
    private fun hwndOfWindow(window: Window): HWND? =
        runCatching { Native.getWindowPointer(window) }.getOrNull()?.let { HWND(it) }

    /**
     * 点击穿透：加上 WS_EX_TRANSPARENT，鼠标会直接落到下面的窗口。
     * 注意这是「整块窗口」级别的开关，和窗口区域无关。
     */
    fun setClickThrough(window: Window, enabled: Boolean): Boolean = runCatching {
        val hwnd = hwndOfWindow(window) ?: return@runCatching false
        val user32 = User32.INSTANCE
        var ex = user32.GetWindowLong(hwnd, GWL_EXSTYLE)
        ex = if (enabled) ex or WS_EX_TRANSPARENT else ex and WS_EX_TRANSPARENT.inv()
        user32.SetWindowLong(hwnd, GWL_EXSTYLE, ex)
        Log.i("island clickThrough=$enabled exStyle=${Integer.toHexString(ex)}")
        true
    }.getOrElse { error ->
        Log.e("setClickThrough 失败", error)
        false
    }

    /**
     * 把窗口的可见 / 可点区域裁成一颗胶囊。
     * 灵动岛的窗口按最大尺寸创建（动画时不动窗口），收起后四周会多出一圈透明区域；
     * 裁掉之后，那圈区域的点击会直接落到桌面上，而不是被一个看不见的窗口吃掉。
     * 区域画得比胶囊大 1px，避免把胶囊自己的抗锯齿边缘切掉。
     *
     * @param redraw 动画过程中逐帧更新时传 false：内容本来就在每帧重绘，不需要系统再补一次。
     */
    fun pillRegion(
        window: Window,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        radiusPx: Int,
        redraw: Boolean = true,
    ): Boolean =
        runCatching {
            val hwnd = hwndOfWindow(window) ?: return@runCatching false
            val g = gdi32 ?: return@runCatching false
            val u = user32Ex ?: return@runCatching false
            val r = g.CreateRoundRectRgn(
                x - 1,
                y - 1,
                x + width + 2,
                y + height + 2,
                radiusPx * 2,
                radiusPx * 2,
            )
            // SetWindowRgn 成功后区域归系统所有，不能自己 DeleteObject
            u.SetWindowRgn(hwnd, r, redraw) != 0
        }.getOrElse { error ->
            Log.e("pillRegion 失败", error)
            false
        }

    fun roundCorners(window: Window, radiusPx: Int) {
        val hwnd = hwndOf(window) ?: return
        val w = window.width
        val h = window.height
        // 1) Win11：让 DWM 自己圆角（窗口边框、内容、亚克力都按同一条弧线裁）。
        var dwmOk = false
        runCatching {
            val d = dwmapi ?: return@runCatching
            val mem = com.sun.jna.Memory(4)
            mem.setInt(0, DWMWCP_ROUND)
            dwmOk = d.DwmSetWindowAttribute(hwnd, DWMWA_WINDOW_CORNER_PREFERENCE, mem, 4) == 0
        }
        Log.i("roundCorners dwm=$dwmOk radiusPx=$radiusPx size=${w}x$h")
        // DWM 生效时不要再设窗口区域：两个半径不同，内容会先被区域裁掉，
        // 而窗口边框按 DWM 的半径画，两者之间会夹出一圈露底的楔形。
        if (dwmOk) return
        // 2) Win10 回退：用窗口区域裁圆角。
        runCatching {
            val g = gdi32 ?: return@runCatching
            val u = user32Ex ?: return@runCatching
            val r = g.CreateRoundRectRgn(0, 0, w + 1, h + 1, radiusPx * 2, radiusPx * 2)
            u.SetWindowRgn(hwnd, r, true)
        }
    }

    private fun hwndOf(window: Window): HWND? {
        val title = runCatching { (window as? java.awt.Frame)?.title }.getOrNull()
        if (!title.isNullOrBlank()) {
            runCatching { User32.INSTANCE.FindWindow(null, title) }.getOrNull()?.let { return it }
        }
        // 标题找不到时退回按窗口类名找：ComposeWindow 就是 SunAwtFrame。
        return runCatching { User32.INSTANCE.FindWindow("SunAwtFrame", null) }.getOrNull()
    }
}
