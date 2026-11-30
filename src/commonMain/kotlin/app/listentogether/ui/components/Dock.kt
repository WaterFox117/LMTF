package app.listentogether.ui.components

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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.listentogether.core.Page
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors

/**
 * 左侧悬浮坞：只有图标，不占列表空间，滚动内容从它身后经过。
 * 这是整个布局里唯一常驻的导航，其余入口都收在坞里。
 */
@Composable
fun Dock(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val party by app.party.state.collectAsState()
    val page = app.page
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
        DockButton(Icons.Rounded.GraphicEq, "舞台", page is Page.Stage) { app.page = Page.Stage }
        DockButton(Icons.Rounded.LibraryMusic, "曲库", page is Page.Home) { app.page = Page.Home }
        DockButton(Icons.Rounded.Search, "搜索", page is Page.Search) { app.page = Page.Search }
        DockButton(
            Icons.Rounded.Group,
            "一起听",
            page is Page.Party,
            badge = if (party.inRoom) party.members.size.toString() else null,
        ) { app.page = Page.Party }
        DockButton(Icons.Rounded.QueueMusic, "队列", app.queueOpen) { app.queueOpen = !app.queueOpen }
        Spacer(Modifier.height(2.dp))
        Box(Modifier.width(22.dp).height(1.dp).background(AppColors.borderSoft))
        Spacer(Modifier.height(2.dp))
        DockButton(Icons.Rounded.Settings, "设置", page is Page.Settings) { app.page = Page.Settings }
    }
}

@Composable
private fun DockButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    badge: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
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
    }
}
