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
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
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
import app.listentogether.ui.theme.AppTheme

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
    val seasonPlugin = app.plugins.seasonTheme
    val seasonSpec = remember(seasonPlugin, AppColors.isLight, app.config.seasonThemeEnabled) {
        if (seasonPlugin != null && app.config.seasonThemeEnabled) {
            runCatching { seasonPlugin.capsuleTheme(AppColors.isLight) }.getOrNull()
        } else {
            null
        }
    }

    val capsuleBg = when (AppColors.theme) {
        AppTheme.LIGHT -> AppColors.surface
        AppTheme.DARK -> AppColors.panelFill
        AppTheme.GLASS -> AppColors.surface
    }
    val swallowClick = remember { MutableInteractionSource() }

    Box(modifier.fillMaxWidth().height(PlayerBarHeight)) {
    Box(
        Modifier
            .fillMaxSize()
            .shadow(18.dp, capsuleShape, clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(capsuleShape)
            .background(capsuleBg)
            .border(1.dp, AppColors.panelBorder, capsuleShape)
            .clickable(interactionSource = swallowClick, indication = null) {},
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
    if (seasonSpec != null && seasonSpec.kind.equals("snow", ignoreCase = true)) {
        SeasonSnowOverlay(
            spec = seasonSpec,
            densityScale = app.config.seasonSnowDensity,
            isLight = AppColors.isLight,
            modifier = Modifier.fillMaxSize(),
        )
    }
    }
}

private data class SnowParticle(
    val xRatio: Float,
    val phaseY: Float,
    val speed: Float,
    val radiusDp: Float,
    val swayAmpDp: Float,
    val swayFreq: Float,
    val swayPhase: Float,
    val isCrystal: Boolean,
    val rotSpeed: Float,
    val rotPhase: Float,
    val alphaBase: Float,
)

/**
 * 底部播放胶囊上的季节落雪与顶部柔和积雪装扮（仅作视觉绘制，不拦截任何点击）。
 * 积雪沿胶囊顶边自然起伏并在两侧圆角肩部平滑收尖；上方飘落柔光雪点与六角雪花晶体。
 */
@Composable
private fun SeasonSnowOverlay(
    spec: app.listentogether.core.plugin.SeasonCapsuleTheme,
    densityScale: Float,
    isLight: Boolean,
    modifier: Modifier = Modifier,
) {
    val count = (spec.particleCount * densityScale.coerceIn(0.4f, 1.8f)).roundToInt().coerceIn(12, 76)
    val particles = remember(count) {
        val rng = Random(20261230)
        List(count) {
            val isCrystal = rng.nextFloat() < 0.28f
            SnowParticle(
                xRatio = 0.03f + rng.nextFloat() * 0.94f,
                phaseY = rng.nextFloat(),
                speed = (0.11f + rng.nextFloat() * 0.16f) * spec.speedScale.coerceIn(0.5f, 1.8f),
                radiusDp = if (isCrystal) 2.4f + rng.nextFloat() * 2.0f else 1.4f + rng.nextFloat() * 2.6f,
                swayAmpDp = 4f + rng.nextFloat() * 11f,
                swayFreq = 0.55f + rng.nextFloat() * 1.05f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                isCrystal = isCrystal,
                rotSpeed = (rng.nextFloat() - 0.5f) * 1.1f,
                rotPhase = rng.nextFloat() * (2f * PI.toFloat()),
                alphaBase = if (isCrystal) 0.62f + rng.nextFloat() * 0.34f else 0.42f + rng.nextFloat() * 0.48f,
            )
        }
    }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var startNanos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { now ->
                if (startNanos == 0L) startNanos = now
                elapsedSec = ((now - startNanos) / 1_000_000_000.0).toFloat()
            }
        }
    }

    Canvas(modifier) {
        val w = size.width
        if (w <= 1f) return@Canvas
        val cornerPx = 28.dp.toPx()
        val skyPx = spec.skyHeightDp.dp.toPx().coerceAtLeast(24.dp.toPx())
        val driftPx = spec.driftHeightDp.dp.toPx().coerceIn(5.dp.toPx(), 16.dp.toPx())

        // 1) 胶囊顶部的柔和起伏积雪帽
        if (spec.showTopDrift) {
            val leftX = (cornerPx * 0.52f).coerceAtMost(w * 0.12f)
            val rightX = w - leftX
            val span = (rightX - leftX).coerceAtLeast(1f)
            val steps = 76
            val snowPath = Path().apply {
                moveTo(leftX, 3.2.dp.toPx())
                for (i in 0..steps) {
                    val u = i.toFloat() / steps
                    val x = leftX + span * u
                    val taper = sin(u * PI).toFloat().coerceAtLeast(0f).pow(0.42f)
                    val mound = (0.58f +
                        0.21f * sin(u * 21.0f + 0.5f) +
                        0.13f * sin(u * 41.0f + 2.1f) +
                        0.08f * sin(u * 67.0f + 0.8f)).coerceIn(0.24f, 1.05f)
                    val y = -driftPx * mound * taper + 1.2.dp.toPx()
                    lineTo(x, y)
                }
                lineTo(rightX, 3.2.dp.toPx())
                // 底边轻贴胶囊上沿，略带自然厚度弧度
                for (i in steps downTo 0) {
                    val u = i.toFloat() / steps
                    val x = leftX + span * u
                    val edgeDip = (1f - sin(u * PI).toFloat().coerceAtLeast(0f).pow(0.55f)) * 2.4.dp.toPx()
                    val baseRipple = sin(u * 17.0f + 1.2f) * 0.45.dp.toPx()
                    lineTo(x, 1.4.dp.toPx() + edgeDip + baseRipple)
                }
                close()
            }

            if (isLight) {
                // 浅色主题下补一层极柔冰蓝投影，让白雪轮廓清晰通透不糊成一片
                val shadowPath = Path().apply {
                    addPath(snowPath, Offset(0f, 1.4.dp.toPx()))
                }
                drawPath(shadowPath, color = Color(0x2A7894BF))
                drawPath(
                    path = snowPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFFFFFF), Color(0xFFF5FAFF), Color(0xFFE4EEFC)),
                        startY = -driftPx,
                        endY = 4.dp.toPx(),
                    ),
                )
                drawPath(
                    path = snowPath,
                    color = Color(0x8ABBD2F2),
                    style = Stroke(width = 0.8.dp.toPx()),
                )
            } else {
                // 深色/玻璃主题：纯白积雪 + 柔和冷白光晕
                val glowPath = Path().apply {
                    addPath(snowPath, Offset(0f, -0.6.dp.toPx()))
                }
                drawPath(glowPath, color = Color(0x26DCEBFF))
                drawPath(
                    path = snowPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFFFFFFFF), Color(0xFFF0F5FF), Color(0xFFDCE7FA)),
                        startY = -driftPx,
                        endY = 4.dp.toPx(),
                    ),
                )
            }
        }

        // 2) 胶囊上方与顶沿飘落的细雪与六角雪花晶体
        val dropBottom = 10.dp.toPx()
        val dropSpan = skyPx + dropBottom
        val crystalStroke = 0.9.dp.toPx()
        val t = elapsedSec
        for (p in particles) {
            val progress = (p.phaseY + t * p.speed) % 1f
            val fadeIn = (progress / 0.18f).coerceIn(0f, 1f)
            val fadeOut = ((1f - progress) / 0.22f).coerceIn(0f, 1f)
            val alpha = (p.alphaBase * fadeIn * fadeOut).coerceIn(0f, 1f)
            if (alpha <= 0.01f) continue

            val sway = sin(t * p.swayFreq + p.swayPhase) * p.swayAmpDp.dp.toPx()
            val cx = (p.xRatio * w + sway).coerceIn(8.dp.toPx(), w - 8.dp.toPx())
            val cy = -skyPx + progress * dropSpan
            val r = p.radiusDp.dp.toPx()

            if (p.isCrystal) {
                val angle = p.rotPhase + t * p.rotSpeed
                val color = if (isLight) Color(0xFF7FA6DC).copy(alpha = alpha * 0.85f) else Color.White.copy(alpha = alpha * 0.92f)
                for (arm in 0 until 3) {
                    val a = angle + arm * (PI.toFloat() / 3f)
                    val dx = cos(a) * r
                    val dy = sin(a) * r
                    drawLine(
                        color = color,
                        start = Offset(cx - dx, cy - dy),
                        end = Offset(cx + dx, cy + dy),
                        strokeWidth = crystalStroke,
                        cap = StrokeCap.Round,
                    )
                    // 每个主枝末端点缀微小雪晶分叉
                    val bx = cx + dx * 0.62f
                    val by = cy + dy * 0.62f
                    val br = r * 0.34f
                    val a1 = a + 0.62f
                    val a2 = a - 0.62f
                    drawLine(color, Offset(bx, by), Offset(bx + cos(a1) * br, by + sin(a1) * br), strokeWidth = crystalStroke * 0.78f, cap = StrokeCap.Round)
                    drawLine(color, Offset(bx, by), Offset(bx + cos(a2) * br, by + sin(a2) * br), strokeWidth = crystalStroke * 0.78f, cap = StrokeCap.Round)
                    val bx2 = cx - dx * 0.62f
                    val by2 = cy - dy * 0.62f
                    drawLine(color, Offset(bx2, by2), Offset(bx2 - cos(a1) * br, by2 - sin(a1) * br), strokeWidth = crystalStroke * 0.78f, cap = StrokeCap.Round)
                    drawLine(color, Offset(bx2, by2), Offset(bx2 - cos(a2) * br, by2 - sin(a2) * br), strokeWidth = crystalStroke * 0.78f, cap = StrokeCap.Round)
                }
            } else {
                val core = if (isLight) Color(0xFFFFFFFF).copy(alpha = alpha) else Color.White.copy(alpha = alpha)
                val halo = if (isLight) Color(0xFF9ABCEB).copy(alpha = alpha * 0.55f) else Color(0xFFE6F0FF).copy(alpha = alpha * 0.35f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(core, halo, Color.Transparent),
                        center = Offset(cx, cy),
                        radius = r * 1.9f,
                    ),
                    radius = r * 1.9f,
                    center = Offset(cx, cy),
                )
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


