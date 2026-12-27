package app.listentogether.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import app.listentogether.core.Page
import app.listentogether.core.plugin.DockTooltipPlugin
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors
import kotlinx.coroutines.delay

/**
 * 左侧悬浮坞：只有图标，不占列表空间，滚动内容从它身后经过。
 * 这是整个布局里唯一常驻的导航，其余入口都收在坞里。
 *
 * 安装可选插件 `dock-tooltip-plugin` 并在「设置 → 外观」开启后，
 * 鼠标悬停图标时会在右侧轻巧浮现名称胶囊。
 */
@Composable
fun Dock(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val party by app.party.state.collectAsState()
    val page = app.page
    val tooltipPlugin = app.plugins.dockTooltip
    val tooltipEnabled = tooltipPlugin != null && app.config.dockTooltipEnabled
    val tooltipDelayMs = app.config.dockTooltipDelayMs.coerceIn(0, 1000)

    Column(
        modifier = modifier
            .width(60.dp)
            .shadow(18.dp, RoundedCornerShape(30.dp), clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(RoundedCornerShape(30.dp))
            .background(AppColors.panelFill)
            .border(1.dp, AppColors.panelBorder, RoundedCornerShape(30.dp))
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DockButton("stage", Icons.Rounded.GraphicEq, "舞台", page is Page.Stage, tooltipPlugin, tooltipEnabled, tooltipDelayMs) {
            app.page = Page.Stage
        }
        DockButton("home", Icons.Rounded.LibraryMusic, "曲库", page is Page.Home, tooltipPlugin, tooltipEnabled, tooltipDelayMs) {
            app.page = Page.Home
        }
        DockButton("search", Icons.Rounded.Search, "搜索", page is Page.Search, tooltipPlugin, tooltipEnabled, tooltipDelayMs) {
            app.page = Page.Search
        }
        DockButton(
            "party",
            Icons.Rounded.Group,
            "一起听",
            page is Page.Party,
            tooltipPlugin,
            tooltipEnabled,
            tooltipDelayMs,
            badge = if (party.inRoom) party.members.size.toString() else null,
        ) { app.page = Page.Party }
        DockButton("queue", Icons.Rounded.QueueMusic, "队列", app.queueOpen, tooltipPlugin, tooltipEnabled, tooltipDelayMs) {
            app.queueOpen = !app.queueOpen
        }
        Spacer(Modifier.height(2.dp))
        Box(Modifier.width(22.dp).height(1.dp).background(AppColors.borderSoft))
        Spacer(Modifier.height(2.dp))
        DockButton("settings", Icons.Rounded.Settings, "设置", page is Page.Settings, tooltipPlugin, tooltipEnabled, tooltipDelayMs) {
            app.page = Page.Settings
        }
    }
}

@Composable
private fun DockButton(
    itemKey: String,
    icon: ImageVector,
    label: String,
    active: Boolean,
    tooltipPlugin: DockTooltipPlugin?,
    tooltipEnabled: Boolean,
    tooltipDelayMs: Int,
    badge: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var showTooltip by remember { mutableStateOf(false) }

    val tooltipText = remember(tooltipPlugin, itemKey, label) {
        tooltipPlugin?.let { plugin ->
            runCatching { plugin.labelFor(itemKey, label) }.getOrDefault(label)
        }?.takeIf { it.isNotBlank() }
    }

    LaunchedEffect(hovered, tooltipEnabled, tooltipDelayMs, tooltipText) {
        if (!hovered || !tooltipEnabled || tooltipText == null) {
            showTooltip = false
            return@LaunchedEffect
        }
        if (tooltipDelayMs > 0) delay(tooltipDelayMs.toLong())
        showTooltip = true
    }

    val offsetXPx = with(LocalDensity.current) { 58.dp.roundToPx() }

    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                when {
                    active -> AppColors.accent.copy(alpha = if (AppColors.isLight) 0.14f else 0.18f)
                    hovered -> AppColors.hover
                    else -> Color.Transparent
                },
            )
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (active) AppColors.accent else AppColors.textDim,
            modifier = Modifier.size(19.dp),
        )
        if (badge != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 6.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(AppColors.success),
            )
        }

        if (tooltipEnabled && tooltipText != null) {
            Popup(
                alignment = Alignment.CenterStart,
                offset = IntOffset(offsetXPx, 0),
                properties = PopupProperties(focusable = false),
            ) {
                AnimatedVisibility(
                    visible = showTooltip,
                    enter = fadeIn(tween(150)) + slideInHorizontally(tween(170)) { -it / 4 },
                    exit = fadeOut(tween(120)) + slideOutHorizontally(tween(120)) { -it / 5 },
                ) {
                    val shape = RoundedCornerShape(999.dp)
                    Box(
                        Modifier
                            .shadow(10.dp, shape, clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
                            .clip(shape)
                            .background(AppColors.surface.copy(alpha = 0.96f))
                            .border(1.dp, if (AppColors.isLight) AppColors.panelBorder else AppColors.border, shape)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = tooltipText,
                            color = AppColors.text,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
