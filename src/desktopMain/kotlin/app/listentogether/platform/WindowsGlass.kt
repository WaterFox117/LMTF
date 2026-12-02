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
