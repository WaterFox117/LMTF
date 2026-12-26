package app.listentogether.ui.mobile

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.AppState
import app.listentogether.core.Page
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.components.Backdrop
import app.listentogether.ui.components.ChatDrawer
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.LoginOverlay
import app.listentogether.ui.components.QueueDrawer
import app.listentogether.ui.components.ToastHost
import app.listentogether.ui.pages.HomePage
import app.listentogether.ui.pages.PartyPage
import app.listentogether.ui.pages.PlaylistPage
import app.listentogether.ui.pages.SearchPage
import app.listentogether.ui.pages.SettingsPage
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.ListenTheme

/**
 * Android / 手机竖屏的应用外壳。
 *
 * 和桌面共用全部页面，只换「导航 + 正在播放」这两层：
 * - 左侧竖坞 → 底部悬浮坞（拇指可达，四个主入口）；
 * - 底部播放胶囊 → 迷你播放器（点开进入全屏舞台）；
 * - 舞台页 → MobileStagePage（封面在上、歌词在下，控制条居中）。
 *
 * 玻璃只给这两层功能层用，页面内容仍是实底；强调色只有粉色。
 */
@Composable
fun MobileApp(app: AppState) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalApp provides app,
        LocalImageLoader provides app.images,
        LocalIsCompact provides true,
    ) {
        ListenTheme {
            val player by app.player.state.collectAsState()
            val cover = player.current?.coverUrl.orEmpty()
            val onStage = app.page is Page.Stage

            Box(Modifier.fillMaxSize().background(AppColors.bg)) {
                Backdrop(cover, transparent = false, acrylic = false)

                if (onStage) {
                    MobileStagePage(onClose = { app.backFromStage() })
                } else {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)),
                    ) {
                        Box(Modifier.weight(1f)) {
                            Crossfade(app.page, label = "mobile-page") { page ->
                                when (page) {
                                    is Page.Stage -> MobileStagePage(onClose = { app.backFromStage() })
                                    is Page.Home -> HomePage()
                                    is Page.Search -> SearchPage()
                                    is Page.Party -> PartyPage()
                                    is Page.Settings -> SettingsPage()
                                    is Page.PlaylistDetail -> PlaylistPage(page.playlist)
                                }
                            }
                        }
                        MobileBottomChrome(app)
                    }
                }

                QueueDrawer(width = 330.dp)
                ChatDrawer()
                if (app.loginOpen) LoginOverlay()
                ToastHost(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 150.dp),
                )
            }
        }
    }
}

@Composable
private fun MobileBottomChrome(app: AppState) {
    val player by app.player.state.collectAsState()
    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (player.current != null) {
            MiniPlayer(app) { app.page = Page.Stage }
        }
        MobileDock(app)
    }
}

/** 迷你播放器：封面 + 歌名 + 播放/下一首；整块可点，进全屏舞台。 */
@Composable
private fun MiniPlayer(app: AppState, onOpen: () -> Unit) {
    val state by app.player.state.collectAsState()
    val track = state.current ?: return
    val duration = if (state.durationMs > 0) state.durationMs else track.durationMs
    val progress = if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f

    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .shadow(16.dp, RoundedCornerShape(20.dp), clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(RoundedCornerShape(20.dp))
            .background(AppColors.panelFill)
            .border(1.dp, AppColors.panelBorder, RoundedCornerShape(20.dp))
            .clickable(onClick = onOpen)
            .padding(horizontal = 9.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(track.coverUrl, Modifier.size(46.dp), corner = 13.dp, thumbnail = true)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.name,
                color = AppColors.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (state.buffering) "缓冲中…" else track.artists,
                color = AppColors.textDim,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(5.dp))
            // 一条 2dp 的进度线：不再挤占文字，又把“播到哪了”留在眼前。
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(AppColors.text.copy(alpha = 0.12f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(AppColors.accent),
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        MiniAction(
            icon = if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            description = if (state.playing) "暂停" else "播放",
            filled = true,
        ) { app.player.toggle() }
        MiniAction(Icons.Rounded.SkipNext, "下一首") { app.player.next() }
    }
}

@Composable
private fun MiniAction(
    icon: ImageVector,
    description: String,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(if (filled) AppColors.accent else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (filled) Color(0xFF1A0710) else AppColors.textDim,
            modifier = Modifier.size(if (filled) 22.dp else 20.dp),
        )
    }
}

@Composable
private fun MobileDock(app: AppState) {
    val party by app.party.state.collectAsState()
    val tabs = listOf(
        Triple(Page.Home, Icons.Rounded.LibraryMusic, "曲库"),
        Triple(Page.Search, Icons.Rounded.Search, "搜索"),
        Triple(Page.Party, Icons.Rounded.Group, "一起听"),
        Triple(Page.Settings, Icons.Rounded.Settings, "设置"),
    )
    Row(
        Modifier
            .fillMaxWidth()
            .height(62.dp)
            .shadow(18.dp, RoundedCornerShape(24.dp), clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(RoundedCornerShape(24.dp))
            .background(AppColors.panelFill)
            .border(1.dp, AppColors.panelBorder, RoundedCornerShape(24.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { (page, icon, label) ->
            val active = app.page::class == page::class
            Box(
                Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(if (active) AppColors.accent.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable { app.page = page },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box {
                        Icon(
                            icon,
                            contentDescription = label,
                            tint = if (active) AppColors.accent else AppColors.textDim,
                            modifier = Modifier.size(21.dp),
                        )
                        if (page is Page.Party && party.inRoom) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.success),
                            )
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        label,
                        color = if (active) AppColors.accent else AppColors.textFaint,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
