package app.listentogether.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.QueueItem
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
fun QueueDrawer(width: androidx.compose.ui.unit.Dp = 390.dp) {
    val app = LocalApp.current
    // 队列很长时不要跟着每 200ms 的播放进度重组整个抽屉，只订阅队列与当前播放实例。
    val queueSnapshot by remember(app.player) {
        app.player.state.map { Triple(it.queue, it.currentItemId, it.index) }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.let { Triple(it.queue, it.currentItemId, it.index) })
    val (queue, currentItemId, currentIndex) = queueSnapshot
    val party by app.party.state.collectAsState()
    val inRoom = party.inRoom
    val canClear = queue.isNotEmpty() && (!inRoom || party.isHost)

    val light = AppColors.isLight
    val panelFill = if (light) {
        Brush.verticalGradient(listOf(AppColors.surface, AppColors.surfaceHigh))
    } else {
        Brush.verticalGradient(listOf(Color(0xFA15111F), Color(0xFC0C0A13)))
    }
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = app.queueOpen,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (light) Color(0x33000000) else Color(0x55000000))
                    .clickable { app.queueOpen = false },
            )
        }
        val panelShape = RoundedCornerShape(24.dp)
        AnimatedVisibility(
            visible = app.queueOpen,
            enter = slideInHorizontally(
                animationSpec = tween(320, easing = FastOutSlowInEasing),
                initialOffsetX = { it },
            ) + fadeIn(tween(200)),
            exit = slideOutHorizontally(
                animationSpec = tween(260, easing = FastOutLinearInEasing),
                targetOffsetX = { it },
            ) + fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = 48.dp, end = 14.dp, bottom = 14.dp),
        ) {
            Box(
                Modifier
                    .width(width)
                    .fillMaxHeight()
                    .shadow(22.dp, panelShape, clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
                    .clip(panelShape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .background(panelFill)
                    .border(1.dp, if (light) AppColors.panelBorder else AppColors.border, panelShape),
            ) {
                Column(Modifier.fillMaxSize().padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = AppColors.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(9.dp))
                        Text(
                            if (inRoom) "房间队列" else "播放队列",
                            color = AppColors.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${queue.size} 首",
                            color = AppColors.textFaint,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (canClear) {
                            RoomHeaderActionPill("清空", { app.player.clearQueue(upcomingOnly = false) })
                            Spacer(Modifier.width(8.dp))
                        }
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(AppColors.hover)
                                .clickable { app.queueOpen = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, "关闭播放队列", tint = AppColors.textDim, modifier = Modifier.size(15.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    if (queue.isEmpty()) {
                        EmptyState(
                            if (inRoom) "房间里还没排歌" else "还没排上歌",
                            if (inRoom) {
                                "在歌单或搜索结果里点歌，大家就会同步播放；同一首歌也可以重复点播。"
                            } else {
                                "在歌单或搜索结果里点一下「添加下一首播放」，歌就会排到这里按顺序放。"
                            },
                            Modifier.fillMaxSize(),
                            icon = Icons.Rounded.QueueMusic,
                        )
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            itemsIndexed(queue, key = { _, item -> item.itemId }) { index, item ->
                                val isCurrent = item.itemId == currentItemId
                                val isPast = currentIndex >= 0 && index < currentIndex
                                val canRemove = !inRoom || party.isHost ||
                                    (item.addedById == party.myId && (!isCurrent || party.allowGuestControl || party.allowGuestPlayNow))
                                QueueRow(
                                    item = item,
                                    index = index,
                                    isCurrent = isCurrent,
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
}

@Composable
private fun QueueRow(
    item: QueueItem,
    index: Int,
    isCurrent: Boolean,
    isPast: Boolean,
    showRequester: Boolean,
    canRemove: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val track = item.track
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val subtitle = listOfNotNull(
        track.artists.takeIf { it.isNotBlank() },
        if (showRequester) "点播：${item.addedByName}" else null,
    ).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (isPast) 0.62f else 1f)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    isCurrent -> AppColors.accent.copy(alpha = 0.11f)
                    hovered -> AppColors.hover
                    else -> Color.Transparent
                },
            )
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (isCurrent) "▸" else (index + 1).toString(),
            color = if (isCurrent) AppColors.accent else AppColors.textFaint,
            fontSize = 10.sp,
            modifier = Modifier.width(20.dp),
        )
        CoverArt(track.coverUrl, Modifier.size(38.dp), corner = 8.dp, thumbnail = true)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.name.ifBlank { "正在加载歌曲信息…" },
                color = if (isCurrent) AppColors.accentSoft else AppColors.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = AppColors.textFaint, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (canRemove) {
            Icon(
                Icons.Rounded.DeleteOutline,
                "移除",
                tint = AppColors.textFaint,
                modifier = Modifier
                    .size(18.dp)
                    .clickable(onClick = onRemove),
            )
        }
    }
}
