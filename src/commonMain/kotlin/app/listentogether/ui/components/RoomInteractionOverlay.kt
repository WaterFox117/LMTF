package app.listentogether.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.party.PartyInteractionEvent
import app.listentogether.core.platform.Platform
import app.listentogether.core.plugin.RoomInteractionPlugin
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private class ActiveInteraction(
    val event: PartyInteractionEvent,
    val notice: String,
    val seed: Int,
    val durationSec: Float,
    var ageSec: Float = 0f,
)

/**
 * 全房间互动动画与提示浮层（不拦截任何鼠标点击与滚轮事件）。
 *
 * - `heart`：一簇温柔摇摆上升的渐变贝塞尔红心；
 * - `like`：弹性扩张光环 + 四角星芒礼花迸发；
 * - `ink`：逼真水墨泼溅斑块 + 飞散墨滴 + 重力垂流墨痕，停留后缓缓水洗淡出。
 *
 * 已播放事件 id 存放在会话级 `AppState.seenInteractionIds`，并且忽略 4.5 秒前的过时事件，
 * 避免从软件其他页面切换回房间时把历史互动重新触发一遍。
 */
@Composable
fun RoomInteractionOverlay(
    events: List<PartyInteractionEvent>,
    myId: String,
    plugin: RoomInteractionPlugin?,
    modifier: Modifier = Modifier,
) {
    val app = LocalApp.current
    val active = remember { mutableStateListOf<ActiveInteraction>() }
    var frameTick by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(events, plugin, myId) {
        val now = Platform.nowEpochMs()
        val seenIds = app.seenInteractionIds
        for (event in events) {
            val key = event.id.ifBlank { "${event.actionId}-${event.fromId}-${event.timeMs}" }
            if (!seenIds.add(key)) continue
            if (seenIds.size > 120) {
                val first = seenIds.firstOrNull()
                if (first != null) seenIds.remove(first)
            }
            // 在其他页面停留期间产生的较早互动，切回房间后直接跳过，不再补播。
            if (event.timeMs > 0L && now - event.timeMs > 4_500L) continue

            val notice = plugin?.let { p ->
                runCatching { p.formatNotice(event, myId) }.getOrNull()
            }?.takeIf { it.isNotBlank() }
                ?: event.text.ifBlank { "${event.fromName.ifBlank { "听友" }} 触发了 ${event.label.ifBlank { event.actionId }}" }

            val duration = when (event.actionId) {
                "ink" -> 3.5f
                "heart" -> 2.7f
                "like" -> 2.2f
                else -> 2.2f
            }
            active.add(
                ActiveInteraction(
                    event = event,
                    notice = notice,
                    seed = key.hashCode(),
                    durationSec = duration,
                ),
            )
            while (active.size > 6) active.removeAt(0)
        }
    }

    LaunchedEffect(active.size) {
        if (active.isEmpty()) return@LaunchedEffect
        var lastNanos = 0L
        while (active.isNotEmpty()) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) {
                    0.016f
                } else {
                    ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                lastNanos = nanos
                var idx = active.lastIndex
                while (idx >= 0) {
                    val item = active[idx]
                    item.ageSec += dt
                    if (item.ageSec >= item.durationSec) {
                        active.removeAt(idx)
                    }
                    idx--
                }
                frameTick += dt
            }
        }
    }

    if (active.isEmpty()) return

    val accentColor = AppColors.accent
    val isLight = AppColors.isLight

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            // 读取 frameTick 触发每帧重绘
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick
            for (item in active) {
                val p = (item.ageSec / item.durationSec).coerceIn(0f, 1f)
                when (item.event.actionId) {
                    "heart" -> drawHeartShower(item, p, accentColor)
                    "like" -> drawLikeBurst(item, p, accentColor)
                    "ink" -> drawInkSplash(item, p, isLight)
                    else -> drawLikeBurst(item, p, accentColor)
                }
            }
        }

        // 顶部柔和飘出最多 2 条互动提示胶囊
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            active.takeLast(2).forEach { item ->
                val p = (item.ageSec / item.durationSec).coerceIn(0f, 1f)
                val alpha = when {
                    p < 0.12f -> p / 0.12f
                    p > 0.78f -> ((1f - p) / 0.22f).coerceIn(0f, 1f)
                    else -> 1f
                }
                InteractionNoticePill(
                    actionId = item.event.actionId,
                    text = item.notice,
                    modifier = Modifier.alpha(alpha),
                )
            }
        }
    }
}

@Composable
private fun InteractionNoticePill(
    actionId: String,
    text: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(999.dp)
    val iconColor = interactionAccentColor(actionId)
    val bg = if (AppColors.isLight) {
        AppColors.surface.copy(alpha = 0.95f)
    } else {
        AppColors.surfaceHigh.copy(alpha = 0.94f)
    }
    val border = iconColor.copy(alpha = if (AppColors.isLight) 0.30f else 0.42f)

    Row(
        modifier = modifier
            .shadow(10.dp, shape, clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(iconColor.copy(alpha = if (AppColors.isLight) 0.14f else 0.20f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                interactionIcon(actionId),
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(13.dp),
            )
        }
        Text(
            text = text,
            color = AppColors.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

fun interactionIcon(actionId: String): ImageVector = when (actionId) {
    "heart" -> Icons.Rounded.Favorite
    "like" -> Icons.Rounded.ThumbUp
    "ink" -> Icons.Rounded.WaterDrop
    else -> Icons.Rounded.AutoAwesome
}

fun interactionAccentColor(actionId: String): Color = when (actionId) {
    "heart" -> Color(0xFFE84A82)
    "like" -> Color(0xFFE89B2D)
    "ink" -> Color(0xFF4B5578)
    else -> AppColors.accent
}

// ---------------------------------------------------------------- Canvas 特效绘制

private fun DrawScope.drawHeartShower(item: ActiveInteraction, progress: Float, accent: Color) {
    val rng = Random(item.seed)
    val palette = listOf(
        Color(0xFFFF5E96),
        Color(0xFFFF7EB3),
        Color(0xFFFF4D6D),
        accent,
        Color(0xFFFF9EBB),
    )
    val count = 20
    val baseSpanX = size.width * 0.68f
    val originX = size.width * 0.50f

    if (progress < 0.55f) {
        val rp = (progress / 0.55f).coerceIn(0f, 1f)
        val eased = 1f - (1f - rp).pow(3)
        drawCircle(
            color = Color(0xFFFF5E96).copy(alpha = (1f - rp) * 0.22f),
            radius = 28.dp.toPx() + eased * 130.dp.toPx(),
            center = Offset(size.width * 0.5f, size.height * 0.44f),
            style = Stroke(width = (3.dp.toPx() * (1f - rp * 0.6f))),
        )
    }

    for (i in 0 until count) {
        val delayFrac = rng.nextFloat() * 0.28f
        val localP = ((progress - delayFrac) / (1f - delayFrac)).coerceIn(0f, 1f)
        if (localP <= 0f || localP >= 1f) continue

        val startX = originX + (rng.nextFloat() - 0.5f) * baseSpanX
        val startY = size.height * (0.68f + rng.nextFloat() * 0.26f)
        val rise = size.height * (0.42f + rng.nextFloat() * 0.34f)
        val swayAmp = (14f + rng.nextFloat() * 24f).dp.toPx()
        val swayFreq = 1.8f + rng.nextFloat() * 1.6f
        val phase = rng.nextFloat() * (2f * PI.toFloat())
        val baseSize = (10f + rng.nextFloat() * 14f).dp.toPx()
        val rotAmp = (rng.nextFloat() - 0.5f) * 34f
        val color = palette[i % palette.size]

        val easedY = 1f - (1f - localP).pow(2)
        val cx = startX + sin(localP * swayFreq * PI.toFloat() * 2f + phase) * swayAmp
        val cy = startY - easedY * rise

        val scale = when {
            localP < 0.14f -> {
                val t = localP / 0.14f
                0.3f + 0.85f * t
            }
            localP < 0.26f -> {
                val t = (localP - 0.14f) / 0.12f
                1.15f - 0.15f * t
            }
            else -> 1f - (localP - 0.26f) * 0.15f
        }
        val alpha = when {
            localP < 0.12f -> localP / 0.12f
            localP > 0.68f -> ((1f - localP) / 0.32f).coerceIn(0f, 1f)
            else -> 1f
        } * 0.9f

        val radius = baseSize * scale
        translate(cx, cy) {
            rotate(rotAmp * sin(localP * PI.toFloat() * 2f + phase), pivot = Offset.Zero) {
                drawHeartPath(radius, color.copy(alpha = alpha))
            }
        }
    }
}

private fun DrawScope.drawHeartPath(sizePx: Float, color: Color) {
    val path = Path().apply {
        moveTo(0f, sizePx * 0.35f)
        cubicTo(
            -sizePx * 0.95f, -sizePx * 0.25f,
            -sizePx * 0.55f, -sizePx * 0.95f,
            0f, -sizePx * 0.35f,
        )
        cubicTo(
            sizePx * 0.55f, -sizePx * 0.95f,
            sizePx * 0.95f, -sizePx * 0.25f,
            0f, sizePx * 0.35f,
        )
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawLikeBurst(item: ActiveInteraction, progress: Float, accent: Color) {
    val rng = Random(item.seed)
    val center = Offset(
        x = size.width * 0.50f,
        y = size.height * 0.38f,
    )
    val warmGold = Color(0xFFFFB547)
    val coral = Color(0xFFFF7A9E)
    val sky = Color(0xFF67D5F9)
    val palette = listOf(warmGold, accent, coral, sky, Color(0xFFFFD86B))

    // 双层弹性光环扩散
    for (ring in 0..1) {
        val rp = ((progress - ring * 0.08f) / 0.55f).coerceIn(0f, 1f)
        if (rp <= 0f || rp >= 1f) continue
        val eased = 1f - (1f - rp).pow(3)
        val radius = 18.dp.toPx() + eased * (110 + ring * 38).dp.toPx()
        val ringColor = if (ring == 0) warmGold else accent
        drawCircle(
            color = ringColor.copy(alpha = (1f - rp) * 0.42f),
            radius = radius,
            center = center,
            style = Stroke(width = (3.5.dp.toPx() * (1f - rp * 0.7f))),
        )
    }

    // 中心暖光晕
    if (progress < 0.48f) {
        val gp = (progress / 0.48f).coerceIn(0f, 1f)
        val alpha = sin(gp * PI.toFloat()) * 0.22f
        drawCircle(
            color = warmGold.copy(alpha = alpha),
            radius = 52.dp.toPx() * (0.7f + 0.5f * gp),
            center = center,
        )
    }

    // 四角星芒与礼花微粒放射
    val count = 22
    for (i in 0 until count) {
        val angle = (i.toFloat() / count) * (2f * PI.toFloat()) + (rng.nextFloat() - 0.5f) * 0.35f
        val reach = (64f + rng.nextFloat() * 110f).dp.toPx()
        val eased = 1f - (1f - progress).pow(3)
        val gravity = progress * progress * 38.dp.toPx()
        val px = center.x + cos(angle) * reach * eased
        val py = center.y + sin(angle) * reach * eased + gravity
        val alpha = when {
            progress < 0.1f -> progress / 0.1f
            progress > 0.62f -> ((1f - progress) / 0.38f).coerceIn(0f, 1f)
            else -> 1f
        }
        val color = palette[i % palette.size].copy(alpha = alpha * 0.92f)
        val radius = (5.5f + rng.nextFloat() * 6.5f).dp.toPx() * (1f - progress * 0.3f)

        if (i % 3 == 0) {
            drawCircle(color = color, radius = radius * 0.48f, center = Offset(px, py))
        } else {
            translate(px, py) {
                rotate(progress * (120f + (i % 4) * 45f), pivot = Offset.Zero) {
                    drawFourPointStar(radius, color)
                }
            }
        }
    }
}

private fun DrawScope.drawFourPointStar(radius: Float, color: Color) {
    val inner = radius * 0.34f
    val path = Path().apply {
        moveTo(0f, -radius)
        lineTo(inner, -inner)
        lineTo(radius, 0f)
        lineTo(inner, inner)
        lineTo(0f, radius)
        lineTo(-inner, inner)
        lineTo(-radius, 0f)
        lineTo(-inner, -inner)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawInkSplash(item: ActiveInteraction, progress: Float, isLight: Boolean) {
    val rng = Random(item.seed)
    val inkDark = if (isLight) Color(0xFF171520) else Color(0xFF0A0812)
    val inkMid = if (isLight) Color(0xFF282438) else Color(0xFF1E1A30)
    val inkRim = if (isLight) Color(0xFF3E3856) else Color(0xFF5A527A)

    // 瞬间溅开 (0..0.11)，停留并缓缓垂流 (0.11..0.72)，水洗淡化消散 (0.72..1.0)
    val splatScale = if (progress < 0.11f) {
        val t = progress / 0.11f
        1f - (1f - t).pow(3)
    } else {
        1f
    }
    val globalAlpha = when {
        progress < 0.04f -> progress / 0.04f
        progress > 0.72f -> ((1f - progress) / 0.28f).coerceIn(0f, 1f)
        else -> 1f
    } * 0.86f

    // 整体轻微向下滑洗偏移
    val washDrop = if (progress > 0.65f) {
        val t = (progress - 0.65f) / 0.35f
        t * t * 28.dp.toPx()
    } else {
        0f
    }

    val blotCount = 3
    for (b in 0 until blotCount) {
        val cx = size.width * when (b) {
            0 -> 0.44f + (rng.nextFloat() - 0.5f) * 0.14f
            1 -> 0.62f + (rng.nextFloat() - 0.5f) * 0.12f
            else -> 0.30f + (rng.nextFloat() - 0.5f) * 0.10f
        }
        val cy = size.height * when (b) {
            0 -> 0.42f + (rng.nextFloat() - 0.5f) * 0.12f
            1 -> 0.56f + (rng.nextFloat() - 0.5f) * 0.10f
            else -> 0.32f + (rng.nextFloat() - 0.5f) * 0.10f
        } + washDrop

        val baseRadius = (when (b) {
            0 -> 64f
            1 -> 46f
            else -> 36f
        } + rng.nextFloat() * 14f).dp.toPx() * splatScale

        // 1) 主体有机不规则水墨斑
        val lobes = 14
        val radii = FloatArray(lobes) { baseRadius * (0.70f + rng.nextFloat() * 0.56f) }
        val blotPath = buildOrganicBlobPath(cx, cy, radii)
        // 深色主题下添一圈极淡灰紫轮廓，让黑墨在暗底上一样有层次感！
        if (!isLight) {
            drawPath(blotPath, inkRim.copy(alpha = globalAlpha * 0.42f), style = Stroke(width = 2.dp.toPx()))
        }
        drawPath(blotPath, (if (b % 2 == 0) inkDark else inkMid).copy(alpha = globalAlpha))

        // 2) 四周飞散小墨滴
        val dropletCount = 10
        for (d in 0 until dropletCount) {
            val angle = rng.nextFloat() * (2f * PI.toFloat())
            val dist = baseRadius * (1.15f + rng.nextFloat() * 1.25f)
            val dx = cx + cos(angle) * dist
            val dy = cy + sin(angle) * dist + progress * 8.dp.toPx()
            val dr = (2.5f + rng.nextFloat() * 6.5f).dp.toPx() * splatScale
            drawCircle(
                color = inkDark.copy(alpha = globalAlpha * (0.75f + rng.nextFloat() * 0.25f)),
                radius = dr,
                center = Offset(dx, dy),
            )
        }

        // 3) 重力垂流墨水挂泪
        val dripCount = 3
        val dripProgress = ((progress - 0.08f) / 0.85f).coerceIn(0f, 1f)
        for (dr in 0 until dripCount) {
            val offsetX = (rng.nextFloat() - 0.5f) * baseRadius * 1.1f
            val startY = cy + baseRadius * (0.35f + rng.nextFloat() * 0.35f)
            val maxLen = (44f + rng.nextFloat() * 84f).dp.toPx()
            val len = maxLen * (1f - (1f - dripProgress).pow(2))
            val strokeWidth = (4.5f + rng.nextFloat() * 4.5f).dp.toPx()
            if (len > 2f) {
                drawLine(
                    color = inkDark.copy(alpha = globalAlpha * 0.94f),
                    start = Offset(cx + offsetX, startY),
                    end = Offset(cx + offsetX, startY + len),
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = inkDark.copy(alpha = globalAlpha * 0.98f),
                    radius = strokeWidth * 0.66f,
                    center = Offset(cx + offsetX, startY + len),
                )
            }
        }
    }
}

private fun buildOrganicBlobPath(cx: Float, cy: Float, radii: FloatArray): Path {
    val n = radii.size
    val points = Array(n) { i ->
        val angle = (i.toFloat() / n) * (2f * PI.toFloat())
        Offset(cx + cos(angle) * radii[i], cy + sin(angle) * radii[i])
    }
    return Path().apply {
        val firstMid = Offset(
            (points[n - 1].x + points[0].x) * 0.5f,
            (points[n - 1].y + points[0].y) * 0.5f,
        )
        moveTo(firstMid.x, firstMid.y)
        for (i in 0 until n) {
            val curr = points[i]
            val next = points[(i + 1) % n]
            val mid = Offset((curr.x + next.x) * 0.5f, (curr.y + next.y) * 0.5f)
            quadraticTo(curr.x, curr.y, mid.x, mid.y)
        }
        close()
    }
}
