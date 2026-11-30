package app.listentogether.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme

/**
 * 全窗口背景。
 *
 * 液态玻璃：当前封面重度模糊 + 两团低饱和光斑，不做整屏渐变。
 * 深色：同结构但更暗、封面更弱。
 * 浅色：米白底 + 极淡的彩色光斑。
 */
@Composable
fun Backdrop(coverUrl: String) {
    val loader = LocalImageLoader.current
    val theme = AppColors.theme
    val bitmap by produceState<ImageBitmap?>(initialValue = null, coverUrl) {
        value = if (coverUrl.isBlank()) null else runCatching { loader.load(coverUrl) }.getOrNull()
    }

    Box(Modifier.fillMaxSize().background(AppColors.bg)) {
        val image = bitmap
        if (image != null && theme != AppTheme.LIGHT) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.35f)
                    .blur(if (theme == AppTheme.GLASS) 96.dp else 120.dp)
                    .alpha(if (theme == AppTheme.GLASS) 0.42f else 0.22f),
                contentScale = ContentScale.Crop,
            )
        }

        // 光斑：只在边缘两个大圆，颜色很淡，避免整屏渐变带来的“AI 味”。
        Canvas(Modifier.fillMaxSize()) {
            val r1 = size.width * 0.62f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(AppColors.accent.copy(alpha = if (theme == AppTheme.LIGHT) 0.10f else 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.12f, -size.height * 0.1f),
                    radius = r1,
                ),
                radius = r1,
                center = Offset(size.width * 0.12f, -size.height * 0.1f),
                blendMode = BlendMode.Screen,
            )
            val r2 = size.width * 0.58f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(AppColors.violet.copy(alpha = if (theme == AppTheme.LIGHT) 0.08f else 0.12f), Color.Transparent),
                    center = Offset(size.width * 0.95f, size.height * 1.02f),
                    radius = r2,
                ),
                radius = r2,
                center = Offset(size.width * 0.95f, size.height * 1.02f),
                blendMode = BlendMode.Screen,
            )
        }

        if (theme == AppTheme.GLASS) {
            // 一层很薄的暗色压底，保证任何封面下文字都可读，但不会把背景压成黑色。
            Box(Modifier.fillMaxSize().background(Color(0x26000000)))
        }
    }
}
