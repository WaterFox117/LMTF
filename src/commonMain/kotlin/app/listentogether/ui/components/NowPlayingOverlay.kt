package app.listentogether.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.LyricLine
import app.listentogether.core.RepeatMode
import app.listentogether.core.formatDuration
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors

@Composable
fun NowPlayingOverlay() {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val track = state.current
    val lyrics = state.lyrics
    val duration = if (state.durationMs > 0) state.durationMs else track?.durationMs ?: 0L
    val progress = if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val currentIndex = lyrics?.indexAt(state.positionMs) ?: -1
    val listState = rememberLazyListState()
    var lyricScrollInitialized by remember(track?.key) { mutableStateOf(false) }

    LaunchedEffect(currentIndex, track?.key) {
        if (currentIndex >= 0) {
            val target = (currentIndex - 3).coerceAtLeast(0)
            runCatching {
                if (lyricScrollInitialized) listState.animateScrollToItem(target) else listState.scrollToItem(target)
            }
            lyricScrollInitialized = true
        }
    }

    Box(Modifier.fillMaxSize()) {
        Backdrop(track?.coverUrl.orEmpty())
        Box(Modifier.fillMaxSize().background(Color(0x66000000)))
        Column(Modifier.fillMaxSize().padding(horizontal = 44.dp, vertical = 26.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircleIconButton(Icons.Rounded.ArrowBack, "返回", { app.nowPlayingOpen = false })
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("正在播放", color = AppColors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(track?.album.orEmpty().ifBlank { "一起听 · Listen Together" }, color = AppColors.textFaint, fontSize = 11.sp)
                }
                Spacer(Modifier.weight(1f))
                if (track != null) {
                    SourceBadge(track.source)
                    Spacer(Modifier.width(10.dp))
                    GhostPill("网页版", { app.openUrl(track.link) }, icon = Icons.Rounded.OpenInNew)
                }
            }

            Spacer(Modifier.height(26.dp))
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.width(408.dp).padding(end = 30.dp)) {
                    CoverArt(track?.coverUrl.orEmpty(), Modifier.fillMaxWidth().height(330.dp), corner = 26.dp)
                    Spacer(Modifier.height(20.dp))
                    Text(
                        track?.name ?: "还没有播放歌曲",
                        color = AppColors.text,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        track?.artists ?: "去发现页挑一首吧",
                        color = AppColors.textDim,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(22.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlayerMonoIcon(Icons.Rounded.Shuffle, state.shuffle) { app.player.toggleShuffle() }
                        Spacer(Modifier.width(18.dp))
                        PlayerMonoIcon(Icons.Rounded.SkipPrevious, false, 25.dp) { app.player.previous() }
                        Spacer(Modifier.width(14.dp))
                        Box(
                            Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(AppColors.accent, AppColors.violet)))
                                .clickable(enabled = track != null) { app.player.toggle() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                if (state.playing) "暂停" else "播放",
                                tint = Color(0xFF1A0710),
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        PlayerMonoIcon(Icons.Rounded.SkipNext, false, 25.dp) { app.player.next() }
                        Spacer(Modifier.width(18.dp))
                        PlayerMonoIcon(
                            if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            state.repeat != RepeatMode.OFF,
                        ) { app.player.cycleRepeat() }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatDuration(state.positionMs), color = AppColors.textFaint, fontSize = 10.sp)
                        SeekBar(
                            progress = progress,
                            onSeek = { v -> if (duration > 0) app.player.seekTo((v * duration).toLong()) },
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                            enabled = track != null,
                        )
                        Text(formatDuration(duration), color = AppColors.textFaint, fontSize = 10.sp)
                    }
                }

                Column(Modifier.weight(1f).fillMaxSize()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("歌词", color = AppColors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(10.dp))
                        if (lyrics == null || lyrics.lines.isEmpty()) {
                            Text("暂无歌词", color = AppColors.textFaint, fontSize = 11.sp)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    if (state.lyricsLoading) {
                        LoadingState(text = "正在加载歌词…")
                    } else if (lyrics == null || lyrics.lines.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "这首歌还没有歌词\n去网易云 / QQ 音乐看看吧",
                                color = AppColors.textFaint,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                lineHeight = 22.sp,
                            )
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = listState,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            item { Spacer(Modifier.height(120.dp)) }
                            itemsIndexed(lyrics.lines) { index, line ->
                                LyricRow(
                                    line = line,
                                    current = index == currentIndex,
                                    position = state.positionMs,
                                    onClick = { app.player.seekTo(line.timeMs) },
                                )
                            }
                            item { Spacer(Modifier.height(180.dp)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerMonoIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    size: androidx.compose.ui.unit.Dp = 18.dp,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (active) AppColors.accent else AppColors.textDim, modifier = Modifier.size(size))
    }
}

@Composable
private fun LyricRow(
    line: LyricLine,
    current: Boolean,
    position: Long,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(if (current) 1f else 0.97f, label = "lyricScale")
    Column(
        Modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 4.dp),
    ) {
        if (current && line.words.isNotEmpty()) {
            Text(
                text = buildKaraoke(line, position),
                fontSize = 22.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.SemiBold,
            )
        } else {
            Text(
                text = line.text,
                color = if (current) AppColors.text else AppColors.textFaint,
                fontSize = if (current) 22.sp else 16.sp,
                lineHeight = 30.sp,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
        if (line.translation.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                line.translation,
                color = if (current) AppColors.accentSoft else AppColors.textFaint.copy(alpha = 0.7f),
                fontSize = if (current) 13.sp else 12.sp,
                lineHeight = 19.sp,
            )
        }
    }
}

private fun buildKaraoke(line: LyricLine, position: Long): AnnotatedString = buildAnnotatedString {
    line.words.forEach { word ->
        val active = position >= word.startMs
        withStyle(
            SpanStyle(
                color = if (active) AppColors.accentSoft else AppColors.textFaint,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
        ) {
            append(word.text)
        }
    }
}
