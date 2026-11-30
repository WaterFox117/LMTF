package app.listentogether.platform

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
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

    private val composerAttr: ComposerAttr? = runCatching { Native.load("user32", ComposerAttr::class.java) }.getOrNull()
    private val gdi32: Gdi32? = runCatching { Native.load("gdi32", Gdi32::class.java) }.getOrNull()
    private val user32Ex: User32Ex? = runCatching { Native.load("user32", User32Ex::class.java) }.getOrNull()

    /**
     * @param tint ABGR 颜色（0xAABBGGRR）。深色主题用 0x8C0B0912，浅色用 0x9CFFFFFF。
     * @return 是否成功应用
     */
    fun apply(window: Window, tint: Int, radiusPx: Int): Boolean {
        val hwnd = hwndOf(window) ?: return false
        // 圆角裁剪：内容与亚克力一起被裁成圆角
        runCatching {
            val g = gdi32 ?: return@runCatching
            val u = user32Ex ?: return@runCatching
            val rgn = g.CreateRoundRectRgn(0, 0, window.width + 1, window.height + 1, radiusPx, radiusPx)
            u.SetWindowRgn(hwnd, rgn, true)
        }
        return runCatching {
            val c = composerAttr ?: return false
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
        }.getOrDefault(false)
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
        runCatching {
            val g = gdi32 ?: return@runCatching
            val u = user32Ex ?: return@runCatching
            val rgn = g.CreateRoundRectRgn(0, 0, window.width + 1, window.height + 1, radiusPx, radiusPx)
            u.SetWindowRgn(hwnd, rgn, true)
        }
    }

    private fun hwndOf(window: Window): HWND? {
        val title = runCatching { (window as? java.awt.Frame)?.title }.getOrNull() ?: return null
        if (title.isBlank()) return null
        return runCatching { User32.INSTANCE.FindWindow(null, title) }.getOrNull()
    }
}
