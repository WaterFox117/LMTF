package app.listentogether.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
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
 * 房间主卡片的轻盈切换胶囊。
 *
 * - 左键：直接切到下一张可用卡片；
 * - 右键：展开精致的圆角浮层菜单选择目标卡片；
 * - 只有一张可用卡片时不显示。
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

    val pillShape = RoundedCornerShape(999.dp)
    val bgColor by animateColorAsState(
        targetValue = when {
            expanded -> AppColors.accent.copy(alpha = if (AppColors.isLight) 0.11f else 0.18f)
            hovered -> if (AppColors.isLight) AppColors.surface else AppColors.surfaceHigh
            else -> if (AppColors.isLight) AppColors.surface.copy(alpha = 0.78f) else AppColors.hover
        },
        animationSpec = tween(150),
        label = "roomSwitcherBg",
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            expanded -> AppColors.accent.copy(alpha = 0.45f)
            hovered -> AppColors.accent.copy(alpha = 0.28f)
            else -> if (AppColors.isLight) AppColors.panelBorder else AppColors.borderSoft
        },
        animationSpec = tween(150),
        label = "roomSwitcherBorder",
    )
    val iconTint by animateColorAsState(
        targetValue = if (expanded || hovered) AppColors.accent else AppColors.textDim,
        animationSpec = tween(150),
        label = "roomSwitcherTint",
    )

    Box(modifier) {
        Row(
            Modifier
                .clip(pillShape)
                .background(bgColor)
                .border(1.dp, borderColor, pillShape)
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
                }
                .padding(
                    horizontal = if (compact) 14.dp else 10.dp,
                    vertical = if (compact) 12.dp else 6.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                current.menuIcon(),
                contentDescription = "切换房间卡片（左键切换，右键菜单）",
                tint = iconTint,
                modifier = Modifier.size(if (compact) 18.dp else 14.dp),
            )
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = if (expanded) AppColors.accent else AppColors.textFaint,
                modifier = Modifier.size(if (compact) 16.dp else 14.dp),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            offset = DpOffset(0.dp, 6.dp),
            shape = RoundedCornerShape(16.dp),
            containerColor = AppColors.surface,
            tonalElevation = 0.dp,
            shadowElevation = 12.dp,
            border = BorderStroke(1.dp, if (AppColors.isLight) AppColors.panelBorder else AppColors.border),
            modifier = Modifier.width(184.dp),
        ) {
            Column(
                Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    "切换视图",
                    color = AppColors.textFaint,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
                options.forEach { option ->
                    val selected = option.card == current
                    val itemInteraction = remember { MutableInteractionSource() }
                    val itemHovered by itemInteraction.collectIsHoveredAsState()
                    val rowBg = when {
                        selected -> AppColors.accent.copy(alpha = if (AppColors.isLight) 0.11f else 0.17f)
                        itemHovered -> AppColors.hover
                        else -> Color.Transparent
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(rowBg)
                            .hoverable(itemInteraction)
                            .clickable {
                                expanded = false
                                onSelect(option.card)
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            option.card.menuIcon(),
                            contentDescription = null,
                            tint = if (selected) AppColors.accent else AppColors.textDim,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(9.dp))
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

/** 房间卡片头部的紧凑小胶囊按钮（与 RoomCardSwitcher 高度与圆角统一，不显笨重）。 */
@Composable
fun RoomHeaderActionPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(999.dp)
    val bg by animateColorAsState(
        targetValue = when {
            hovered -> if (AppColors.isLight) AppColors.surface else AppColors.surfaceHigh
            else -> if (AppColors.isLight) AppColors.surface.copy(alpha = 0.78f) else AppColors.hover
        },
        animationSpec = tween(150),
        label = "headerActionBg",
    )
    val border by animateColorAsState(
        targetValue = if (hovered) {
            AppColors.accent.copy(alpha = 0.28f)
        } else {
            if (AppColors.isLight) AppColors.panelBorder else AppColors.borderSoft
        },
        animationSpec = tween(150),
        label = "headerActionBorder",
    )
    Box(
        modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .hoverable(interaction)
            .clickable(onClick = onClick)
            .padding(
                horizontal = if (compact) 14.dp else 11.dp,
                vertical = if (compact) 12.dp else 5.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (hovered) AppColors.text else AppColors.textDim,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun RoomCard.menuIcon(): ImageVector = when (this) {
    RoomCard.QUEUE -> Icons.Rounded.QueueMusic
    RoomCard.CHAT -> Icons.Rounded.ChatBubbleOutline
}
