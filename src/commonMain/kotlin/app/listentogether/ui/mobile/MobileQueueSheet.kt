package app.listentogether.ui.mobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.QueueItem
import app.listentogether.ui.LocalApp
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.EmptyState
import app.listentogether.ui.components.EqualizerBars
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.theme.AppColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 移动端底部滑出播放队列（L4 不透明浮层）。
 * 支持向下滑动关闭、房主清空待播/全部、房间内显示点播者与成员撤回。
 */
@Composable
fun MobileQueueSheet() {
    val app = LocalApp.current
    val queueSnapshot by remember(app.player) {
        app.player.state.map { Triple(it.queue, it.currentItemId, it.index) }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.let { Triple(it.queue, it.currentItemId, it.index) })
    val isPlaying by remember(app.player) {
        app.player.state.map { it.playing }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.playing)
    val (queue, currentItemId, currentIndex) = queueSnapshot
    val party by app.party.state.collectAsState()
    val inRoom = party.inRoom
    val canClear = queue.isNotEmpty() && (!inRoom || party.isHost)
    val upcomingCount = remember(queue, currentIndex) {
        if (queue.isEmpty()) 0
        else if (currentIndex < 0) queue.size
        else (queue.size - currentIndex - 1).coerceAtLeast(0)
    }

    val light = AppColors.isLight
    val sheetBg = if (light) {
        Brush.verticalGradient(listOf(AppColors.surface, AppColors.surfaceHigh))
    } else {
        Brush.verticalGradient(listOf(Color(0xFA171322), Color(0xFC0E0B16)))
    }
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = app.queueOpen,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (light) Color(0x3D000000) else Color(0x66000000))
                    .clickable { app.queueOpen = false },
            )
        }

        AnimatedVisibility(
            visible = app.queueOpen,
            enter = slideInVertically(
                animationSpec = tween(280, easing = FastOutSlowInEasing),
                initialOffsetY = { it },
            ),
            exit = slideOutVertically(
                animationSpec = tween(220, easing = FastOutLinearInEasing),
                targetOffsetY = { it },
            ),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.74f)
                    .clip(sheetShape)
                    .background(sheetBg)
                    .border(1.dp, if (light) AppColors.panelBorder else AppColors.border, sheetShape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 18.dp),
            ) {
                // 顶部拖拽指示条 + 标题栏（向下滑关闭）
                Column(
                    Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            var dy = 0f
                            detectVerticalDragGestures(
                                onDragStart = { dy = 0f },
                                onDragEnd = {
                                    if (dy > 90f) app.queueOpen = false
                                    dy = 0f
                                },
                            ) { _, dragAmount ->
                                dy += dragAmount
                            }
                        }
                        .padding(top = 10.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(AppColors.textFaint.copy(alpha = 0.35f)),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = AppColors.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (inRoom) "房间队列" else "播放队列",
                            color = AppColors.text,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${queue.size} 首",
                            color = AppColors.textFaint,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (canClear) {
                            if (inRoom && upcomingCount > 0) {
                                GhostPill("清待播", { app.player.clearQueue(upcomingOnly = true) })
                                Spacer(Modifier.width(6.dp))
                            }
                            GhostPill("清空", { app.player.clearQueue(upcomingOnly = false) })
                            Spacer(Modifier.width(8.dp))
                        }
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(AppColors.hover)
                                .clickable { app.queueOpen = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, "关闭队列", tint = AppColors.textDim, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                if (queue.isEmpty()) {
                    EmptyState(
                        if (inRoom) "房间里还没排歌" else "还没排上歌",
                        if (inRoom) "在发现或搜索里点歌，大家就会同步播放。" else "在歌单或搜索里点一下歌曲即可开始排播。",
                        Modifier.fillMaxSize(),
                        icon = Icons.Rounded.QueueMusic,
                    )
                } else {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(queue, key = { _, item -> item.itemId }) { index, item ->
                            val isCurrent = item.itemId == currentItemId
                            val isPast = currentIndex >= 0 && index < currentIndex
                            val canRemove = !inRoom || party.isHost ||
                                (item.addedById == party.myId && (!isCurrent || party.allowGuestControl || party.allowGuestPlayNow))
                            MobileQueueRow(
                                item = item,
                                index = index,
                                isCurrent = isCurrent,
                                isPlaying = isPlaying,
                                isPast = isPast,
                                showRequester = inRoom && item.addedByName.isNotBlank(),
                                canRemove = canRemove,
                                onClick = { app.player.playQueueItem(item.itemId) },
                                onRemove = { app.player.removeQueueItem(item.itemId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileQueueRow(
    item: QueueItem,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isPast: Boolean,
    showRequester: Boolean,
    canRemove: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val track = item.track
    val subtitle = listOfNotNull(
        track.artists.takeIf { it.isNotBlank() },
        if (showRequester) "点播：${item.addedByName}" else null,
    ).joinToString(" · ")

    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (isPast) 0.6f else 1f)
            .clip(RoundedCornerShape(14.dp))
            .background(if (isCurrent) AppColors.accent.copy(alpha = 0.11f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) {
                EqualizerBars(playing = isPlaying, modifier = Modifier.size(width = 14.dp, height = 13.dp))
            } else {
                Text("${index + 1}", color = AppColors.textFaint, fontSize = 11.sp)
            }
        }
        CoverArt(track.coverUrl, Modifier.size(40.dp), corner = 9.dp, thumbnail = true)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.name.ifBlank { "正在加载歌曲信息…" },
                color = if (isCurrent) AppColors.accentSoft else AppColors.text,
                fontSize = 13.sp,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = AppColors.textDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (canRemove) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.DeleteOutline, "移除", tint = AppColors.textFaint, modifier = Modifier.size(19.dp))
            }
        }
    }
}
