package app.listentogether.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.PlayerState
import app.listentogether.core.Track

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
 * 灵动岛配色和 App 主题无关：它永远是一块深色玻璃。
 * iOS 的灵动岛也是恒定的黑，好处是不管桌面是浅色还是深色、壁纸多花，文字对比度都稳定；
 * 同时也避免了「浅色主题下一块半透明白色胶囊压在白色编辑器上」这种看不见的情况。
 */
private object IslandPalette {
    // 这里的填充色是「不透明」的基色，实际透明度由设置里的「透明度」决定
    val fill = Color(0xFF0A0810)
    val fillHover = Color(0xFF0E0B18)
    val solid = Color(0xFF050409)
    val solidHover = Color(0xFF0B0914)
    val rimTop = Color(0x33FFFFFF)
    val rimBottom = Color(0x0AFFFFFF)
    val text = Color(0xFFF7F3FF)
    val dim = Color(0xFFA9A2BE)
    val faint = Color(0xFF6F6988)
    val accent = Color(0xFFFF6B9D)
    val track = Color(0x1FFFFFFF)
}

/**
 * 三种形态：
 *  - COMPACT  收起，只有封面 + 歌名 + 音浪；
 *  - INFO     切歌时自动展开的信息卡：封面 + 歌名 + 歌手 + 音浪 + 进度；
 *  - CONSOLE  点开才有的控制台：信息卡右侧换成上一首 / 播放暂停 / 下一首。
 * INFO 和 CONSOLE 尺寸一致，切换只是右侧内容交叉淡入，不会让卡片跳大小。
 */
enum class IslandMode { COMPACT, INFO, CONSOLE }

/**
 * 灵动岛本体：一颗会在「胶囊」和「卡片」之间变形的深色玻璃。
 *
 * @param width/height 当前动画尺寸（由窗口层用 spring 驱动）
 * @param mode 当前形态；INFO / CONSOLE 尺寸相同，只有右侧内容不同
 * @param scale 设置里的整体缩放，用来同步圆角封顶
 * @param opaque true = 纯黑不透明，false = 半透明深色玻璃
 * @param opacity 玻璃背景的不透明度
 * @param onClick 点胶囊本体（点按钮不算）
 */
@Composable
fun IslandPill(
    state: PlayerState,
    mode: IslandMode,
    width: Dp,
    height: Dp,
    scale: Float,
    opaque: Boolean,
    opacity: Float,
    onClick: () -> Unit,
    /** 展开的控制台里点封面：回到主窗口的播放器 / 待播放队列。信息卡不传（点卡片升级控制台）。 */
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
    val hovered by interaction.collectIsHoveredAsState()
    val fill = when {
        opaque && hovered -> IslandPalette.solidHover
        opaque -> IslandPalette.solid
        hovered -> IslandPalette.fillHover
        else -> IslandPalette.fill
    }
    val fillAlpha = if (opaque) 1f else opacity.coerceIn(0.4f, 1f)

    Box(
        modifier
            .size(width, height)
            .clip(shape)
            .background(fill.copy(alpha = fillAlpha))
            // 顶部亮、底部暗的 1px 高光：玻璃描边的通用写法，也是 DESIGN.md 里的描边配方
            .border(1.dp, Brush.verticalGradient(listOf(IslandPalette.rimTop, IslandPalette.rimBottom)), shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        Crossfade(
            targetState = mode,
            animationSpec = tween(if (mode == IslandMode.COMPACT) 130 else 200),
            label = "islandContent",
        ) { current ->
            when (current) {
                IslandMode.COMPACT -> CompactContent(track, playing, scale)
                else -> CardContent(
                    track = track,
                    state = state,
                    playing = playing,
                    duration = duration,
                    scale = scale,
                    showControls = current == IslandMode.CONSOLE,
                    onCoverClick = if (current == IslandMode.CONSOLE) onCoverClick else null,
                    onPrev = onPrev,
                    onPlayPause = onPlayPause,
                    onNext = onNext,
                )
            }
        }
    }
}

/** 收起态：封面 + 歌名 + 音浪。高度只有 46，只保留一眼能读完的信息。 */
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
        EqualizerBars(
            color = if (playing) IslandPalette.accent else IslandPalette.faint,
            modifier = Modifier.size(width = 22.dp * scale, height = 13.dp * scale),
            playing = playing,
        )
    }
}

/**
 * 展开态的卡片，两种形态共用一张：左边封面 + 歌名 + 歌手，底部一条很细的进度线。
 * 右侧是唯一的区别——信息卡放跳动的音浪（安静，不抢眼球），
 * 控制台换成上一首 / 播放暂停 / 下一首（只有主动点开才会出现）。
 */
@Composable
private fun CardContent(
    track: Track,
    state: PlayerState,
    playing: Boolean,
    duration: Long,
    scale: Float,
    showControls: Boolean,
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
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 14.dp * scale, end = 14.dp * scale, top = 11.dp * scale, bottom = 11.dp * scale),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp * scale), verticalAlignment = Alignment.CenterVertically) {
            val coverModifier = if (showControls && onCoverClick != null) {
                Modifier
                    .size(56.dp * scale)
                    .clip(RoundedCornerShape(16.dp * scale))
                    .clickable(interactionSource = coverInteraction, indication = null, onClick = onCoverClick)
            } else {
                Modifier.size(56.dp * scale)
            }
            CoverArt(track.coverUrl, coverModifier, corner = 16.dp * scale)
            Spacer(Modifier.width(13.dp * scale))
            Column(Modifier.weight(1f)) {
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
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 2.sp,
                    )
                }
                Spacer(Modifier.height(4.dp * scale))
                Text(
                    track.name.ifBlank { "正在播放" },
                    color = IslandPalette.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp * scale))
                Text(
                    track.artists.ifBlank { "一起听" },
                    color = IslandPalette.dim,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp * scale))
            Crossfade(targetState = showControls, animationSpec = tween(160), label = "islandRight") { controls ->
                if (controls) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp * scale),
                    ) {
                        IslandButton(Icons.Rounded.SkipPrevious, "上一首", 30.dp * scale, onClick = onPrev)
                        IslandPlayButton(playing, if (state.buffering) "缓冲中" else "播放/暂停", scale, onPlayPause)
                        IslandButton(Icons.Rounded.SkipNext, "下一首", 30.dp * scale, onClick = onNext)
                    }
                } else {
                    // 信息卡：音浪占的宽度和控制台差不多，切换时右边的重心不会左右跳
                    Box(
                        Modifier.width(102.dp * scale).height(56.dp * scale),
                        contentAlignment = Alignment.Center,
                    ) {
                        EqualizerBars(
                            color = if (playing) IslandPalette.accent else IslandPalette.faint,
                            modifier = Modifier.size(width = 28.dp * scale, height = 16.dp * scale),
                            playing = playing,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(7.dp * scale))
        // 进度用一条 2dp 的细线，比数字更安静；没有时长时留一小截，表示「已就绪」
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(50))
                .background(IslandPalette.track),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceAtLeast(0.04f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(IslandPalette.accent),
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
        Icon(icon, description, tint = IslandPalette.text, modifier = Modifier.size(size * 0.5f))
    }
}

/** 播放 / 暂停：和主播放胶囊一样用强调色实心圆，一眼能找到。 */
@Composable
private fun IslandPlayButton(playing: Boolean, description: String, scale: Float, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .size(34.dp * scale)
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
            modifier = Modifier.size(18.dp * scale),
        )
    }
}
