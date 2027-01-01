package app.listentogether.ui.mobile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.Page
import app.listentogether.core.RepeatMode
import app.listentogether.core.formatDuration
import app.listentogether.ui.LocalApp
import app.listentogether.ui.components.Backdrop
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.components.PrimaryPill
import app.listentogether.ui.components.QualitySelector
import app.listentogether.ui.components.SeekBar
import app.listentogether.ui.components.SourceBadge
import app.listentogether.ui.theme.AppColors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 手机端全屏沉浸舞台：双态切换设计。
 *
 * - 封面焦点态（默认）：大尺寸呼吸封面 + 2 行实时歌词预览 + 拇指黄金控制区 + 音质/下一首/队列；
 * - 沉浸歌词态（点击封面、歌词条或顶栏切换）：整屏释放给羽化滚动歌词，点击任意一句即跳转进度。
 * - 支持在顶栏与封面区域向下滑动收起舞台。
 */
@Composable
fun MobileStagePage(
    lyricsMode: Boolean,
    onLyricsModeChange: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val party by app.party.state.collectAsState()
    val track = state.current
    val lyrics = state.lyrics
    val active = lyrics?.indexAt(state.positionMs) ?: -1

    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val animatedOffsetY by animateFloatAsState(
        targetValue = dragOffsetY,
        animationSpec = spring(stiffness = 500f, dampingRatio = 0.85f),
        label = "stageDismissDrag",
    )

    Box(
        Modifier
            .fillMaxSize()
            .offset { IntOffset(0, animatedOffsetY.roundToInt().coerceAtLeast(0)) }
            .background(AppColors.bg),
    ) {
        Backdrop(
            coverUrl = track?.coverUrl.orEmpty(),
            transparent = false,
            acrylic = false,
            allowMood = false,
        )

        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp),
        ) {
            val coverSize = minOf(maxWidth - 16.dp, maxHeight * 0.40f).coerceIn(200.dp, 340.dp)

            Column(Modifier.fillMaxSize()) {
                // 顶部轻栏（支持下滑收起）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (dragOffsetY > 140f) onClose()
                                    dragOffsetY = 0f
                                },
                                onDragCancel = { dragOffsetY = 0f },
                            ) { _, dragAmount ->
                                if (dragAmount > 0f || dragOffsetY > 0f) {
                                    dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                }
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StageIcon(Icons.Rounded.KeyboardArrowDown, "收起", size = 26.dp) { onClose() }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (party.inRoom) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(AppColors.success.copy(alpha = 0.14f))
                                    .border(1.dp, AppColors.success.copy(alpha = 0.32f), RoundedCornerShape(50))
                                    .clickable {
                                        onLyricsModeChange(false)
                                        app.page = Page.Party
                                    }
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(AppColors.success))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "一起听 · ${party.members.size.coerceAtLeast(1)} 人",
                                    color = AppColors.success,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        } else if (track != null) {
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(AppColors.hover)
                                    .border(1.dp, AppColors.borderSoft, RoundedCornerShape(50))
                                    .padding(3.dp),
                            ) {
                                StageModeChip("封面", !lyricsMode) { onLyricsModeChange(false) }
                                StageModeChip("歌词", lyricsMode) { onLyricsModeChange(true) }
                            }
                        } else {
                            Text(
                                "正在播放",
                                color = AppColors.textFaint,
                                fontSize = 11.sp,
                                letterSpacing = 2.sp,
                            )
                        }
                    }
                    StageIcon(Icons.Rounded.QueueMusic, "播放队列") { app.queueOpen = true }
                }

                if (track == null) {
                    EmptyMobileStage(
                        onBrowse = { app.page = Page.Home },
                        onSearch = { app.page = Page.Search },
                    )
                    return@Column
                }

                AnimatedContent(
                    targetState = lyricsMode,
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "stage-mode",
                ) { inLyrics ->
                    if (!inLyrics) {
                        // ---------------- 形态 A：封面焦点态 ----------------
                        val coverScale by animateFloatAsState(
                            targetValue = if (state.playing) 1f else 0.945f,
                            animationSpec = spring(stiffness = 280f, dampingRatio = 0.78f),
                            label = "mobileCoverBreath",
                        )
                        val shadowStrength by animateFloatAsState(
                            targetValue = if (state.playing) 1f else 0.55f,
                            animationSpec = tween(260),
                            label = "mobileCoverShadow",
                        )

                        Column(Modifier.fillMaxSize()) {
                            Spacer(Modifier.weight(0.5f))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .pointerInput(Unit) {
                                        detectVerticalDragGestures(
                                            onDragEnd = {
                                                if (dragOffsetY > 140f) onClose()
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = { dragOffsetY = 0f },
                                        ) { _, dragAmount ->
                                            if (dragAmount > 0f || dragOffsetY > 0f) {
                                                dragOffsetY = (dragOffsetY + dragAmount).coerceAtLeast(0f)
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier
                                        .size(coverSize)
                                        .graphicsLayer {
                                            scaleX = coverScale
                                            scaleY = coverScale
                                        }
                                        .drawBehind {
                                            val radius = 28.dp.toPx()
                                            val spread = 14.dp.toPx() * shadowStrength
                                            for (layer in 5 downTo 1) {
                                                val s = spread * layer / 5f
                                                drawRoundRect(
                                                    color = Color.Black.copy(alpha = 0.032f * shadowStrength),
                                                    topLeft = Offset(-s * 0.35f, s * 0.45f),
                                                    size = Size(size.width + s * 0.7f, size.height + s * 0.55f),
                                                    cornerRadius = CornerRadius(radius + s * 0.25f),
                                                )
                                            }
                                        }
                                        .clip(RoundedCornerShape(28.dp))
                                        .border(1.dp, AppColors.panelBorder, RoundedCornerShape(28.dp))
                                        .clickable { onLyricsModeChange(true) },
                                ) {
                                    CoverArt(track.coverUrl, Modifier.fillMaxSize(), corner = 28.dp)
                                }
                            }

                            Spacer(Modifier.weight(0.5f))

                            // 歌名 + 歌手 + 音源徽标
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        track.name,
                                        color = AppColors.text,
                                        fontSize = 22.sp,
                                        lineHeight = 28.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        listOf(track.artists, track.album).filter { it.isNotBlank() }.joinToString(" · "),
                                        color = AppColors.textDim,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                SourceBadge(track.source)
                            }

                            Spacer(Modifier.height(14.dp))

                            // 2 行实时歌词预览（点击切入沉浸全屏歌词态）
                            val currentLine = lyrics?.lines?.getOrNull(active)?.text?.ifBlank { "…" }
                            val nextLine = lyrics?.lines?.getOrNull(active + 1)?.text?.ifBlank { "" }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(AppColors.hover.copy(alpha = 0.55f))
                                    .clickable { onLyricsModeChange(true) }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                if (currentLine != null) {
                                    Text(
                                        currentLine,
                                        color = AppColors.text,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!nextLine.isNullOrBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            nextLine,
                                            color = AppColors.textFaint,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                } else {
                                    Text(
                                        if (state.lyricsLoading) "歌词加载中…" else "点击查看完整歌词",
                                        color = AppColors.textFaint,
                                        fontSize = 12.sp,
                                    )
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            // 进度条
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    formatDuration(state.positionMs),
                                    color = AppColors.textFaint,
                                    fontSize = 11.sp,
                                    modifier = Modifier.width(42.dp),
                                )
                                SeekBar(
                                    progress = if (state.durationMs > 0) {
                                        (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    },
                                    onSeek = { v -> if (state.durationMs > 0) app.player.seekTo((v * state.durationMs).toLong()) },
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    formatDuration(state.durationMs),
                                    color = AppColors.textFaint,
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(42.dp),
                                )
                            }

                            Spacer(Modifier.height(8.dp))

                            // 拇指区 5 键主控制
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                StageIcon(
                                    Icons.Rounded.Shuffle,
                                    "随机播放",
                                    tint = if (state.shuffle) AppColors.accent else AppColors.textFaint,
                                ) { app.player.toggleShuffle() }
                                StageIcon(Icons.Rounded.SkipPrevious, "上一首", size = 32.dp) { app.player.previous() }
                                PlayOrb(state.buffering && !state.playing, state.playing) { app.player.toggle() }
                                StageIcon(Icons.Rounded.SkipNext, "下一首", size = 32.dp) { app.player.next() }
                                StageIcon(
                                    if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                    "循环模式",
                                    tint = if (state.repeat != RepeatMode.OFF) AppColors.accent else AppColors.textFaint,
                                ) { app.player.cycleRepeat() }
                            }

                            Spacer(Modifier.height(14.dp))

                            // 底部工具行：音质 + 接下来预览 + 歌词切换
                            val nextTrack = state.queue.getOrNull(state.index + 1)?.track
                            Row(
                                Modifier.fillMaxWidth().height(44.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                QualitySelector(app, state)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    if (nextTrack != null) "接下来：${nextTrack.name}" else "${state.queue.size} 首队列",
                                    color = AppColors.textFaint,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { app.queueOpen = true },
                                )
                                StageIcon(Icons.Rounded.Lyrics, "全屏歌词", size = 20.dp) { onLyricsModeChange(true) }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    } else {
                        // ---------------- 形态 B：沉浸全屏歌词态 ----------------
                        val listState = rememberLazyListState()
                        var lyricScrollInitialized by remember(track.key) { mutableStateOf(false) }

                        LaunchedEffect(active, track.key) {
                            if (active >= 0) {
                                val target = (active - 3).coerceAtLeast(0)
                                runCatching {
                                    if (lyricScrollInitialized) {
                                        listState.animateScrollToItem(target)
                                    } else {
                                        listState.scrollToItem(target)
                                    }
                                }
                                lyricScrollInitialized = true
                            }
                        }

                        Column(Modifier.fillMaxSize()) {
                            Spacer(Modifier.height(6.dp))
                            // 顶部迷你歌曲条
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(AppColors.hover.copy(alpha = 0.6f))
                                    .clickable { onLyricsModeChange(false) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CoverArt(track.coverUrl, Modifier.size(40.dp), corner = 10.dp, thumbnail = true)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        track.name,
                                        color = AppColors.text,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        track.artists,
                                        color = AppColors.textDim,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.accent)
                                        .clickable { app.player.toggle() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (state.playing) "暂停" else "播放",
                                        tint = AppColors.onAccent,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            // 全屏羽化歌词
                            if (lyrics == null || lyrics.lines.isEmpty()) {
                                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Text(
                                        if (state.lyricsLoading) "歌词加载中…" else "这首歌还没有歌词",
                                        color = AppColors.textFaint,
                                        fontSize = 14.sp,
                                    )
                                }
                            } else {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                        .drawWithContent {
                                            drawContent()
                                            val topFade = (36.dp.toPx() / size.height).coerceIn(0.05f, 0.16f)
                                            val bottomFade = (52.dp.toPx() / size.height).coerceIn(0.08f, 0.22f)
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
                                        contentPadding = PaddingValues(top = 28.dp, bottom = 64.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        itemsIndexed(lyrics.lines) { index, line ->
                                            MobileLyricLine(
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

                            // 底部精简进度与切回封面
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                QualitySelector(app, state)
                                Spacer(Modifier.width(10.dp))
                                SeekBar(
                                    progress = if (state.durationMs > 0) {
                                        (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    },
                                    onSeek = { v -> if (state.durationMs > 0) app.player.seekTo((v * state.durationMs).toLong()) },
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(6.dp))
                                StageIcon(Icons.Rounded.Album, "返回封面", size = 20.dp) { onLyricsModeChange(false) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StageModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) AppColors.onAccent else AppColors.textDim,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) AppColors.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 5.dp),
    )
}

@Composable
private fun MobileLyricLine(
    text: String,
    isActive: Boolean,
    distance: Int,
    showActiveBox: Boolean,
    onClick: () -> Unit,
) {
    val targetAlpha = when {
        isActive -> 1f
        distance == 1 -> 0.62f
        distance == 2 -> 0.44f
        else -> 0.28f
    }
    val alpha by animateFloatAsState(targetValue = targetAlpha, animationSpec = tween(220), label = "mLyricAlpha")
    val textColor by animateColorAsState(
        targetValue = if (isActive) AppColors.text else AppColors.textDim,
        animationSpec = tween(200),
        label = "mLyricColor",
    )
    val boxBg by animateColorAsState(
        targetValue = if (isActive && showActiveBox) AppColors.hover else Color.Transparent,
        animationSpec = tween(160),
        label = "mLyricBox",
    )

    Text(
        text = text,
        color = textColor,
        fontSize = if (isActive) 21.sp else 16.sp,
        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
        lineHeight = if (isActive) 31.sp else 25.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(boxBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
            .graphicsLayer { this.alpha = alpha },
    )
}

@Composable
private fun StageIcon(
    icon: ImageVector,
    description: String,
    size: Dp = 22.dp,
    tint: Color = AppColors.textDim,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(size))
    }
}

@Composable
private fun PlayOrb(buffering: Boolean, playing: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(68.dp)
            .clip(CircleShape)
            .background(AppColors.accent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                color = AppColors.onAccent,
                strokeWidth = 2.6.dp,
            )
        } else {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放",
                tint = AppColors.onAccent,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

@Composable
private fun EmptyMobileStage(onBrowse: () -> Unit, onSearch: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(88.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(AppColors.surface)
                .border(1.dp, AppColors.panelBorder, RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.QueueMusic,
                contentDescription = null,
                tint = AppColors.textFaint,
                modifier = Modifier.size(32.dp),
            )
        }
        Spacer(Modifier.height(20.dp))
        Text("还没有在播放", color = AppColors.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("去发现页挑一首，或者直接搜索", color = AppColors.textFaint, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryPill("去发现", onBrowse)
            GhostPill("搜索", onSearch)
        }
    }
}
