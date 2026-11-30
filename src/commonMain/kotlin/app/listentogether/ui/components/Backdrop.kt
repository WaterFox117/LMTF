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
 * 液态玻璃 / 浅色：**不盖不透明底**，只铺一层薄薄的色纱，让 DWM 的亚克力（桌面模糊）透上来。
 * 深色：不透明底色 + 当前封面重度模糊，走“封闭”的暗色氛围。
 */
@Composable
fun Backdrop(coverUrl: String) {
    val loader = LocalImageLoader.current
    val theme = AppColors.theme
    val bitmap by produceState<ImageBitmap?>(initialValue = null, coverUrl) {
        value = if (coverUrl.isBlank()) null else runCatching { loader.load(coverUrl) }.getOrNull()
    }

    when (theme) {
        AppTheme.DARK -> {
            Box(Modifier.fillMaxSize().background(AppColors.bg)) {
                val image = bitmap
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(1.35f)
                            .blur(120.dp)
                            .alpha(0.22f),
                        contentScale = ContentScale.Crop,
                    )
                }
                Glow(accent = 0.16f, violet = 0.12f)
            }
        }

        AppTheme.GLASS -> {
            // 亚克力负责桌面模糊，这里只补一层薄暗纱，保证文字对比度。
            Box(Modifier.fillMaxSize().background(Color(0x590B0912))) {
                Glow(accent = 0.14f, violet = 0.10f)
            }
        }

        AppTheme.LIGHT -> {
            Box(Modifier.fillMaxSize().background(Color(0x4DFFFFFF))) {
                Glow(accent = 0.07f, violet = 0.05f)
            }
        }
    }
}

/** 两团很淡的柔光，只用来打破纯色，不做整屏渐变。 */
@Composable
private fun Glow(accent: Float, violet: Float) {
    Canvas(Modifier.fillMaxSize()) {
        val r1 = size.width * 0.62f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(AppColors.accent.copy(alpha = accent), Color.Transparent),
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
                colors = listOf(AppColors.violet.copy(alpha = violet), Color.Transparent),
                center = Offset(size.width * 0.95f, size.height * 1.02f),
                radius = r2,
            ),
            radius = r2,
            center = Offset(size.width * 0.95f, size.height * 1.02f),
            blendMode = BlendMode.Screen,
        )
    }
}
