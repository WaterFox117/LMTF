package app.listentogether.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.Log
import app.listentogether.core.party.PartyChatMessage
import app.listentogether.core.platform.Platform
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.theme.AppColors
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 房间聊天卡片的内容区（外层 GlassSurface 和标题栏由 PartyPage 提供）。
 *
 * 只有客户端注册了 `RoomChatPlugin` 时，房间主卡片区才会出现「聊天」这张卡；
 * 消息收发与本地持久化由宿主 PartyService 负责，插件只决定文案、快捷短语和消息处理。
 */
@Composable
fun RoomChatContent(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val plugin = app.plugins.roomChat ?: return
    val party by app.party.state.collectAsState()
    val compact = LocalIsCompact.current
    val density = LocalDensity.current

    val placeholder = remember(plugin) { runCatching { plugin.placeholder }.getOrDefault("说点什么…") }
    val maxLength = remember(plugin) {
        runCatching { plugin.maxLength }.getOrDefault(500).coerceIn(1, 500)
    }
    val quickReplies = remember(plugin) {
        runCatching { plugin.quickReplies() }
            .getOrDefault(emptyList())
            .filter { it.isNotBlank() }
            .take(8)
    }
    val chats = party.chats
    val messages = remember(chats, plugin) {
        chats.mapNotNull { message ->
            runCatching { plugin.onMessage(message) }.getOrElse { error ->
                Log.e("room chat plugin onMessage 失败", error)
                message
            }
        }
    }
    val listState = rememberLazyListState()

    // 定期刷新一次时间基线，让消息旁的相对时间保持自然。
    var nowMs by remember { mutableLongStateOf(Platform.nowEpochMs()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = Platform.nowEpochMs()
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            nowMs = Platform.nowEpochMs()
            listState.scrollToItem(messages.lastIndex)
        }
    }

    val send: (String) -> Unit = { raw ->
        val clean = raw.trim()
        if (clean.isNotEmpty()) {
            val processed = runCatching { plugin.beforeSend(clean) }.getOrElse { error ->
                Log.e("room chat plugin beforeSend 失败", error)
                clean
            }
            val text = processed?.trim().orEmpty().take(maxLength)
            if (text.isNotEmpty()) {
                app.party.sendChat(text)
                app.roomChatDraft = ""
            }
        }
    }

    // 统一外层坐标系：跟踪鼠标位置、输入栏区域与悬浮预设气泡热区。
    var rootCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var inputRect by remember { mutableStateOf(Rect.Zero) }
    var mousePos by remember { mutableStateOf<Offset?>(null) }
    var inputHovered by remember { mutableStateOf(false) }
    var inputFocused by remember { mutableStateOf(false) }
    var dockVisible by remember { mutableStateOf(false) }
    var lastInsideZoneMs by remember { mutableLongStateOf(0L) }

    val dockBandHeightPx = with(density) { 74.dp.toPx() }
    val dockPaddingPx = with(density) { 12.dp.toPx() }

    val isInsideInput: (Offset?) -> Boolean = { pos ->
        pos != null && inputRect != Rect.Zero && inputRect.contains(pos)
    }
    val isInsideKeepZone: (Offset?) -> Boolean = { pos ->
        if (pos == null || inputRect == Rect.Zero) {
            false
        } else {
            val expanded = Rect(
                left = inputRect.left - dockPaddingPx,
                top = inputRect.top - dockBandHeightPx,
                right = inputRect.right + dockPaddingPx,
                bottom = inputRect.bottom + dockPaddingPx,
            )
            expanded.contains(pos)
        }
    }

    // 鼠标移出「输入框 + 气泡浮层」热区后，留一段短暂缓冲再收回，避免经过缝隙时闪烁。
    LaunchedEffect(dockVisible, mousePos, inputRect) {
        if (!dockVisible || compact) return@LaunchedEffect
        val pos = mousePos
        if (isInsideKeepZone(pos)) {
            lastInsideZoneMs = Platform.nowEpochMs()
            return@LaunchedEffect
        }
        val elapsed = Platform.nowEpochMs() - lastInsideZoneMs
        val remaining = (260L - elapsed).coerceAtLeast(120L)
        delay(remaining)
        if (!isInsideKeepZone(mousePos)) {
            dockVisible = false
        }
    }

    val inputBorderColor by animateColorAsState(
        targetValue = when {
            inputFocused -> AppColors.accent.copy(alpha = 0.62f)
            inputHovered || dockVisible -> AppColors.accent.copy(alpha = 0.38f)
            else -> AppColors.border
        },
        animationSpec = tween(180),
        label = "chatInputBorder",
    )

    Box(
        modifier
            .onGloballyPositioned { rootCoords = it }
            .pointerInput(compact, quickReplies) {
                if (compact || quickReplies.isEmpty()) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        when (event.type) {
                            PointerEventType.Enter, PointerEventType.Move -> {
                                val pos = event.changes.firstOrNull()?.position
                                mousePos = pos
                                val inInput = isInsideInput(pos)
                                inputHovered = inInput
                                if (inInput) {
                                    dockVisible = true
                                    lastInsideZoneMs = Platform.nowEpochMs()
                                } else if (dockVisible && isInsideKeepZone(pos)) {
                                    lastInsideZoneMs = Platform.nowEpochMs()
                                }
                            }
                            PointerEventType.Exit -> {
                                mousePos = null
                                inputHovered = false
                            }
                        }
                    }
                }
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (messages.isEmpty()) {
                    EmptyChatState(
                        hasQuickReplies = quickReplies.isNotEmpty() && !compact,
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(
                            items = messages,
                            key = { idx, msg -> msg.id.ifBlank { "${msg.timeMs}-$idx" } },
                        ) { index, message ->
                            val mine = !message.system && (
                                (message.fromId.isNotBlank() && message.fromId == party.myId) ||
                                    (message.fromId.isBlank() && message.from.isNotBlank() && message.from == party.myName)
                                )
                            val prev = messages.getOrNull(index - 1)
                            val sameSenderAsPrev = prev != null &&
                                !prev.system &&
                                !message.system &&
                                sameSender(prev, message) &&
                                (message.timeMs - prev.timeMs) in 0L..120_000L
                            ChatBubble(
                                message = message,
                                mine = mine,
                                showHeader = !sameSenderAsPrev,
                                nowMs = nowMs,
                            )
                        }
                    }
                }
            }

            if (compact && quickReplies.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    quickReplies.forEach { reply ->
                        CompactQuickReplyChip(reply = reply, onClick = { send(reply) })
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val inputShape = RoundedCornerShape(22.dp)
            val inputBg = if (AppColors.isLight) {
                AppColors.surface.copy(alpha = 0.94f)
            } else {
                AppColors.surfaceHigh.copy(alpha = 0.72f)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        val root = rootCoords
                        inputRect = if (root != null && root.isAttached && coords.isAttached) {
                            root.localBoundingBoxOf(coords, clipBounds = false)
                        } else {
                            coords.boundsInParent()
                        }
                    }
                    .clip(inputShape)
                    .background(inputBg)
                    .border(1.dp, inputBorderColor, inputShape)
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicTextField(
                    value = app.roomChatDraft,
                    onValueChange = { app.roomChatDraft = it.take(maxLength) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 34.dp, max = 92.dp)
                        .padding(vertical = 7.dp)
                        .onFocusChanged { inputFocused = it.isFocused }
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown &&
                                event.key == Key.Enter &&
                                !event.isShiftPressed
                            ) {
                                send(app.roomChatDraft)
                                true
                            } else {
                                false
                            }
                        },
                    textStyle = TextStyle(color = AppColors.text, fontSize = 13.sp, lineHeight = 19.sp),
                    cursorBrush = SolidColor(AppColors.accent),
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send(app.roomChatDraft) }),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (app.roomChatDraft.isEmpty()) {
                                Text(placeholder, color = AppColors.textFaint, fontSize = 13.sp)
                            }
                            innerTextField()
                        }
                    },
                )
                val canSend = app.roomChatDraft.isNotBlank()
                val sendBg by animateColorAsState(
                    targetValue = if (canSend) AppColors.accent else AppColors.hover,
                    animationSpec = tween(160),
                    label = "chatSendBg",
                )
                val sendScale by animateFloatAsState(
                    targetValue = if (canSend) 1f else 0.94f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.75f),
                    label = "chatSendScale",
                )
                Box(
                    Modifier
                        .size(34.dp)
                        .graphicsLayer {
                            scaleX = sendScale
                            scaleY = sendScale
                        }
                        .clip(CircleShape)
                        .background(sendBg)
                        .clickable(enabled = canSend) { send(app.roomChatDraft) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Send,
                        "发送",
                        tint = if (canSend) {
                            if (AppColors.isLight) Color.White else Color(0xFF1A0710)
                        } else {
                            AppColors.textFaint
                        },
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // 桌面端悬浮预设消息气泡：仅在鼠标悬停到输入框上时浮现，随鼠标灵动微动；
        // 当鼠标朝某颗气泡移动或在它附近瞄准时，该气泡立刻停住等待点击。
        if (!compact && quickReplies.isNotEmpty() && inputRect != Rect.Zero) {
            val dockBottomPadding = with(density) { (inputRect.height + 10.dp.toPx()).toDp() }
            FloatingQuickRepliesDock(
                replies = quickReplies,
                visible = dockVisible,
                mousePos = mousePos,
                inputRect = inputRect,
                rootCoords = rootCoords,
                onSelect = { reply -> send(reply) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = dockBottomPadding),
            )
        }
    }
}

private class BubblePhysics {
    var ox by mutableFloatStateOf(0f)
    var oy by mutableFloatStateOf(0f)
    var vx: Float = 0f
    var vy: Float = 0f
    var baseRect: Rect = Rect.Zero
    /** 运动冻结态：鼠标朝向该气泡移动或放在上面时立刻停住等待点击。 */
    var locked by mutableStateOf(false)
    /** 真实悬停态：只有鼠标真正放到气泡上方时才呈现高亮/放大反馈。 */
    var hovered by mutableStateOf(false)
    var holdUntilSec: Float = 0f
    var focus by mutableFloatStateOf(0f)
}

@Composable
private fun FloatingQuickRepliesDock(
    replies: List<String>,
    visible: Boolean,
    mousePos: Offset?,
    inputRect: Rect,
    rootCoords: LayoutCoordinates?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val reveal by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (visible) {
            spring(stiffness = 380f, dampingRatio = 0.78f)
        } else {
            tween(180)
        },
        label = "quickReplyReveal",
    )

    val states = remember(replies) {
        mutableStateListOf<BubblePhysics>().apply {
            repeat(replies.size) { add(BubblePhysics()) }
        }
    }

    // 物理参数换算到 px，确保不同 DPI 缩放下手感一致。
    val maxOffsetX = with(density) { 11.dp.toPx() }
    val maxOffsetY = with(density) { 7.dp.toPx() }
    val hoverMarginPx = with(density) { 10.dp.toPx() }
    val approachDistPx = with(density) { 300.dp.toPx() }
    val closeHoldMarginPx = with(density) { 38.dp.toPx() }
    val rayCorridorExtraPx = with(density) { 30.dp.toPx() }
    val driftAmpX = with(density) { 3.2.dp.toPx() }
    val driftAmpY = with(density) { 2.4.dp.toPx() }
    val followAmpX = with(density) { 8.5.dp.toPx() }
    val followAmpY = with(density) { 4.2.dp.toPx() }
    val minMoveSpeedPx = with(density) { 36.dp.toPx() }
    val retreatSpeedPx = with(density) { 75.dp.toPx() }

    val latestMouse = remember { mutableStateOf<Offset?>(null) }
    latestMouse.value = mousePos
    val latestInputRect = remember { mutableStateOf(Rect.Zero) }
    latestInputRect.value = inputRect

    // 60fps+ 帧循环驱动灵活随动与「朝某气泡移动即刻停住等待点击」锁定逻辑。
    LaunchedEffect(visible, replies) {
        if (!visible) {
            states.forEach { st ->
                st.locked = false
                st.hovered = false
                st.vx = 0f
                st.vy = 0f
                st.focus = 0f
            }
            return@LaunchedEffect
        }
        var lastFrameNanos = 0L
        var elapsedSec = 0f
        var prevMouse: Offset? = latestMouse.value
        var smoothVel = Offset.Zero

        while (true) {
            withFrameNanos { frameNanos ->
                val dt = if (lastFrameNanos == 0L) {
                    0.016f
                } else {
                    ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.045f)
                }
                lastFrameNanos = frameNanos
                elapsedSec += dt

                val curMouse = latestMouse.value
                if (curMouse != null && prevMouse != null) {
                    val rawVx = (curMouse.x - prevMouse!!.x) / dt
                    val rawVy = (curMouse.y - prevMouse!!.y) / dt
                    smoothVel = Offset(
                        x = smoothVel.x * 0.62f + rawVx * 0.38f,
                        y = smoothVel.y * 0.62f + rawVy * 0.38f,
                    )
                } else {
                    smoothVel = smoothVel * 0.5f
                }
                prevMouse = curMouse

                val speed = hypot(smoothVel.x, smoothVel.y)
                val rect = latestInputRect.value
                val refCenter = if (rect != Rect.Zero) rect.center else Offset.Zero
                val halfSpanX = max(rect.width * 0.5f, 120f)
                val halfSpanY = max(rect.height + 60f, 80f)
                val normMouseX = if (curMouse != null) ((curMouse.x - refCenter.x) / halfSpanX).coerceIn(-1f, 1f) else 0f
                val normMouseY = if (curMouse != null) ((curMouse.y - refCenter.y) / halfSpanY).coerceIn(-1f, 1f) else 0f

                // 第一步：判断鼠标是否正悬停在某个气泡上，或正朝向某一个气泡移动。
                var bestApproachIndex = -1
                var bestApproachScore = 0f
                val hoveredIndices = BooleanArray(states.size)

                if (curMouse != null) {
                    for (i in states.indices) {
                        val st = states[i]
                        val base = st.baseRect
                        if (base == Rect.Zero) continue
                        val exactRect = Rect(
                            left = base.left + st.ox,
                            top = base.top + st.oy,
                            right = base.right + st.ox,
                            bottom = base.bottom + st.oy,
                        )
                        if (exactRect.contains(curMouse)) {
                            hoveredIndices[i] = true
                            continue
                        }
                        val nearRect = Rect(
                            left = base.left + st.ox - hoverMarginPx,
                            top = base.top + st.oy - hoverMarginPx,
                            right = base.right + st.ox + hoverMarginPx,
                            bottom = base.bottom + st.oy + hoverMarginPx,
                        )
                        if (nearRect.contains(curMouse)) {
                            // 刚贴到气泡边缘时也记作朝向接近，只冻住位置不提前触发悬停高亮。
                            if (bestApproachIndex == -1) {
                                bestApproachIndex = i
                                bestApproachScore = 10f
                            }
                            continue
                        }
                        if (speed > minMoveSpeedPx) {
                            val cx = base.center.x + st.ox
                            val cy = base.center.y + st.oy
                            val dx = cx - curMouse.x
                            val dy = cy - curMouse.y
                            val dist = hypot(dx, dy)
                            if (dist > 1f && dist < approachDistPx) {
                                val cosAngle = (smoothVel.x * dx + smoothVel.y * dy) / (speed * dist)
                                val perpDist = dist * sqrt(max(0f, 1f - cosAngle * cosAngle))
                                val corridor = base.width * 0.5f + rayCorridorExtraPx
                                if (cosAngle > 0.72f && (perpDist <= corridor || cosAngle > 0.88f)) {
                                    val score = cosAngle / (1f + dist / (approachDistPx * 0.55f))
                                    if (score > bestApproachScore) {
                                        bestApproachScore = score
                                        bestApproachIndex = i
                                    }
                                }
                            }
                        }
                    }
                }

                // 第二步：更新每个气泡的锁定状态与物理位置。
                for (i in states.indices) {
                    val st = states[i]
                    val base = st.baseRect
                    val isHovered = hoveredIndices[i]
                    val isApproached = (i == bestApproachIndex)

                    if (isHovered || isApproached) {
                        // 鼠标悬停或正朝向该气泡移动：立刻停止移动，锁在当前位置等待点击！
                        st.locked = true
                        st.holdUntilSec = elapsedSec + if (isHovered) 0.36f else 0.34f
                        st.vx = 0f
                        st.vy = 0f
                    } else if (st.locked) {
                        // 防抖保护：鼠标靠近气泡准备点击时通常会减速，不能因为减速就解除锁定。
                        var keepLocked = false
                        if (curMouse != null && base != Rect.Zero) {
                            val cx = base.center.x + st.ox
                            val cy = base.center.y + st.oy
                            val dx = cx - curMouse.x
                            val dy = cy - curMouse.y
                            val dist = hypot(dx, dy)
                            val cosAngle = if (speed > 1f && dist > 1f) {
                                (smoothVel.x * dx + smoothVel.y * dy) / (speed * dist)
                            } else {
                                0f
                            }
                            val retreating = speed > retreatSpeedPx && cosAngle < -0.35f
                            val targetingAnother = bestApproachIndex != -1 && bestApproachIndex != i
                            val closeEnough = dist < base.width * 0.5f + closeHoldMarginPx
                            if (!retreating && !targetingAnother && (elapsedSec <= st.holdUntilSec || closeEnough)) {
                                keepLocked = true
                            }
                        }
                        st.locked = keepLocked
                        if (keepLocked) {
                            st.vx = 0f
                            st.vy = 0f
                        }
                    }

                    st.hovered = isHovered
                    val targetFocus = if (isHovered) 1f else 0f
                    st.focus += (targetFocus - st.focus) * (1f - kotlin.math.exp(-16f * dt))

                    if (st.locked) {
                        // 锁定态严禁位移：原地稳稳等待用户点击。
                        continue
                    }

                    // 自由灵动态：随鼠标产生轻盈错落的视差跟随 + 轻柔微风呼吸 + 微量惯性摆动。
                    val phase = i * 1.47f + 0.35f
                    val weight = 0.82f + (i % 3) * 0.16f
                    val breezeX = sin(elapsedSec * (1.85f + (i % 3) * 0.28f) + phase) * driftAmpX
                    val breezeY = cos(elapsedSec * (2.2f + (i % 2) * 0.35f) + phase * 1.3f) * driftAmpY
                    val swayX = (smoothVel.x * 0.012f).coerceIn(-driftAmpX, driftAmpX) * weight
                    val swayY = (smoothVel.y * 0.008f).coerceIn(-driftAmpY, driftAmpY) * weight

                    val targetX = (normMouseX * followAmpX * weight + breezeX + swayX)
                        .coerceIn(-maxOffsetX, maxOffsetX)
                    val targetY = (normMouseY * followAmpY * weight + breezeY + swayY)
                        .coerceIn(-maxOffsetY, maxOffsetY)

                    // 二阶阻尼弹簧积分，过渡顺滑且生动。
                    val stiffness = 68f
                    val damping = 10.5f
                    val ax = (targetX - st.ox) * stiffness - st.vx * damping
                    val ay = (targetY - st.oy) * stiffness - st.vy * damping
                    st.vx += ax * dt
                    st.vy += ay * dt
                    st.ox = (st.ox + st.vx * dt).coerceIn(-maxOffsetX, maxOffsetX)
                    st.oy = (st.oy + st.vy * dt).coerceIn(-maxOffsetY, maxOffsetY)
                }
            }
        }
    }

    if (reveal <= 0.01f) return

    Row(
        modifier = modifier
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .alpha(reveal.coerceIn(0f, 1f)),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        replies.forEachIndexed { index, reply ->
            val st = states.getOrNull(index) ?: return@forEachIndexed
            // 错峰弹入动画，让每颗气泡像依次冒出来一样轻盈。
            val stagger = ((reveal - index * 0.08f) / (1f - index * 0.08f).coerceAtLeast(0.4f))
                .coerceIn(0f, 1f)
            val riseY = with(density) { ((1f - stagger) * 14.dp.toPx()) }
            val scale = (0.86f + 0.14f * stagger) * (1f + 0.065f * st.focus)
            val elevation by animateDpAsState(
                targetValue = if (st.hovered) 10.dp else 4.dp,
                animationSpec = tween(160),
                label = "bubbleElevation",
            )
            val pillShape = RoundedCornerShape(999.dp)
            val baseFill = if (AppColors.isLight) {
                AppColors.surface.copy(alpha = 0.96f)
            } else {
                AppColors.surfaceHigh.copy(alpha = 0.94f)
            }
            val fill = lerp(
                baseFill,
                if (AppColors.isLight) {
                    lerp(AppColors.surface, AppColors.accent, 0.09f)
                } else {
                    lerp(AppColors.surfaceHigh, AppColors.accent, 0.18f)
                },
                st.focus.coerceIn(0f, 1f),
            )
            val borderColor = lerp(
                if (AppColors.isLight) AppColors.panelBorder else AppColors.border,
                AppColors.accent.copy(alpha = 0.85f),
                st.focus.coerceIn(0f, 1f),
            )
            val dotColor = lerp(
                AppColors.accent.copy(alpha = 0.55f),
                AppColors.accent,
                st.focus.coerceIn(0f, 1f),
            )

            // 外层 Box 锚定未平移的基准位置；内层用 offset 真正移动绘制与点击命中区域，指哪点哪。
            Box(
                modifier = Modifier.onGloballyPositioned { coords ->
                    val root = rootCoords
                    if (root != null && root.isAttached && coords.isAttached) {
                        st.baseRect = root.localBoundingBoxOf(coords, clipBounds = false)
                    }
                },
            ) {
                Row(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = st.ox.roundToInt(),
                                y = (st.oy + riseY).roundToInt(),
                            )
                        }
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            alpha = stagger
                        }
                        .shadow(
                            elevation = elevation,
                            shape = pillShape,
                            clip = false,
                            ambientColor = AppColors.panelShadow,
                            spotColor = AppColors.panelShadow,
                        )
                        .clip(pillShape)
                        .background(fill)
                        .border(1.dp, borderColor, pillShape)
                        .clickable(enabled = visible) { onSelect(reply) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = reply,
                        color = if (st.hovered) AppColors.text else AppColors.text.copy(alpha = 0.88f),
                        fontSize = 12.sp,
                        fontWeight = if (st.hovered) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactQuickReplyChip(reply: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (AppColors.isLight) AppColors.surface.copy(alpha = 0.92f) else AppColors.hover)
            .border(1.dp, AppColors.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(AppColors.accent.copy(alpha = 0.7f)))
        Text(reply, color = AppColors.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun EmptyChatState(hasQuickReplies: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(AppColors.accent.copy(alpha = if (AppColors.isLight) 0.10f else 0.14f))
                .border(1.dp, AppColors.accent.copy(alpha = 0.22f), RoundedCornerShape(15.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.ChatBubbleOutline,
                contentDescription = null,
                tint = AppColors.accent,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "还没有人说话",
            color = AppColors.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(5.dp))
        Text(
            if (hasQuickReplies) "悬停下方输入框可唤出快捷气泡，打个招呼吧。" else "打个招呼吧，房间里的人都会看到。",
            color = AppColors.textFaint,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            lineHeight = 17.sp,
        )
    }
}

@Composable
private fun ChatBubble(
    message: PartyChatMessage,
    mine: Boolean,
    showHeader: Boolean,
    nowMs: Long,
) {
    if (message.system) {
        val playful = message.text.startsWith("🎲") ||
            message.text.contains("❤️") ||
            message.text.contains("👍") ||
            message.text.contains("墨水")
        val chipBg = when {
            playful && AppColors.isLight -> Color(0xFFFCF1F6)
            playful -> AppColors.accent.copy(alpha = 0.14f)
            AppColors.isLight -> Color(0xFFF3EFF9)
            else -> AppColors.surfaceHigh.copy(alpha = 0.72f)
        }
        val chipBorder = when {
            playful -> AppColors.accent.copy(alpha = if (AppColors.isLight) 0.25f else 0.34f)
            AppColors.isLight -> AppColors.panelBorder
            else -> AppColors.borderSoft
        }
        val chipTextColor = when {
            playful -> AppColors.text
            else -> AppColors.textDim
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(chipBg)
                    .border(1.dp, chipBorder, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (playful) {
                    Box(
                        Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(AppColors.accent),
                    )
                }
                Text(
                    message.text,
                    color = chipTextColor,
                    fontSize = 11.sp,
                    fontWeight = if (playful) FontWeight.Medium else FontWeight.Normal,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    val senderName = if (mine) "我" else message.from.ifBlank { "听友" }
    val timeLabel = formatRelativeTime(message.timeMs, nowMs)
    val bubbleShape = if (mine) {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 5.dp)
    } else {
        RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 5.dp, bottomEnd = 16.dp)
    }
    val bubbleBg = if (mine) {
        AppColors.accent.copy(alpha = if (AppColors.isLight) 0.13f else 0.21f)
    } else {
        if (AppColors.isLight) AppColors.surface.copy(alpha = 0.94f) else AppColors.surfaceHigh.copy(alpha = 0.72f)
    }
    val bubbleBorder = if (mine) {
        AppColors.accent.copy(alpha = if (AppColors.isLight) 0.26f else 0.36f)
    } else {
        AppColors.borderSoft
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = if (showHeader) 4.dp else 0.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        if (showHeader) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(start = if (mine) 0.dp else 32.dp, bottom = 4.dp),
            ) {
                Text(
                    senderName,
                    color = if (mine) AppColors.accentSoft else AppColors.textDim,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (timeLabel.isNotBlank()) {
                    Text(timeLabel, color = AppColors.textFaint, fontSize = 10.sp)
                }
            }
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!mine) {
                if (showHeader) {
                    Box(
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(AppColors.hover)
                            .border(1.dp, AppColors.borderSoft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            senderName.take(1).uppercase(),
                            color = AppColors.textDim,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    Spacer(Modifier.width(24.dp))
                }
            }
            Box(
                Modifier
                    .widthIn(max = 360.dp)
                    .clip(bubbleShape)
                    .background(bubbleBg)
                    .border(1.dp, bubbleBorder, bubbleShape)
                    .padding(horizontal = 13.dp, vertical = 8.dp),
            ) {
                Text(
                    message.text,
                    color = AppColors.text,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
        }
    }
}

private fun sameSender(a: PartyChatMessage, b: PartyChatMessage): Boolean =
    if (a.fromId.isNotBlank() && b.fromId.isNotBlank()) {
        a.fromId == b.fromId
    } else {
        a.from == b.from
    }

private fun formatRelativeTime(timeMs: Long, nowMs: Long): String {
    if (timeMs <= 0L) return ""
    val diffSec = ((nowMs - timeMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 45L -> "刚刚"
        diffSec < 3600L -> "${diffSec / 60L} 分钟前"
        diffSec < 86_400L -> "${diffSec / 3600L} 小时前"
        else -> "${diffSec / 86_400L} 天前"
    }
}
