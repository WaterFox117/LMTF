package app.listentogether.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.Page
import app.listentogether.core.RepeatMode
import app.listentogether.core.formatDuration
import app.listentogether.ui.LocalApp
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.QualitySelector
import app.listentogether.ui.components.SeekBar
import app.listentogether.ui.theme.AppColors

/**
 * 手机端全屏舞台：封面是唯一焦点，标题 / 歌手居中，控制条在拇指区，歌词在下半屏。
 *
 * 和桌面舞台的区别不是「换皮」，是观看距离和操作方式变了：
 * 封面不再塞进 42% 宽的左栏，而是占满宽度；音量交给系统音量键；所有可点目标 ≥ 48dp。
 */
@Composable
fun MobileStagePage(onClose: () -> Unit) {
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
            runCatching {
                if (lyricScrollInitialized) listState.animateScrollToItem(target) else listState.scrollToItem(target)
            }
            lyricScrollInitialized = true
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp),
    ) {
        val coverSize = minOf(maxWidth, maxHeight * 0.40f).coerceAtMost(360.dp)

        Column(Modifier.fillMaxSize()) {
            // 顶部：下拉收起 + 状态 + 队列。标题保持小号，不跟封面抢焦点。
            Row(
                Modifier.fillMaxWidth().height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StageIcon(Icons.Rounded.KeyboardArrowDown, "收起") { onClose() }
                Text(
                    "正在播放",
                    color = AppColors.textFaint,
                    fontSize = 10.sp,
                    letterSpacing = 2.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                StageIcon(Icons.Rounded.QueueMusic, "播放队列") { app.queueOpen = !app.queueOpen }
            }

            if (track == null) {
                EmptyStage(onBrowse = { app.page = Page.Home })
                return@Column
            }

            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CoverArt(
                    track.coverUrl,
                    Modifier
                        .size(coverSize)
                        .border(1.dp, AppColors.panelBorder, RoundedCornerShape(28.dp)),
                    corner = 28.dp,
                )
            }
            Spacer(Modifier.height(20.dp))

            Text(
                track.name,
                color = AppColors.text,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(5.dp))
            Text(
                listOf(track.artists, track.album).filter { it.isNotBlank() }.joinToString("  ·  "),
                color = AppColors.textDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatDuration(state.positionMs),
                    color = AppColors.textFaint,
                    fontSize = 10.sp,
                    modifier = Modifier.width(40.dp),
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
                    fontSize = 10.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(40.dp),
                )
            }

            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                StageIcon(
                    Icons.Rounded.Shuffle,
                    "随机",
                    tint = if (state.shuffle) AppColors.accent else AppColors.textFaint,
                ) { app.player.toggleShuffle() }
                StageIcon(Icons.Rounded.SkipPrevious, "上一首", size = 30.dp) { app.player.previous() }
                PlayOrb(state.buffering && !state.playing, state.playing) { app.player.toggle() }
                StageIcon(Icons.Rounded.SkipNext, "下一首", size = 30.dp) { app.player.next() }
                StageIcon(
                    if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    "循环",
                    tint = if (state.repeat != RepeatMode.OFF) AppColors.accent else AppColors.textFaint,
                ) { app.player.cycleRepeat() }
            }

            Spacer(Modifier.height(10.dp))

            // 歌词：当前行加粗，其余退到 faint；点击整行跳转到该句。
            if (lyrics == null || lyrics.lines.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        if (state.lyricsLoading) "歌词加载中…" else "这首歌还没有歌词",
                        color = AppColors.textFaint,
                        fontSize = 13.sp,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    item { Spacer(Modifier.height(6.dp)) }
                    itemsIndexed(lyrics.lines) { index, line ->
                        val isActive = index == active
                        Text(
                            line.text.ifBlank { "…" },
                            color = if (isActive) AppColors.text else AppColors.textFaint,
                            fontSize = if (isActive) 18.sp else 14.sp,
                            lineHeight = if (isActive) 26.sp else 21.sp,
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { app.player.seekTo(line.timeMs) }
                                .padding(vertical = 2.dp),
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }

            Row(
                Modifier.fillMaxWidth().height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QualitySelector(app, state)
                Spacer(Modifier.weight(1f))
                Text(
                    "${state.queue.size} 首队列",
                    color = AppColors.textFaint,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { app.queueOpen = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun StageIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    size: androidx.compose.ui.unit.Dp = 22.dp,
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
            .size(66.dp)
            .clip(CircleShape)
            .background(AppColors.accent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                color = Color(0xFF23101A),
                strokeWidth = 2.6.dp,
            )
        } else {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "暂停" else "播放",
                tint = Color(0xFF23101A),
                modifier = Modifier.size(31.dp),
            )
        }
    }
}

@Composable
private fun EmptyStage(onBrowse: () -> Unit) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(88.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(AppColors.panelFill)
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
        Text("去曲库挑一首，或者直接搜索", color = AppColors.textFaint, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        Text(
            "去曲库",
            color = Color(0xFF1A0710),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(AppColors.accent)
                .clickable(onClick = onBrowse)
                .padding(horizontal = 22.dp, vertical = 11.dp),
        )
    }
}
