package app.listentogether.core.platform

import androidx.compose.ui.graphics.ImageBitmap

/** 生成二维码图片（桌面端用 ZXing，Android 端以后可换 ZXing Android Embedded）。 */
interface QrRenderer {
    fun render(text: String, sizePx: Int): ImageBitmap?
}

/** 图片加载（带内存缓存由实现方负责）。 */
interface ImageLoader {
    suspend fun load(url: String): ImageBitmap?

    /** 加载已经下载到本地的图片；默认不支持时返回 null，界面回退占位。 */
    suspend fun loadFile(path: String): ImageBitmap? = null

    /** 解码内存里的图片（例如平台登录接口直接返回的二维码 PNG）。 */
    suspend fun loadBytes(bytes: ByteArray): ImageBitmap? = null
}
