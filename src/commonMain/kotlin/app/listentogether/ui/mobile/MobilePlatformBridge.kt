package app.listentogether.ui.mobile

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import app.listentogether.core.MusicSource

/**
 * 移动端专属能力桥接接口（放在 commonMain，由 androidMain 提供实现，避免 commonMain 引入 android.*）。
 */
interface MobilePlatformBridge {
    /** 尝试拉起本机网易云 / QQ 音乐 App 处理登录链接，返回是否已成功拉起。 */
    fun openMusicAppLogin(source: MusicSource, url: String): Boolean = false

    /** 把二维码位图保存到系统相册 Pictures/ResonantFennec，返回是否成功。 */
    suspend fun saveQrToGallery(bitmap: ImageBitmap, label: String): Boolean = false

    /** 打开内置网易云网页登录（捕获 MUSIC_U 后回调），不支持时返回 false。 */
    fun openNeteaseWebLogin(onCookieCaptured: (String) -> Unit): Boolean = false

    /** 读取近期 app.log 便于用户在「关于」页一键复制诊断日志。 */
    fun readRecentLogs(maxChars: Int = 8000): String = ""
}

private object NoopMobilePlatformBridge : MobilePlatformBridge

val LocalMobileBridge = staticCompositionLocalOf<MobilePlatformBridge> { NoopMobilePlatformBridge }
