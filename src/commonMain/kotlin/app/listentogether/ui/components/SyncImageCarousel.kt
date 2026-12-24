package app.listentogether.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.listentogether.core.party.PartyNoticeImage
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.theme.AppColors
import kotlinx.coroutines.delay

/**
 * 房间里的公告图片轮播。
 *
 * 只负责把服务端下发的图片循环淡入淡出，不画页码小点。
 * 当前要显示的那张图如果还没下载，会通过 [onNeedImage] 懒加载，不会一次拉完整组。
 */
@Composable
fun SyncImageCarousel(
    images: List<PartyNoticeImage>,
    onNeedImage: (String) -> Unit,
    modifier: Modifier = Modifier,
    corner: Dp = 20.dp,
    intervalMs: Long = 5_000L,
) {
    if (images.isEmpty()) return
    val hashes = remember(images) { images.map { it.hash } }
    var index by remember(hashes) { mutableIntStateOf(0) }
    LaunchedEffect(hashes, intervalMs) {
        if (hashes.size <= 1) return@LaunchedEffect
        while (true) {
            delay(intervalMs)
            index = (index + 1) % hashes.size
        }
    }
    LaunchedEffect(hashes, index) {
        images.getOrNull(index)?.takeIf { it.path.isBlank() }?.let { onNeedImage(it.hash) }
    }
    Crossfade(
        targetState = index.coerceIn(images.indices),
        animationSpec = tween(650),
        label = "notice-image-carousel",
    ) { current ->
        LocalCachedImage(images.getOrElse(current) { images.first() }, Modifier.fillMaxSize(), corner)
    }
}

@Composable
private fun LocalCachedImage(image: PartyNoticeImage, modifier: Modifier, corner: Dp) {
    val loader = LocalImageLoader.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, image.path) {
        value = if (image.path.isBlank()) null else runCatching { loader.loadFile(image.path) }.getOrNull()
    }
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(AppColors.surfaceHigh),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Icon(
                Icons.Rounded.Collections,
                contentDescription = null,
                tint = AppColors.textFaint.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxSize(0.28f),
            )
        }
    }
}
