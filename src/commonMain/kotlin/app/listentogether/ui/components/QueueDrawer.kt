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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
import app.listentogether.core.Track
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors

@Composable
fun QueueDrawer(width: androidx.compose.ui.unit.Dp = 390.dp) {
    val app = LocalApp.current
    // 队列很长时不要跟着每 200ms 的播放进度重组整个抽屉，只订阅队列和当前曲目。
    val queue by remember(app.player) {
        app.player.state.map { it.queue }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.queue)
    val currentKey by remember(app.player) {
        app.player.state.map { it.current?.key }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.current?.key)
    // 浅色主题下队列面板是 L4 浮层：不透明 surface + 1dp 描边，不能沿用深色玻璃，
    // 否则整块深色会压在浅色内容上，像一块没跟着换主题的补丁。
    val light = AppColors.isLight
    val panelFill = if (light) {
        Brush.verticalGradient(listOf(AppColors.surface, AppColors.surfaceHigh))
    } else {
        Brush.verticalGradient(listOf(Color(0xFA15111F), Color(0xFC0C0A13)))
    }
    Box(Modifier.fillMaxSize()) {
        // 遮罩只做淡入淡出；面板单独做左右滑动，两者同时进行，像抽屉从右边推出来。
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
                // 下沉到标题栏下方并留呼吸边距，做成与 Dock / PlayerBar 呼应的圆角悬浮岛，不再遮挡右上角窗口按钮。
                .padding(top = 48.dp, end = 14.dp, bottom = 14.dp),
        ) {
            Box(
                Modifier
                    .width(width)
                    .fillMaxHeight()
                    .shadow(22.dp, panelShape, clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
                    .clip(panelShape)
                    // 面板空白处也要吃掉点击，否则会穿透到后面的遮罩上把抽屉关掉。
                    .pointerInput(Unit) { detectTapGestures { } }
                    .background(panelFill)
                    .border(1.dp, if (light) AppColors.panelBorder else AppColors.border, panelShape),
            ) {
                Column(Modifier.fillMaxSize().padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = AppColors.accent, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(9.dp))
                        Text("播放队列", color = AppColors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${queue.size} 首",
                            color = AppColors.textFaint,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (queue.isNotEmpty()) {
                            RoomHeaderActionPill("清空", { app.player.clearQueue() })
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
                            "还没排上歌",
                            "在歌单或搜索结果里点一下「加入队列」，歌就会排到这里，接下来按顺序放。",
                            Modifier.fillMaxSize(),
                            icon = Icons.Rounded.QueueMusic,
                        )
                    } else {
                        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            itemsIndexed(queue, key = { _, t -> t.key }) { index, track ->
                                QueueRow(
                                    track = track,
                                    index = index,
                                    isCurrent = currentKey == track.key,
                                    onClick = { app.player.playAt(index) },
                                    onRemove = { app.player.removeFromQueue(index) },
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
    track: Track,
    index: Int,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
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
                track.name,
                color = if (isCurrent) AppColors.accentSoft else AppColors.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(track.artists, color = AppColors.textFaint, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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
