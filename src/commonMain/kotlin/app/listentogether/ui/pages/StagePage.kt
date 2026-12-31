package app.listentogether.ui.pages

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import app.listentogether.core.Page
import app.listentogether.core.RepeatMode
import app.listentogether.core.formatDuration
import app.listentogether.ui.LocalApp
import app.listentogether.ui.components.CircleBackLink
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.QualitySelector
import app.listentogether.ui.components.SeekBar
import app.listentogether.ui.theme.AppColors

/**
 * 舞台页：整个应用的主视角。
 * 左半是封面与播放控制，右半是标题与歌词；不再有“列表 + 底部条”的传统形态。
 */
@Composable
fun StagePage() {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val track = state.current
    val lyrics = state.lyrics
    val listState = rememberLazyListState()
    val active = lyrics?.indexAt(state.positionMs) ?: -1
    var lyricScrollInitialized by remember(track?.key) { mutableStateOf(false) }

    LaunchedEffect(active, track?.key) {
        if (active >= 0) {
            val target = (active - 2).coerceAtLeast(0)
            // 刚进页面时直接定位到当前行；只有播放过程中换行才做滚动动画，避免像“歌词从头滚”。
            runCatching {
                if (lyricScrollInitialized) listState.animateScrollToItem(target) else listState.scrollToItem(target)
            }
            lyricScrollInitialized = true
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 34.dp, vertical = 20.dp)) {
        val stageWidth = maxWidth
        val stageHeight = maxHeight
        val wide = stageWidth > 860.dp
        // 超宽窗口不再把两栏无限拉长：整体内容居中，避免右侧歌词区留下大片空白。
        val contentWidth = minOf(stageWidth, 1240.dp)
        // 封面同时受宽度和高度约束：4K 下不会无限放大，1366×768 下也不会把控制挤到屏幕外。
        // 左栏略大于右栏，让封面成为一屏的焦点，同时右侧正文不再被拉成过宽的空白带。
        val coverSize = minOf(
            contentWidth * (if (wide) 0.46f else 0.5f),
            stageHeight - 190.dp,
        ).coerceAtLeast(180.dp)
        if (track == null) {
            EmptyStage()
            return@BoxWithConstraints
        }
        val coverScale by animateFloatAsState(
            targetValue = if (state.playing) 1f else 0.945f,
            animationSpec = spring(stiffness = 280f, dampingRatio = 0.78f),
            label = "stageCoverBreath",
        )
        val shadowStrength by animateFloatAsState(
            targetValue = if (state.playing) 1f else 0.55f,
            animationSpec = tween(260),
            label = "stageCoverShadow",
        )
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(Modifier.width(contentWidth).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            // 左：封面 + 进度 + 控制
            Column(Modifier.width(coverSize)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .graphicsLayer {
                            scaleX = coverScale
                            scaleY = coverScale
                        }
                        // 投影自己画，不用 Modifier.shadow：它会为阴影单开一个矩形图层，
                        // 在某些合成路径下圆角之外会露出一个小方块（浅色主题下最明显）。
                        // 这里用几层由外到内的圆角矩形叠出柔和感，形状全部是圆的。
                        .drawBehind {
                            val radius = 30.dp.toPx()
                            val spread = 16.dp.toPx() * shadowStrength
                            for (layer in 6 downTo 1) {
                                val s = spread * layer / 6f
                                drawRoundRect(
                                    color = Color.Black.copy(alpha = 0.032f * shadowStrength),
                                    topLeft = Offset(-s * 0.35f, s * 0.45f),
                                    size = Size(size.width + s * 0.7f, size.height + s * 0.55f),
                                    cornerRadius = CornerRadius(radius + s * 0.25f),
                                )
                            }
                        }
                        .clip(RoundedCornerShape(30.dp))
                        .border(1.dp, AppColors.panelBorder, RoundedCornerShape(30.dp)),
                ) {
                    CoverArt(track.coverUrl, Modifier.fillMaxSize(), corner = 30.dp)
                }
                Spacer(Modifier.height(22.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDuration(state.positionMs), color = AppColors.textFaint, fontSize = 10.sp, modifier = Modifier.width(38.dp))
                    SeekBar(
                        progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f,
                        onSeek = { v -> if (state.durationMs > 0) app.player.seekTo((v * state.durationMs).toLong()) },
                        modifier = Modifier.weight(1f),
                    )
                    Text(formatDuration(state.durationMs), color = AppColors.textFaint, fontSize = 10.sp, modifier = Modifier.width(38.dp))
                }
                Spacer(Modifier.height(18.dp))
                // 三段式排布：左右两个次要操作贴边，播放/切歌严格居中，和进度条同宽
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CircleIcon(Icons.Rounded.Shuffle, 17.dp, tint = if (state.shuffle) AppColors.accent else AppColors.textFaint) { app.player.toggleShuffle() }
                    Spacer(Modifier.weight(1f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        CircleIcon(Icons.Rounded.SkipPrevious, 22.dp) { app.player.previous() }
                        PlayOrb(state.buffering && !state.playing, state.playing) { app.player.toggle() }
                        CircleIcon(Icons.Rounded.SkipNext, 22.dp) { app.player.next() }
                    }
                    Spacer(Modifier.weight(1f))
                    CircleIcon(
                        if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        17.dp,
                        tint = if (state.repeat != RepeatMode.OFF) AppColors.accent else AppColors.textFaint,
                    ) { app.player.cycleRepeat() }
                }
                Spacer(Modifier.height(16.dp))
                // 工具行：音量、音质、队列。视觉重量低于主控制，作为“底座”
                var lastVolume by remember { androidx.compose.runtime.mutableFloatStateOf(0.8f) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val volIcon = when {
                        state.volume <= 0.01f -> Icons.Rounded.VolumeOff
                        state.volume < 0.45f -> Icons.Rounded.VolumeDown
                        else -> Icons.Rounded.VolumeUp
                    }
                    CircleIcon(volIcon, 17.dp) {
                        if (state.volume > 0.01f) {
                            lastVolume = state.volume
                            app.setVolume(0f)
                        } else {
                            app.setVolume(if (lastVolume > 0.01f) lastVolume else 0.7f)
                        }
                    }
                    if (coverSize > 250.dp) {
                        Spacer(Modifier.width(4.dp))
                        SeekBar(
                            progress = state.volume,
                            onSeek = { app.setVolume(it) },
                            modifier = Modifier.width(104.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    QualitySelector(app, state)
                    Spacer(Modifier.width(10.dp))
                    CircleIcon(Icons.Rounded.QueueMusic, 18.dp) { app.queueOpen = !app.queueOpen }
                }
            }

            Spacer(Modifier.width(if (wide) 54.dp else 30.dp))

            // 右：标题 + 歌词
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("正在播放", color = AppColors.textFaint, fontSize = 10.sp, letterSpacing = 2.sp)
                    app.stageBackPage?.let {
                        Spacer(Modifier.weight(1f))
                        CircleBackLink(onClick = { app.backFromStage() })
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    track.name,
                    color = AppColors.text,
                    fontSize = if (wide) 38.sp else 28.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = if (wide) 46.sp else 36.sp,
                    letterSpacing = (-0.5).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    listOf(track.artists, track.album).filter { it.isNotBlank() }.joinToString("  ·  "),
                    color = AppColors.textDim,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(28.dp))
                // 歌词正文比标题块再右移一点，但高亮框从标题左边线开始，文字在框内留 16dp 呼吸。
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    if (lyrics == null || lyrics.lines.isEmpty()) {
                        Text(
                            if (state.lyricsLoading) "歌词加载中…" else "这首歌还没有歌词",
                            color = AppColors.textFaint,
                            fontSize = 14.sp,
                        )
                    } else {
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                // 上下柔和羽化遮罩：彻底消除歌词滚动时被区域边界硬刀截断的生硬感。
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    val topFade = (34.dp.toPx() / size.height).coerceIn(0.04f, 0.16f)
                                    val bottomFade = (54.dp.toPx() / size.height).coerceIn(0.06f, 0.24f)
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            topFade to Color.Black,
                                            (1f - bottomFade) to Color.Black,
                                            1f to Color.Transparent,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                },
                        ) {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                state = listState,
                                contentPadding = PaddingValues(top = 20.dp, bottom = 52.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                itemsIndexed(lyrics.lines) { index, line ->
                                    StageLyricLine(
                                        text = line.text.ifBlank { "…" },
                                        isActive = index == active,
                                        distance = if (active >= 0) abs(index - active) else 2,
                                        showActiveBox = app.config.highlightActiveLyricBox,
                                        onClick = { app.player.seekTo(line.timeMs) },
                                    )
                                }
                            }
                        }
                    }
                    val next = state.queue.getOrNull(state.index + 1)?.track
                    if (next != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("接下来", color = AppColors.textFaint, fontSize = 10.sp, letterSpacing = 1.sp)
                            Spacer(Modifier.width(10.dp))
                            Text(next.name, color = AppColors.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(6.dp))
                            Text("· ${next.artists}", color = AppColors.textFaint, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun StageLyricLine(
    text: String,
    isActive: Boolean,
    distance: Int,
    showActiveBox: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val targetAlpha = when {
        isActive -> 1f
        hovered -> 0.88f
        distance == 1 -> 0.60f
        distance == 2 -> 0.42f
        else -> 0.28f
    }
    val alpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(220),
        label = "lyricAlpha",
    )
    val textColor by animateColorAsState(
        targetValue = if (isActive) AppColors.text else AppColors.textDim,
        animationSpec = tween(200),
        label = "lyricColor",
    )
    val boxBg by animateColorAsState(
        targetValue = when {
            isActive && showActiveBox -> AppColors.hover
            hovered -> AppColors.hover
            else -> Color.Transparent
        },
        animationSpec = tween(160),
        label = "lyricBoxBg",
    )
    // 直接使用 22sp / 18sp 自然排版（不做外溢 graphicsLayer 缩放），确保圆角底框始终严丝合缝包裹文字不裁边。
    Text(
        text = text,
        color = textColor,
        fontSize = if (isActive) 22.sp else 18.sp,
        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
        lineHeight = if (isActive) 34.sp else 30.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(boxBg)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .graphicsLayer { this.alpha = alpha },
    )
}

@Composable
private fun PlayOrb(buffering: Boolean, playing: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(AppColors.accent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            androidx.compose.material3.CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                color = AppColors.onAccent,
                strokeWidth = 2.6.dp,
            )
        } else {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放",
                tint = AppColors.onAccent,
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

@Composable
private fun CircleIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    size: androidx.compose.ui.unit.Dp,
    tint: Color = AppColors.textDim,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size))
    }
}

@Composable
private fun EmptyStage() {
    val app = LocalApp.current
    Box(Modifier.fillMaxSize()) {
        // 没有歌曲时返回键和有歌曲时保持同一个右上角位置；可以在设置里选择隐藏。
        if (app.stageBackPage != null && !app.config.hideStageBackWhenEmpty) {
            CircleBackLink(
                onClick = { app.backFromStage() },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp),
            )
        }
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(AppColors.panelFill)
                    .border(1.dp, AppColors.panelBorder, RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = AppColors.textFaint, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(22.dp))
            Text("还没有在播放", color = AppColors.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text("从曲库里挑一首，或者直接搜索", color = AppColors.textFaint, fontSize = 12.sp)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostAction("去曲库") { app.page = Page.Home }
                GhostAction("搜索") { app.page = Page.Search }
            }
        }
    }
}

@Composable
private fun GhostAction(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.panelFill)
            .border(1.dp, AppColors.panelBorder, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
    ) {
        Text(text, color = AppColors.text, fontSize = 12.sp)
    }
}
