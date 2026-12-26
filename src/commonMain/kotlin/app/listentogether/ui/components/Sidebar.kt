package app.listentogether.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.MusicSource
import app.listentogether.core.Page
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors

@Composable
fun Sidebar(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val party by app.party.state.collectAsState()
    val page = app.page
    Column(
        modifier
            .fillMaxHeight()
            .shadow(16.dp, RoundedCornerShape(26.dp), clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(RoundedCornerShape(26.dp))
            .background(AppColors.panelFill)
            .border(1.dp, AppColors.panelBorder, RoundedCornerShape(26.dp))
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        NavItem(Icons.Rounded.Home, "发现音乐", page is Page.Home) { app.page = Page.Home }
        Spacer(Modifier.height(4.dp))
        NavItem(Icons.Rounded.Search, "搜索", page is Page.Search) { app.page = Page.Search }
        Spacer(Modifier.height(4.dp))
        NavItem(
            Icons.Rounded.Group,
            "一起听",
            page is Page.Party,
            badge = if (party.inRoom) "${party.members.size} 人" else null,
        ) { app.page = Page.Party }
        Spacer(Modifier.height(4.dp))
        NavItem(Icons.Rounded.Settings, "设置", page is Page.Settings) { app.page = Page.Settings }

        Spacer(Modifier.height(26.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "我的歌单",
                color = AppColors.textFaint,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                modifier = Modifier.weight(1f),
            )
            if (app.userPlaylists.isNotEmpty()) {
                Text("${app.userPlaylists.size}", color = AppColors.textFaint, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (!app.neteaseLoggedIn) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text("登录网易云后显示", color = AppColors.textFaint, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Text("你的歌单会出现在这里", color = AppColors.textFaint.copy(alpha = 0.7f), fontSize = 11.sp)
            }
            Spacer(Modifier.weight(1f))
        } else if (app.userPlaylists.isEmpty()) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text("暂无歌单", color = AppColors.textFaint, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(app.userPlaylists, key = { "${it.source}-${it.id}" }) { playlist ->
                    PlaylistMini(playlist.name, playlist.coverUrl, playlist.trackCount) {
                        app.openPlaylist(playlist)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        AccountCard()
    }
}

@Composable
private fun NavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    badge: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(
                when {
                    selected -> Brush.horizontalGradient(
                        listOf(AppColors.accent.copy(alpha = 0.18f), AppColors.violet.copy(alpha = 0.06f)),
                    )
                    hovered -> Brush.horizontalGradient(listOf(AppColors.hover, Color.Transparent))
                    else -> Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                },
            )
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected) AppColors.accent else AppColors.textDim,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            color = if (selected) AppColors.text else AppColors.textDim,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        if (badge != null) {
            Text(
                badge,
                color = AppColors.accentSoft,
                fontSize = 10.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.accent.copy(alpha = 0.15f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun PlaylistMini(name: String, coverUrl: String, count: Int, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (hovered) Color.White.copy(alpha = 0.055f) else Color.Transparent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(coverUrl, Modifier.size(32.dp), corner = 8.dp, showIcon = false, thumbnail = true)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = AppColors.textDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count > 0) {
                Text("$count 首", color = AppColors.textFaint, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun AccountCard() {
    val app = LocalApp.current
    val loggedIn = app.neteaseLoggedIn
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.045f))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loggedIn && app.config.neteaseAvatar.isNotBlank()) {
            CoverArt(app.config.neteaseAvatar, Modifier.size(36.dp), corner = 18.dp, showIcon = false, thumbnail = true)
        } else {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(AppColors.accent, AppColors.violet))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MusicNote, null, tint = Color(0xFF1A0710), modifier = Modifier.size(18.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (loggedIn) app.config.neteaseNickname.ifBlank { "网易云用户" } else "未登录",
                color = AppColors.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (loggedIn) "网易云音乐 · 已连接" else "登录后解锁播放",
                color = AppColors.textFaint,
                fontSize = 10.sp,
            )
        }
        if (!loggedIn) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(AppColors.accent.copy(alpha = 0.16f))
                    .clickable { app.openLogin(0) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Login, "登录", tint = AppColors.accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}
