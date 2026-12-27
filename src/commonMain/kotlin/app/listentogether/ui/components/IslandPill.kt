package app.listentogether.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.PlayerState
import app.listentogether.core.Track
import app.listentogether.ui.LocalImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 灵动岛的尺寸（设计稿 dp，实际会乘上设置里的缩放和 DPI）。
 * 收起时是一颗胶囊（圆角 = 半高），展开时是一张卡片（圆角封顶 22，不做成纯胶囊）。
 */
object IslandSize {
    val collapsedWidth = 232.dp
    val collapsedHeight = 46.dp
    val expandedWidth = 372.dp
    val expandedHeight = 88.dp
}

/**
 * 灵动岛配色和 App 主题无关：恒定纯深色基调（不做底色渐变），
 * 仅在封面背后叠加一抹极淡的封面主色微光，保证在任意桌面壁纸和文字窗口上清晰耐看。
 */
private object IslandPalette {
    val fill = Color(0xFF0B0911)
    val solid = Color(0xFF06050A)
    val rimTop = Color(0x33FFFFFF)
    val rimBottom = Color(0x0AFFFFFF)
    val text = Color(0xFFF7F3FF)
    val dim = Color(0xFFA9A2BE)
    val faint = Color(0xFF6F6988)
    val accent = Color(0xFFFF6B9D)
    val pausedBar = Color(0xFF8C86A3)
    val track = Color(0x1EFFFFFF)
}

/**
 * 三种形态：
 *  - COMPACT  收起：封面 + 歌名 + 4 根精致音浪；
 *  - INFO     切歌自动展开的信息卡：封面 + 状态 + 歌名（可选歌手名）+ 右侧 4 根精致音浪（无进度线）；
 *  - CONSOLE  点开后的控制台：封面 + 状态 + 歌名（不显示歌手名）+ 上一首 / 主题粉播放键 / 下一首 + 底部精致进度线。
 */
enum class IslandMode { COMPACT, INFO, CONSOLE }

@Composable
fun IslandPill(
    state: PlayerState,
    mode: IslandMode,
    width: Dp,
    height: Dp,
    scale: Float,
    opaque: Boolean,
    opacity: Float,
    showArtistInInfo: Boolean = false,
    onClick: () -> Unit,
    /** 展开的控制台里点封面：回到主窗口的播放页。信息卡不传（点卡片升级控制台）。 */
    onCoverClick: (() -> Unit)? = null,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val track = state.current ?: return
    val playing = state.playing && !state.buffering
    val duration = if (state.durationMs > 0) state.durationMs else track.durationMs
    val shape = RoundedCornerShape(minOf(height / 2, 22.dp * scale))
    val interaction = remember { MutableInteractionSource() }
    // 鼠标经过灵动岛本体时不提亮底色，保持沉稳一致的深色质感。
    val fill = if (opaque) IslandPalette.solid else IslandPalette.fill
    val fillAlpha = if (opaque) 1f else opacity.coerceIn(0.4f, 1f)

    // 从当前封面提取一抹极淡的色调微光，藏在封面左侧背后，随切歌柔和过渡（底色本身保持纯色）。
    val imageLoader = LocalImageLoader.current
    val extractedGlow by produceState<Color?>(initialValue = null, track.coverUrl) {
        val url = track.coverUrl
        if (url.isBlank()) {
            value = null
            return@produceState
        }
        val bitmap = runCatching { imageLoader.load(url) }.getOrNull()
        value = if (bitmap == null) {
            null
        } else {
            withContext(Dispatchers.Default) {
                runCatching { extractCoverGlowColor(bitmap) }.getOrNull()
            }
        }
    }
    val coverGlow by animateColorAsState(
        targetValue = extractedGlow ?: IslandPalette.accent,
        animationSpec = tween(620),
        label = "islandCoverGlow",
    )

    Box(
        modifier
            .size(width, height)
            .clip(shape)
            .background(fill.copy(alpha = fillAlpha))
            .border(1.dp, Brush.verticalGradient(listOf(IslandPalette.rimTop, IslandPalette.rimBottom)), shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        // 极淡的内层封面色调微光：只柔和晕染在封面附近，绝不破坏纯深底的高对比度。
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.height * 0.62f, size.height * 0.5f)
            val radius = size.width * 0.44f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        coverGlow.copy(alpha = if (playing) 0.15f else 0.08f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }

        Crossfade(
            targetState = mode,
            animationSpec = tween(if (mode == IslandMode.COMPACT) 130 else 200),
            label = "islandContent",
        ) { current ->
            when (current) {
                IslandMode.COMPACT -> CompactContent(track, playing, scale)
                IslandMode.INFO -> InfoCardContent(
                    track = track,
                    state = state,
                    playing = playing,
                    scale = scale,
                    showArtist = showArtistInInfo,
                )
                IslandMode.CONSOLE -> ConsoleCardContent(
                    track = track,
                    state = state,
                    playing = playing,
                    duration = duration,
                    scale = scale,
                    onCoverClick = onCoverClick,
                    onPrev = onPrev,
                    onPlayPause = onPlayPause,
                    onNext = onNext,
                )
            }
        }
    }
}

/** 收起态：封面 + 歌名 + 4 根精致音浪。 */
@Composable
private fun CompactContent(track: Track, playing: Boolean, scale: Float) {
    Row(
        Modifier.fillMaxSize().padding(start = 9.dp * scale, end = 13.dp * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(track.coverUrl, Modifier.size(28.dp * scale), corner = 10.dp * scale, showIcon = false, thumbnail = true)
        Spacer(Modifier.width(10.dp * scale))
        Text(
            track.name.ifBlank { "正在播放" },
            color = if (playing) IslandPalette.text else IslandPalette.dim,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp * scale))
        IslandWaveBars(
            color = if (playing) IslandPalette.accent else IslandPalette.faint,
            playing = playing,
            modifier = Modifier.size(width = 22.dp * scale, height = 13.dp * scale),
        )
    }
}

/**
 * 信息卡：不显示进度线，整卡垂直居中呼吸感拉满；
 * 右侧精简为 44dp 宽的 4 根灵动频谱条，把更多宽度还给歌名；歌手名按设置开关可选显示。
 */
@Composable
private fun InfoCardContent(
    track: Track,
    state: PlayerState,
    playing: Boolean,
    scale: Float,
    showArtist: Boolean,
) {
    val label = when {
        state.buffering -> "缓冲中"
        playing -> "正在播放"
        else -> "已暂停"
    }
    Row(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 15.dp * scale),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(track.coverUrl, Modifier.size(54.dp * scale), corner = 15.dp * scale)
        Spacer(Modifier.width(13.dp * scale))
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(5.dp * scale)
                        .clip(CircleShape)
                        .background(if (playing) IslandPalette.accent else IslandPalette.faint),
                )
                Spacer(Modifier.width(6.dp * scale))
                Text(
                    label,
                    color = if (playing) IslandPalette.accent else IslandPalette.dim,
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.6.sp,
                )
            }
            Spacer(Modifier.height(if (showArtist) 3.dp * scale else 5.dp * scale))
            Text(
                track.name.ifBlank { "正在播放" },
                color = IslandPalette.text,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showArtist && track.artists.isNotBlank()) {
                Spacer(Modifier.height(2.dp * scale))
                Text(
                    track.artists,
                    color = IslandPalette.dim,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp * scale))
        Box(
            Modifier.width(42.dp * scale).height(44.dp * scale),
            contentAlignment = Alignment.Center,
        ) {
            IslandWaveBars(
                color = if (playing) IslandPalette.accent else IslandPalette.faint,
                playing = playing,
                modifier = Modifier.size(width = 24.dp * scale, height = 16.dp * scale),
            )
        }
    }
}

/**
 * 控制台卡片：不显示歌手名，保留主题粉播放键并精调三键比例间距；
 * 底部使用带暂停变灰与末端柔光点的精致 2.5dp 进度线。
 */
@Composable
private fun ConsoleCardContent(
    track: Track,
    state: PlayerState,
    playing: Boolean,
    duration: Long,
    scale: Float,
    onCoverClick: (() -> Unit)?,
    onPrev: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
) {
    val progress = if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val label = when {
        state.buffering -> "缓冲中"
        playing -> "正在播放"
        else -> "已暂停"
    }
    val coverInteraction = remember { MutableInteractionSource() }
    val barColor by animateColorAsState(
        targetValue = if (playing) IslandPalette.accent else IslandPalette.pausedBar,
        animationSpec = tween(220),
        label = "islandProgressColor",
    )

    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 15.dp * scale, end = 15.dp * scale, top = 12.dp * scale, bottom = 10.dp * scale),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            val coverModifier = if (onCoverClick != null) {
                Modifier
                    .size(50.dp * scale)
                    .clip(RoundedCornerShape(14.dp * scale))
                    .clickable(interactionSource = coverInteraction, indication = null, onClick = onCoverClick)
            } else {
                Modifier.size(50.dp * scale)
            }
            CoverArt(track.coverUrl, coverModifier, corner = 14.dp * scale)
            Spacer(Modifier.width(12.dp * scale))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(5.dp * scale)
                            .clip(CircleShape)
                            .background(if (playing) IslandPalette.accent else IslandPalette.faint),
                    )
                    Spacer(Modifier.width(6.dp * scale))
                    Text(
                        label,
                        color = if (playing) IslandPalette.accent else IslandPalette.dim,
                        fontSize = 9.5.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.6.sp,
                    )
                }
                Spacer(Modifier.height(4.dp * scale))
                Text(
                    track.name.ifBlank { "正在播放" },
                    color = IslandPalette.text,
                    fontSize = 14.5.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp * scale))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp * scale),
            ) {
                IslandButton(Icons.Rounded.SkipPrevious, "上一首", 28.dp * scale, onClick = onPrev)
                IslandPlayButton(playing, if (state.buffering) "缓冲中" else "播放/暂停", scale, onPlayPause)
                IslandButton(Icons.Rounded.SkipNext, "下一首", 28.dp * scale, onClick = onNext)
            }
        }
        Spacer(Modifier.height(8.dp * scale))
        // 精致 2.5dp 进度线：左右略收进 2dp，播放时末端带柔光微点，暂停时平滑褪为中性灰。
        IslandProgressLine(
            progress = progress.coerceAtLeast(0.03f),
            color = barColor,
            glowing = playing,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp * scale)
                .height(6.dp * scale),
        )
    }
}

@Composable
private fun IslandProgressLine(
    progress: Float,
    color: Color,
    glowing: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val barH = (size.height * 0.44f).coerceIn(2f, 4f)
        val top = (size.height - barH) * 0.5f
        val radius = CornerRadius(barH * 0.5f, barH * 0.5f)
        // 底轨
        drawRoundRect(
            color = IslandPalette.track,
            topLeft = Offset(0f, top),
            size = Size(size.width, barH),
            cornerRadius = radius,
        )
        // 进度填充
        val fillW = (size.width * progress.coerceIn(0f, 1f)).coerceAtLeast(barH)
        drawRoundRect(
            color = color,
            topLeft = Offset(0f, top),
            size = Size(fillW, barH),
            cornerRadius = radius,
        )
        // 播放态进度末端柔光头
        if (glowing) {
            val headX = fillW.coerceIn(barH, size.width - barH * 0.5f)
            val cy = size.height * 0.5f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(headX, cy),
                    radius = barH * 2.4f,
                ),
                radius = barH * 2.4f,
                center = Offset(headX, cy),
            )
            drawCircle(
                color = Color(0xFFFFD4E3),
                radius = barH * 0.62f,
                center = Offset(headX, cy),
            )
        }
    }
}

/** 3 根奇数对称的灵动音浪柱，视觉平衡耐看。 */
@Composable
private fun IslandWaveBars(color: Color, playing: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "islandWave")
    val a by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 0.96f,
        animationSpec = infiniteRepeatable(tween(430, easing = LinearEasing), RepeatMode.Reverse),
        label = "wa",
    )
    val b by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
        label = "wb",
    )
    val c by transition.animateFloat(
        initialValue = 0.40f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(370, easing = LinearEasing), RepeatMode.Reverse),
        label = "wc",
    )
    Canvas(modifier) {
        val heights = floatArrayOf(
            if (playing) a else 0.30f,
            if (playing) b else 0.56f,
            if (playing) c else 0.38f,
        )
        val count = heights.size
        val barWidth = size.width / (count * 2f - 1f)
        val gap = barWidth
        heights.forEachIndexed { index, h ->
            val bh = (size.height * h).coerceAtLeast(barWidth)
            drawRoundRect(
                color = color,
                topLeft = Offset(index * (barWidth + gap), (size.height - bh) * 0.5f),
                size = Size(barWidth, bh),
                cornerRadius = CornerRadius(barWidth * 0.5f, barWidth * 0.5f),
            )
        }
    }
}

/** 上一首 / 下一首：悬停才浮出一圈浅色底，平时是纯图标。 */
@Composable
private fun IslandButton(icon: ImageVector, description: String, size: Dp, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (hovered) Color(0x1FFFFFFF) else Color.Transparent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = IslandPalette.text, modifier = Modifier.size(size * 0.56f))
    }
}

/** 播放 / 暂停：保留主题粉实心圆，尺寸微调到更利落精致的比例。 */
@Composable
private fun IslandPlayButton(playing: Boolean, description: String, scale: Float, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .size(32.dp * scale)
            .clip(CircleShape)
            .background(if (hovered) Color(0xFFFF8AB1) else IslandPalette.accent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            description,
            tint = Color(0xFF1A0710),
            modifier = Modifier.size(17.dp * scale),
        )
    }
}

/** 轻量 12×12 网格取色：挑封面里最具情绪代表性的饱和主色作为灵动岛内层柔光。 */
private fun extractCoverGlowColor(bitmap: ImageBitmap): Color? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val cols = min(12, w)
    val rows = min(12, h)
    val single = IntArray(1)
    var rSum = 0f
    var gSum = 0f
    var bSum = 0f
    var weightSum = 0f
    for (gy in 0 until rows) {
        val py = ((gy + 0.5f) * h / rows).toInt().coerceIn(0, h - 1)
        for (gx in 0 until cols) {
            val px = ((gx + 0.5f) * w / cols).toInt().coerceIn(0, w - 1)
            bitmap.readPixels(single, startX = px, startY = py, width = 1, height = 1)
            val argb = single[0]
            if (((argb ushr 24) and 0xFF) < 180) continue
            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val s = if (maxC <= 0.001f) 0f else (maxC - minC) / maxC
            if (maxC < 0.16f || s < 0.15f) continue
            val weight = (0.3f + s * 1.6f) * (1f - abs(maxC - 0.65f) * 0.6f).coerceAtLeast(0.25f)
            rSum += r * weight
            gSum += g * weight
            bSum += b * weight
            weightSum += weight
        }
    }
    if (weightSum <= 0.01f) return null
    return Color(
        red = (rSum / weightSum).coerceIn(0.25f, 1f),
        green = (gSum / weightSum).coerceIn(0.25f, 1f),
        blue = (bSum / weightSum).coerceIn(0.25f, 1f),
        alpha = 1f,
    )
}
