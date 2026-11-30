package app.listentogether.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.AppState
import app.listentogether.core.MusicSource
import app.listentogether.core.PlayerState
import app.listentogether.core.Page
import app.listentogether.core.RepeatMode
import app.listentogether.core.formatDuration
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors

@Composable
fun PlayerBar(modifier: Modifier = Modifier, compact: Boolean = false) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val party by app.party.state.collectAsState()
    val track = state.current
    val duration = if (state.durationMs > 0) state.durationMs else track?.durationMs ?: 0L
    val progress = if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    var lastVolume by remember { mutableFloatStateOf(0.8f) }

    Column(
        modifier
            .fillMaxWidth()
            .height(88.dp)
            .shadow(18.dp, RoundedCornerShape(28.dp), clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(RoundedCornerShape(28.dp))
            .background(AppColors.panelFill)
            .border(1.dp, AppColors.panelBorder, RoundedCornerShape(28.dp))
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            // 左：歌曲信息
            Row(Modifier.width(if (compact) 232.dp else 330.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = track != null) { app.nowPlayingOpen = true },
                ) {
                    CoverArt(track?.coverUrl.orEmpty(), Modifier.size(56.dp), corner = 14.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        track?.name ?: "选择一首歌开始",
                        color = AppColors.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier,
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (track != null) {
                            SourceBadge(track.source)
                            Spacer(Modifier.width(7.dp))
                        }
                        Text(
                            when {
                                state.buffering && track != null ->
                                    "缓冲中 " + (state.bufferProgress * 100).toInt().coerceIn(0, 100) + "%"
                                else -> track?.artists ?: "网易云 / QQ 音乐"
                            },
                            color = AppColors.textDim,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    state.error?.let { error ->
                        Text(
                            error,
                            color = AppColors.danger,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 中：控制 + 进度
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    PlayerIcon(
                        icon = Icons.Rounded.Shuffle,
                        tint = if (state.shuffle) AppColors.accent else AppColors.textFaint,
                        size = 16.dp,
                    ) { app.player.toggleShuffle() }
                    PlayerIcon(Icons.Rounded.SkipPrevious, size = 22.dp) { app.player.previous() }
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(AppColors.accent)
                            .clickable(enabled = track != null) { app.player.toggle() },
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = if (state.buffering && !state.playing) "buffering" else if (state.playing) "playing" else "paused",
                            transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(120)) },
                            label = "play",
                        ) { mode ->
                            if (mode == "buffering") {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = Color(0xFF1A0710),
                                    strokeWidth = 2.4.dp,
                                )
                            } else {
                                Icon(
                                    if (mode == "playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (mode == "playing") "暂停" else "播放",
                                    tint = Color(0xFF1A0710),
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                    PlayerIcon(Icons.Rounded.SkipNext, size = 22.dp) { app.player.next() }
                    PlayerIcon(
                        icon = if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        tint = if (state.repeat != RepeatMode.OFF) AppColors.accent else AppColors.textFaint,
                        size = 16.dp,
                    ) { app.player.cycleRepeat() }
                }
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        formatDuration(state.positionMs),
                        color = AppColors.textFaint,
                        fontSize = 10.sp,
                        modifier = Modifier.width(42.dp),
                    )
                    SeekBar(
                        progress = progress,
                        onSeek = { v -> if (duration > 0) app.player.seekTo((v * duration).toLong()) },
                        modifier = Modifier.weight(1f),
                        enabled = track != null,
                    )
                    Text(
                        formatDuration(duration),
                        color = AppColors.textFaint,
                        fontSize = 10.sp,
                        modifier = Modifier.width(42.dp),
                    )

                }
            }

            // 右：一起听 / 音量 / 音质 / 队列
            Row(
                Modifier.width(if (compact) 150.dp else 320.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                if (party.inRoom) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.success.copy(alpha = 0.12f))
                            .clickable { app.page = Page.Party }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(AppColors.success))
                        Spacer(Modifier.width(6.dp))
                        Text("一起听 · ${party.members.size} 人", color = AppColors.success, fontSize = 10.sp)
                    }
                    Spacer(Modifier.width(10.dp))
                }
                PlayerIcon(
                    icon = when {
                        state.volume <= 0.01f -> Icons.Rounded.VolumeOff
                        state.volume < 0.45f -> Icons.Rounded.VolumeDown
                        else -> Icons.Rounded.VolumeUp
                    },
                    size = 18.dp,
                ) {
                    if (state.volume > 0.01f) {
                        lastVolume = state.volume
                        app.setVolume(0f)
                    } else {
                        app.setVolume(if (lastVolume > 0.01f) lastVolume else 0.7f)
                    }
                }
                if (!compact) {
                    Slider(
                        value = state.volume,
                        onValueChange = { app.setVolume(it) },
                        modifier = Modifier.width(82.dp).height(24.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = AppColors.text,
                            activeTrackColor = AppColors.textDim,
                            inactiveTrackColor = Color.White.copy(alpha = 0.12f),
                        ),
                    )
                }
                Spacer(Modifier.width(6.dp))
                if (track != null) {
                    QualityChip(app, state)
                    Spacer(Modifier.width(8.dp))
                }
                PlayerIcon(Icons.Rounded.QueueMusic, size = 18.dp) { app.queueOpen = !app.queueOpen }
            }
        }
    }
}

@Composable
private fun PlayerIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    size: androidx.compose.ui.unit.Dp = 18.dp,
    tint: Color = AppColors.textDim,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size))
    }
}

/** 音量右侧的音质按钮：点开列出当前歌曲实际可用的档位，切换只影响这一首。 */
@Composable
private fun QualityChip(app: AppState, state: PlayerState) {
    var open by remember { mutableStateOf(false) }
    val current = state.qualityOptions.firstOrNull { it.key == state.quality }
    val label = current?.label?.substringBefore(' ') ?: when (state.quality) {
        "standard" -> "标准"
        "higher" -> "较高"
        else -> "极高"
    }
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(AppColors.accent.copy(alpha = 0.14f))
                .clickable { open = true }
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.GraphicEq,
                contentDescription = "音质",
                tint = AppColors.accentSoft,
                modifier = Modifier.size(12.dp),
            )
            Spacer(Modifier.width(3.dp))
            Text(label, color = AppColors.accentSoft, fontSize = 10.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (state.qualityOptions.isEmpty()) {
                DropdownMenuItem(
                    text = { Text("正在探测可用的音质…", color = AppColors.textDim, fontSize = 12.sp) },
                    onClick = { open = false },
                )
            }
            state.qualityOptions.sortedByDescending { it.br }.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            option.label + if (option.key == state.quality) "   ✓" else "",
                            color = AppColors.text,
                            fontSize = 12.sp,
                        )
                    },
                    onClick = {
                        open = false
                        app.player.switchQuality(option.key)
                    },
                )
            }
        }
    }
}
