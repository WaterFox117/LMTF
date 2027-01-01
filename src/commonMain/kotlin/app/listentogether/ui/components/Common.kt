package app.listentogether.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.AppState
import app.listentogether.core.MusicSource
import app.listentogether.core.ToastKind
import app.listentogether.core.PlayerState
import app.listentogether.core.QualityInfo
import app.listentogether.core.Track
import app.listentogether.core.formatDuration
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.theme.AppColors

@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(26.dp),
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .shadow(16.dp, shape, clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(shape)
            .background(AppColors.panelFill)
            .border(1.dp, AppColors.panelBorder, shape),
    ) {
        content()
    }
}

private sealed interface CoverLoadState {
    data object Empty : CoverLoadState
    data object Loading : CoverLoadState
    data class Ready(val bitmap: ImageBitmap) : CoverLoadState
}

@Composable
fun CoverArt(
    url: String,
    modifier: Modifier = Modifier,
    corner: Dp = 14.dp,
    showIcon: Boolean = true,
    /** 保留参数兼容；桌面端已按专辑规范 Key 单份缓存，无需为小图重复拉取。 */
    thumbnail: Boolean = false,
) {
    val loader = LocalImageLoader.current
    val imageUrl = url.trim()
    if (imageUrl == "local:liked") {
        Box(
            modifier
                .clip(RoundedCornerShape(corner))
                .background(
                    Brush.linearGradient(
                        listOf(
                            AppColors.accent.copy(alpha = if (AppColors.isLight) 0.92f else 0.88f),
                            AppColors.violet.copy(alpha = if (AppColors.isLight) 0.82f else 0.78f),
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.Favorite,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.94f),
                modifier = Modifier.fillMaxSize(0.46f),
            )
        }
        return
    }
    val cached = remember(imageUrl, loader) {
        if (imageUrl.isBlank()) null else loader.peek(imageUrl)
    }
    val state by produceState<CoverLoadState>(
        initialValue = when {
            imageUrl.isBlank() -> CoverLoadState.Empty
            cached != null -> CoverLoadState.Ready(cached)
            else -> CoverLoadState.Loading
        },
        imageUrl,
    ) {
        if (imageUrl.isBlank()) {
            value = CoverLoadState.Empty
            return@produceState
        }
        val hit = loader.peek(imageUrl)
        if (hit != null) {
            value = CoverLoadState.Ready(hit)
            return@produceState
        }
        // 切歌时新封面尚未到达：立刻停止显示上一首封面并切入加载动画。
        value = CoverLoadState.Loading
        val loaded = runCatching { loader.load(imageUrl) }.getOrNull()
        value = if (loaded != null) CoverLoadState.Ready(loaded) else CoverLoadState.Empty
    }
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    listOf(AppColors.accent.copy(alpha = 0.36f), AppColors.violet.copy(alpha = 0.26f), AppColors.cyan.copy(alpha = 0.16f)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        when (val current = state) {
            is CoverLoadState.Ready -> {
                Image(
                    bitmap = current.bitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            is CoverLoadState.Loading -> {
                CoverLoadingShimmer(showSpinner = !thumbnail)
            }
            is CoverLoadState.Empty -> {
                if (showIcon) {
                    Icon(
                        Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.fillMaxSize(0.34f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverLoadingShimmer(showSpinner: Boolean) {
    val transition = rememberInfiniteTransition(label = "coverShimmer")
    val sweep by transition.animateFloat(
        initialValue = -0.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "coverSweep",
    )
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val startX = w * sweep - w * 0.45f
            val endX = w * sweep + w * 0.45f
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = if (AppColors.isLight) 0.42f else 0.22f),
                        Color.Transparent,
                    ),
                    start = Offset(startX, 0f),
                    end = Offset(endX, h),
                ),
            )
        }
        if (showSpinner) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                color = Color.White.copy(alpha = 0.82f),
                trackColor = Color.White.copy(alpha = 0.16f),
                strokeWidth = 2.4.dp,
            )
        }
    }
}

@Composable
fun SourceBadge(source: MusicSource, modifier: Modifier = Modifier) {
    val color = if (source == MusicSource.NETEASE) Color(0xFFFF5C7A) else Color(0xFF39C5BB)
    Text(
        text = source.shortLabel,
        color = color,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.13f))
            .border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun SectionTitle(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = AppColors.text)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AppColors.textDim)
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    tint: Color = AppColors.text,
    background: Color = AppColors.hover,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (hovered) AppColors.selected else background)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(size * 0.48f))
    }
}

@Composable
fun PrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(AppColors.accent.copy(alpha = if (hovered) 1f else 0.92f))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = AppColors.onAccent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, color = AppColors.onAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}

@Composable
fun GhostPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            // 浅色主题下白叠加几乎看不见，改成主题的中性色
            .background(if (hovered) AppColors.hover else Color.Transparent)
            .border(1.dp, AppColors.border, RoundedCornerShape(50))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = AppColors.text, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = AppColors.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun EqualizerBars(color: Color = AppColors.accent, modifier: Modifier = Modifier, playing: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "eq")
    val a by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Reverse),
        label = "a",
    )
    val b by transition.animateFloat(
        initialValue = 0.9f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse),
        label = "b",
    )
    val c by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(360, easing = LinearEasing), RepeatMode.Reverse),
        label = "c",
    )
    Canvas(modifier) {
        val heights = floatArrayOf(if (playing) a else 0.3f, if (playing) b else 0.55f, if (playing) c else 0.4f)
        val barWidth = size.width / 7f
        val gap = barWidth
        heights.forEachIndexed { index, h ->
            val barHeight = size.height * h
            drawRoundRect(
                color = color,
                topLeft = androidx.compose.ui.geometry.Offset(index * (barWidth + gap), (size.height - barHeight) / 2f),
                size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f),
            )
        }
    }
}

@Composable
fun TrackRow(
    track: Track,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onAddToQueue: (() -> Unit)? = null,
    addToQueueIcon: ImageVector = Icons.Rounded.PlaylistAdd,
    addToQueueDescription: String = "加入待播放队列",
    trailing: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // 手机竖屏只保留「序号 / 封面 / 歌名+歌手 / 加队列」；
    // 专辑、时长、音源徽章在窄屏上会把歌名挤到只剩省略号。
    val compact = LocalIsCompact.current
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                when {
                    isCurrent -> AppColors.accent.copy(alpha = 0.09f)
                    hovered -> AppColors.hover
                    else -> Color.Transparent
                },
            )
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) {
                EqualizerBars(playing = isPlaying, modifier = Modifier.size(width = 18.dp, height = 16.dp))
            } else {
                Text(
                    text = (index + 1).toString().padStart(2, '0'),
                    color = if (hovered) AppColors.text else AppColors.textFaint,
                    fontSize = 12.sp,
                )
            }
        }
        CoverArt(track.coverUrl, Modifier.size(44.dp), corner = 10.dp, thumbnail = true)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1.4f)) {
            Text(
                track.name,
                color = if (isCurrent) AppColors.accentSoft else AppColors.text,
                fontSize = 14.sp,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(track.artists, color = AppColors.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!compact) {
            Text(
                text = track.album,
                color = AppColors.textFaint,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            Text(track.durationText, color = AppColors.textDim, fontSize = 12.sp, modifier = Modifier.width(48.dp))
            SourceBadge(track.source, Modifier.width(64.dp))
        }
        if (onAddToQueue != null) {
            Spacer(Modifier.width(4.dp))
            val addAlpha = if (compact || hovered || isCurrent) 1f else 0.32f
            Box(
                Modifier
                    .size(if (compact) 42.dp else 28.dp)
                    .alpha(addAlpha)
                    .clip(CircleShape)
                    .background(if (hovered) AppColors.hover else Color.Transparent)
                    .clickable { onAddToQueue() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    addToQueueIcon,
                    contentDescription = addToQueueDescription,
                    tint = if (hovered) AppColors.textDim else AppColors.textFaint,
                    modifier = Modifier.size(if (compact) 19.dp else 17.dp),
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(6.dp))
            trailing()
        }
    }
}

@Composable
fun SeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** true 时拖动过程中持续回调（音量用），false 时只在松手后回调（进度条用） */
    live: Boolean = false,
) {
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf(progress) }
    LaunchedEffect(progress, dragging) { if (!dragging) local = progress }
    var widthPx by remember { mutableIntStateOf(1) }
    val shown = if (dragging) local else progress

    fun at(x: Float): Float = if (widthPx <= 1) 0f else (x / widthPx).coerceIn(0f, 1f)

    val compact = LocalIsCompact.current
    Canvas(
        modifier
            .fillMaxWidth()
            .height(if (compact) 32.dp else 22.dp)
            .onSizeChanged { widthPx = it.width }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    local = at(offset.x)
                    onSeek(local)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        local = at(offset.x)
                    },
                    onDragEnd = {
                        dragging = false
                        onSeek(local)
                    },
                    onDragCancel = { dragging = false },
                ) { change, _ ->
                    change.consume()
                    local = at(change.position.x)
                    if (live) onSeek(local)
                }
            },
    ) {
        val cy = size.height / 2f
        val trackH = 4.dp.toPx()
        val thumbR = 6.dp.toPx()
        val alpha = if (enabled) 1f else 0.4f

        // 底轨：一整条，颜色很淡
        drawRoundRect(
            color = AppColors.text.copy(alpha = 0.14f * alpha),
            topLeft = Offset(0f, cy - trackH / 2f),
            size = Size(size.width, trackH),
            cornerRadius = CornerRadius(trackH / 2f),
        )
        // 已播放：从 0 一直到滑块中心，和滑块连成一体
        val x = thumbR + (size.width - 2 * thumbR) * shown.coerceIn(0f, 1f)
        if (shown > 0.001f) {
            drawRoundRect(
                color = AppColors.accent.copy(alpha = alpha),
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(x, trackH),
                cornerRadius = CornerRadius(trackH / 2f),
            )
        }
        // 滑块：圆形，落在已播放段末端
        drawCircle(
            color = AppColors.accent.copy(alpha = alpha),
            radius = if (dragging) thumbR * 1.15f else thumbR,
            center = Offset(x, cy),
        )
    }
}
@Composable
fun EmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Search,
) {
    Column(
        modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(74.dp)
                .clip(CircleShape)
                .background(AppColors.hover),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = AppColors.textFaint, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(title, color = AppColors.text, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, color = AppColors.textDim, fontSize = 12.sp)
    }
}

@Composable
fun ErrorState(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.ErrorOutline, null, tint = AppColors.danger, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(12.dp))
        Text(message, color = AppColors.textDim, fontSize = 13.sp)
        if (onRetry != null) {
            Spacer(Modifier.height(14.dp))
            GhostPill("重试", onRetry)
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier, text: String = "正在加载…") {
    Column(
        modifier.fillMaxWidth().padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val transition = rememberInfiniteTransition(label = "loading")
        val angle by transition.animateFloat(
            0f,
            360f,
            infiniteRepeatable(tween(1100, easing = LinearEasing)),
            label = "angle",
        )
        Box(
            Modifier
                .size(28.dp)
                .rotate(angle)
                .border(2.dp, AppColors.accent.copy(alpha = 0.8f), CircleShape),
        )
        Spacer(Modifier.height(14.dp))
        Text(text, color = AppColors.textDim, fontSize = 12.sp)
    }
}

@Composable
fun ToastHost(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        app.toasts.forEach { toast ->
            key(toast.id) {
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                ) {
                    val color = when (toast.kind) {
                        ToastKind.SUCCESS -> AppColors.success
                        ToastKind.ERROR -> AppColors.danger
                        ToastKind.INFO -> AppColors.cyan
                    }
                    Row(
                        Modifier
                            .shadow(14.dp, RoundedCornerShape(50), clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.surface.copy(alpha = 0.96f))
                            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(6.dp).clip(CircleShape).background(color),
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(toast.text, color = AppColors.text, fontSize = 12.sp, maxLines = 2)
                    }
                }
            }
        }
    }
}

@Composable
fun TagChip(text: String, selected: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        text = text,
        color = if (selected) AppColors.onAccent else AppColors.textDim,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) AppColors.accent
                else if (hovered) AppColors.selected
                else AppColors.hover,
            )
            .border(1.dp, if (selected) AppColors.accent else AppColors.borderSoft, RoundedCornerShape(50))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

fun sourceColor(source: MusicSource): Color =
    if (source == MusicSource.NETEASE) Color(0xFFFF5C7A) else Color(0xFF39C5BB)

/** 音量右侧的音质按钮：点开列出当前歌曲实际可用的档位，切换只影响这一首。 */
@Composable
fun QualitySelector(app: AppState, state: PlayerState) {
    var open by remember { mutableStateOf(false) }
    val current = state.qualityOptions.firstOrNull { it.key == state.quality }
    // 胶囊上只放档位名（"无损"/"极高"），采样率 / 码率放在下拉项里：
    // 完整写法（"无损 44.1kHz"）在房间里有「一起听」徽标时会被挤成两行，
    // 把播放胶囊撑高、顺便把队列按钮顶出去。
    val full = current?.label ?: when (state.quality) {
        "standard" -> "标准"
        "higher" -> "较高"
        "lossless" -> "无损"
        else -> "极高"
    }
    val label = full.substringBefore(' ')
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
            Text(
                label,
                color = AppColors.accentSoft,
                fontSize = 10.sp,
                maxLines = 1,
                softWrap = false,
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            offset = DpOffset(0.dp, 6.dp),
            shape = RoundedCornerShape(16.dp),
            containerColor = AppColors.surface,
            tonalElevation = 0.dp,
            shadowElevation = 12.dp,
            border = BorderStroke(1.dp, if (AppColors.isLight) AppColors.panelBorder else AppColors.border),
            modifier = Modifier.width(196.dp),
        ) {
            Column(
                Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    "选择音质",
                    color = AppColors.textFaint,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
                if (state.qualityOptions.isEmpty()) {
                    Text(
                        "正在探测可用的音质…",
                        color = AppColors.textDim,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
                state.qualityOptions.sortedWith(
                    compareByDescending<QualityInfo> { it.format == "flac" }
                        .thenByDescending { it.sampleRate }
                        .thenByDescending { it.br },
                ).forEach { option ->
                    val selected = option.key == state.quality
                    val rowInteraction = remember(option.key) { MutableInteractionSource() }
                    val rowHovered by rowInteraction.collectIsHoveredAsState()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when {
                                    selected -> AppColors.accent.copy(alpha = if (AppColors.isLight) 0.11f else 0.17f)
                                    rowHovered -> AppColors.hover
                                    else -> Color.Transparent
                                },
                            )
                            .hoverable(rowInteraction)
                            .clickable {
                                open = false
                                app.player.switchQuality(option.key)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            option.label,
                            color = if (selected) AppColors.accent else AppColors.text,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = AppColors.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
