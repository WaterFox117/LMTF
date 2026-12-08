package app.listentogether.ui

import androidx.compose.ui.graphics.ImageBitmap
import app.listentogether.core.AppState
import app.listentogether.core.platform.ImageLoader
import androidx.compose.runtime.staticCompositionLocalOf

val LocalApp = staticCompositionLocalOf<AppState> { error("AppState not provided") }
val LocalImageLoader = staticCompositionLocalOf<ImageLoader> { error("ImageLoader not provided") }

/**
 * 手机 / 窄屏（Android 竖屏）：页面据此收紧间距、把并排卡片改成上下堆叠。
 * 桌面窗口始终是 false，所以桌面观感不受影响。
 */
val LocalIsCompact = staticCompositionLocalOf { false }
