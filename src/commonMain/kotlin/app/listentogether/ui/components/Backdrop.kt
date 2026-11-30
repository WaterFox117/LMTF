package app.listentogether.ui.components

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.theme.AppColors

/** 全窗口背景：当前封面模糊 + 暗色渐变 + 两团氛围光。 */
@Composable
fun Backdrop(coverUrl: String) {
    val loader = LocalImageLoader.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, coverUrl) {
        value = if (coverUrl.isBlank()) null else runCatching { loader.load(coverUrl) }.getOrNull()
    }
    Box(Modifier.fillMaxSize().background(AppColors.bg)) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.25f)
                    .blur(72.dp)
                    .alpha(0.5f),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xA808070D),
                        0.55f to Color(0xE608070D),
                        1f to Color(0xFF08070D),
                    ),
                ),
        )
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val r1 = size.width * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(AppColors.accent.copy(alpha = 0.12f), Color.Transparent),
                    center = Offset(size.width * 0.18f, -size.height * 0.15f),
                    radius = r1,
                ),
                radius = r1,
                center = Offset(size.width * 0.18f, -size.height * 0.15f),
            )
            val r2 = size.width * 0.5f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(AppColors.violet.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(size.width * 0.92f, size.height * 0.9f),
                    radius = r2,
                ),
                radius = r2,
                center = Offset(size.width * 0.92f, size.height * 0.9f),
            )
        }
    }
}
