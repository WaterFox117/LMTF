package app.listentogether.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.party.RoomCard
import app.listentogether.ui.theme.AppColors

/** 一张可在房间主卡片区显示的内容卡；聊天卡只在客户端装了聊天插件时才会出现在列表里。 */
data class RoomCardOption(
    val card: RoomCard,
    val label: String,
)

/**
 * 房间主卡片的切换按钮。
 *
 * - 左键：切到下一张可用卡片；
 * - 右键：展开 Photoshop 工具组式的二级菜单，直接选一张卡片；
 * - 右下角的小三角表示这里还有右键菜单；
 * - 只有一张可用卡片时不显示（由调用方不放进组合树，或这里直接 return）。
 */
@Composable
fun RoomCardSwitcher(
    options: List<RoomCardOption>,
    current: RoomCard,
    onSelect: (RoomCard) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (options.size <= 1) return
    var expanded by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val latestOptions by rememberUpdatedState(options)
    val latestCurrent by rememberUpdatedState(current)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val buttonSize = if (compact) 48.dp else 34.dp
    val corner = RoundedCornerShape(if (compact) 14.dp else 10.dp)

    Box(modifier) {
        Box(
            Modifier
                .size(buttonSize)
                .clip(corner)
                .background(if (hovered || expanded) AppColors.hover else Color.Transparent)
                .border(1.dp, AppColors.border, corner)
                .hoverable(interaction)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type != PointerEventType.Press) continue
                            when {
                                event.buttons.isSecondaryPressed -> {
                                    expanded = true
                                    event.changes.forEach { it.consume() }
                                }
                                event.buttons.isPrimaryPressed -> {
                                    val choices = latestOptions
                                    if (choices.size > 1) {
                                        val index = choices.indexOfFirst { it.card == latestCurrent }
                                        val next = choices[(index + 1) % choices.size]
                                        latestOnSelect(next.card)
                                    }
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.SwapHoriz,
                contentDescription = "切换房间卡片（右键选择）",
                tint = AppColors.text,
                modifier = Modifier.size(if (compact) 20.dp else 16.dp),
            )
            Canvas(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = if (compact) 6.dp else 4.dp)
                    .padding(bottom = if (compact) 5.dp else 4.dp)
                    .size(if (compact) 8.dp else 6.dp),
            ) {
                val path = Path().apply {
                    moveTo(size.width, size.height)
                    lineTo(0f, size.height)
                    lineTo(size.width, 0f)
                    close()
                }
                drawPath(path, AppColors.textDim)
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(190.dp),
        ) {
            options.forEach { option ->
                val selected = option.card == current
                DropdownMenuItem(
                    text = {
                        Text(
                            option.label,
                            color = if (selected) AppColors.accent else AppColors.text,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            option.card.menuIcon(),
                            contentDescription = null,
                            tint = if (selected) AppColors.accent else AppColors.textDim,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = AppColors.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelect(option.card)
                    },
                )
            }
        }
    }
}

private fun RoomCard.menuIcon(): ImageVector = when (this) {
    RoomCard.QUEUE -> Icons.Rounded.QueueMusic
    RoomCard.CHAT -> Icons.Rounded.ChatBubbleOutline
}
