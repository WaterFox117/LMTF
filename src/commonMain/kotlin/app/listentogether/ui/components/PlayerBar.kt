package app.listentogether.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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

/** 播放胶囊本体高度。底部的收起/展开动画按这个高度算可视区域。 */
val PlayerBarHeight = 88.dp

@Composable
fun PlayerBar(modifier: Modifier = Modifier, compact: Boolean = false) {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    val party by app.party.state.collectAsState()
    val track = state.current
    val duration = if (state.durationMs > 0) state.durationMs else track?.durationMs ?: 0L
    val progress = if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    var lastVolume by remember { mutableFloatStateOf(0.8f) }
    val mood = rememberCoverMood(track?.coverUrl.orEmpty(), enabled = track != null)
    val moodActive = mood.active && mood.palette != null
    val moodPrimary by animateColorAsState(
        targetValue = if (moodActive) Color(mood.palette!!.primaryArgb) else Color.Transparent,
        animationSpec = tween(560),
        label = "barMoodPrimary",
    )
    val moodSecondary by animateColorAsState(
        targetValue = if (moodActive) Color(mood.palette!!.secondaryArgb) else Color.Transparent,
        animationSpec = tween(560),
        label = "barMoodSecondary",
    )
    val moodCoverAlpha by animateFloatAsState(
        targetValue = if (moodActive && mood.bitmap != null) {
            if (AppColors.isLight) {
                (mood.palette!!.lightCoverAlpha * 0.95f * mood.intensity).coerceIn(0f, 0.16f)
            } else {
                (0.16f * mood.intensity).coerceIn(0.06f, 0.26f)
            }
        } else {
            0f
        },
        animationSpec = tween(560),
        label = "barMoodCoverAlpha",
    )
    val capsuleShape = RoundedCornerShape(28.dp)

    Box(
        modifier
            .fillMaxWidth()
            .height(PlayerBarHeight)
            .shadow(18.dp, capsuleShape, clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(capsuleShape)
            .background(AppColors.panelFill)
            .border(1.dp, AppColors.panelBorder, capsuleShape),
    ) {
        // 非舞台页时，音乐情绪沉浸严格收敛在播放胶囊内部，绝不污染整页浏览区的固定美学配色。
        if (mood.bitmap != null && moodCoverAlpha > 0.005f) {
            Image(
                bitmap = mood.bitmap,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(1.4f)
                    .blur(48.dp)
                    .alpha(moodCoverAlpha),
                contentScale = ContentScale.Crop,
            )
        }
        if (moodActive) {
            val isLight = AppColors.isLight
            val boost = (mood.palette!!.glowBoost * mood.intensity).coerceIn(0.5f, 1.6f)
            Canvas(Modifier.fillMaxSize()) {
                val r1 = size.width * 0.36f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            moodPrimary.copy(alpha = ((if (isLight) 0.16f else 0.20f) * boost).coerceIn(0.05f, 0.30f)),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.08f, size.height * 0.5f),
                        radius = r1,
                    ),
                    radius = r1,
                    center = Offset(size.width * 0.08f, size.height * 0.5f),
                )
                val r2 = size.width * 0.32f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            moodSecondary.copy(alpha = ((if (isLight) 0.11f else 0.15f) * boost).coerceIn(0.04f, 0.24f)),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.5f),
                        radius = r2,
                    ),
                    radius = r2,
                    center = Offset(size.width * 0.88f, size.height * 0.5f),
                )
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 10.dp),
        ) {
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            // 左：歌曲信息
            Row(Modifier.width(if (compact) 232.dp else 330.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = track != null) { app.page = Page.Stage },
                ) {
                    CoverArt(track?.coverUrl.orEmpty(), Modifier.size(56.dp), corner = 14.dp, thumbnail = true)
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
                                    color = AppColors.onAccent,
                                    strokeWidth = 2.4.dp,
                                )
                            } else {
                                Icon(
                                    if (mode == "playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (mode == "playing") "暂停" else "播放",
                                    tint = AppColors.onAccent,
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
                        Text(
                            // 窄窗口里只留人数，把宽度让给音质和队列
                            if (compact) "${party.members.size} 人" else "一起听 · ${party.members.size} 人",
                            color = AppColors.success,
                            fontSize = 10.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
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
                    SeekBar(
                        progress = state.volume,
                        onSeek = { app.setVolume(it) },
                        // 房间里有「一起听」徽标占位，音量条收窄一点，别把队列按钮挤出胶囊
                        modifier = Modifier.width(if (party.inRoom) 56.dp else 96.dp),
                        live = true,
                    )
                }
                Spacer(Modifier.width(6.dp))
                if (track != null) {
                    QualitySelector(app, state)
                    Spacer(Modifier.width(8.dp))
                }
                PlayerIcon(Icons.Rounded.QueueMusic, size = 18.dp) { app.queueOpen = !app.queueOpen }
            }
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


