package app.listentogether.platform

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import app.listentogether.core.platform.QrRenderer
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/**
 * 用 ZXing 生成二维码矩阵，再用 Compose Canvas 直接画成 ImageBitmap。
 *
 * 这里刻意不走 ImageIO / Skia 图片编解码：打包后的 jlink 运行时裁剪过模块，
 * 之前那条路径在部分环境会静默失败，界面就只剩下占位图标。
 */
class DesktopQrRenderer : QrRenderer {
    override fun render(text: String, sizePx: Int): ImageBitmap? = runCatching {
        val hints = mutableMapOf<EncodeHintType, Any>(
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val qr = Encoder.encode(text, ErrorCorrectionLevel.M, hints)
        val matrix = qr.matrix

        val quiet = 4
        val modules = matrix.width + quiet * 2
        val scale = (sizePx / modules).coerceAtLeast(3)
        val side = modules * scale

        val bitmap = ImageBitmap(side, side)
        val canvas = Canvas(bitmap)
        val white = Paint().apply { color = Color.White }
        val black = Paint().apply { color = Color(0xFF101010) }
        canvas.drawRect(0f, 0f, side.toFloat(), side.toFloat(), white)

        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y).toInt() != 0) {
                    val left = ((x + quiet) * scale).toFloat()
                    val top = ((y + quiet) * scale).toFloat()
                    canvas.drawRect(
                        Rect(left, top, left + scale, top + scale),
                        black,
                    )
                }
            }
        }
        bitmap
    }.onFailure { it.printStackTrace() }.getOrNull()
}
