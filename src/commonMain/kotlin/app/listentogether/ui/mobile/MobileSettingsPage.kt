package app.listentogether.ui.mobile

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.BuildInfo
import app.listentogether.core.ToastKind
import app.listentogether.ui.LocalApp
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.components.GlassSurface
import app.listentogether.ui.components.SectionTitle
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme

/**
 * 移动端设置页：
 * - 完整对齐 PC 非插件、非桌面专属的全部设置项；
 * - 多选项胶囊统一改为标题下方 FlowRow 换行，绝不挤压左侧说明文字。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MobileSettingsPage() {
    val app = LocalApp.current
    val bridge = LocalMobileBridge.current
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()

    val sections = listOf("账号", "播放", "外观", "一起听", "关于")
    var section by remember { mutableIntStateOf(app.config.settingsSection.coerceIn(0, sections.lastIndex)) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .padding(top = 18.dp),
    ) {
        Text("设置", style = MaterialTheme.typography.headlineLarge, color = AppColors.text)
        Spacer(Modifier.height(4.dp))
        Text("按你的习惯调好，改完立刻生效", color = AppColors.textDim, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))

        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sections.forEachIndexed { index, title ->
                val selected = index == section
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (selected) AppColors.accent.copy(alpha = if (AppColors.isLight) 0.14f else 0.22f)
                            else Color.Transparent,
                        )
                        .border(
                            1.dp,
                            if (selected) AppColors.accent.copy(alpha = 0.55f) else AppColors.border,
                            RoundedCornerShape(50),
                        )
                        .clickable {
                            section = index
                            app.setSettingsSection(index)
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        title,
                        color = if (selected) AppColors.accent else AppColors.textDim,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        Column(
            Modifier.weight(1f).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (section) {
                0 -> {
                    MobileSettingsCard("账号") {
                        MobileAccountRow(
                            title = "网易云音乐",
                            subtitle = if (app.neteaseLoggedIn) {
                                app.config.neteaseNickname.ifBlank { "已登录" }
                            } else {
                                "未登录 · 一键拉起或网页登录"
                            },
                            avatar = app.config.neteaseAvatar,
                            loggedIn = app.neteaseLoggedIn,
                            actionText = if (app.neteaseLoggedIn) "退出" else "去登录",
                            action = {
                                if (app.neteaseLoggedIn) app.logoutNetease() else app.openLogin(0)
                            },
                        )
                        Spacer(Modifier.height(10.dp))
                        MobileAccountRow(
                            title = "QQ 音乐",
                            subtitle = if (app.qqLoggedIn) {
                                app.config.qqNickname.ifBlank { "已登录" }
                            } else {
                                "未登录 · 一键拉起授权"
                            },
                            avatar = app.config.qqAvatar,
                            loggedIn = app.qqLoggedIn,
                            actionText = if (app.qqLoggedIn) "退出" else "去登录",
                            action = {
                                if (app.qqLoggedIn) app.logoutQq() else app.openLogin(1)
                            },
                        )
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.borderSoft))
                        Spacer(Modifier.height(12.dp))
                        val useQqAvatar = app.config.avatarSource.equals("QQ", ignoreCase = true)
                        Text("用户头像来源", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Text("选择房间胶囊等处显示哪一平台的账号头像。", color = AppColors.textFaint, fontSize = 11.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val previewAvatar = app.currentAvatarUrl
                            if (previewAvatar.isNotBlank()) {
                                CoverArt(previewAvatar, Modifier.size(28.dp), corner = 14.dp, showIcon = false, thumbnail = true)
                            }
                            MobileChoicePill("网易云", !useQqAvatar) { app.setAvatarSource("NETEASE") }
                            MobileChoicePill("QQ 音乐", useQqAvatar) { app.setAvatarSource("QQ") }
                        }
                    }

                    MobileSettingsCard("搜索页歌单") {
                        MobileSwitchRow(
                            "在搜索页显示我的歌单",
                            "开启后在搜索页空态下方展示当前平台自建歌单；关闭时零请求。",
                            app.config.showSearchUserPlaylists,
                        ) { app.setShowSearchUserPlaylists(it) }
                        if (app.config.showSearchUserPlaylists) {
                            Spacer(Modifier.height(12.dp))
                            val bothLoggedIn = app.bothMusicAccountsLoggedIn
                            val sourceMode = app.config.searchPlaylistSource.uppercase()
                            Text("默认展示歌单平台", color = AppColors.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (bothLoggedIn) "双账号同时登录时，决定搜索页默认展示哪一平台的自建歌单。"
                                else "同时登录网易云与 QQ 音乐后可自定义。",
                                color = AppColors.textFaint,
                                fontSize = 11.sp,
                            )
                            Spacer(Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MobileChoicePill("首个登录", sourceMode != "NETEASE" && sourceMode != "QQ", enabled = bothLoggedIn) {
                                    app.setSearchPlaylistSource("AUTO")
                                }
                                MobileChoicePill("网易云", sourceMode == "NETEASE", enabled = bothLoggedIn) {
                                    app.setSearchPlaylistSource("NETEASE")
                                }
                                MobileChoicePill("QQ 音乐", sourceMode == "QQ", enabled = bothLoggedIn) {
                                    app.setSearchPlaylistSource("QQ")
                                }
                            }
                        }
                    }

                    MobileSettingsCard("多设备登录同步") {
                        Text(
                            "把电脑端「设置 → 账号」复制的登录状态粘贴到这里，即可秒登双平台，无需重复授权。",
                            color = AppColors.textDim,
                            fontSize = 12.sp,
                            lineHeight = 19.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            GhostPill("复制登录状态", {
                                clipboard.setText(AnnotatedString(app.exportAccountBundle()))
                                app.toast("登录状态已复制，请妥善保管", ToastKind.SUCCESS)
                            })
                            GhostPill("从剪贴板导入", {
                                val text = clipboard.getText()?.text.orEmpty()
                                if (text.isBlank()) {
                                    app.toast("剪贴板是空的", ToastKind.ERROR)
                                } else {
                                    app.importAccountBundle(text)
                                }
                            })
                        }
                    }
                }

                1 -> {
                    MobileSettingsCard("音质与缓存") {
                        Text("默认音质", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "优先请求所选音质，拿不到无损会自动依次降级。",
                            color = AppColors.textFaint,
                            fontSize = 11.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                "standard" to "标准",
                                "higher" to "较高",
                                "exhigh" to "极高",
                                "lossless" to "无损",
                            ).forEach { (key, label) ->
                                MobileChoicePill(label, app.config.quality == key) { app.setQuality(key) }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.borderSoft))
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("缓存占用", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "${(app.cacheBytes / 1048576.0 * 10).toInt() / 10.0} MB（含音频与封面）",
                                    color = AppColors.textFaint,
                                    fontSize = 11.sp,
                                )
                            }
                            GhostPill("清理缓存", { app.clearCache() }, icon = Icons.Rounded.DeleteOutline)
                        }
                    }
                }

                2 -> {
                    MobileSettingsCard("主题与动效") {
                        Text("主题", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppTheme.entries.forEach { theme ->
                                MobileChoicePill(theme.label, app.themeKey == theme.key) { app.setTheme(theme.key) }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("页面转场", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Text("一式为柔和淡入淡出；二式为歌单纵深缩放。", color = AppColors.textFaint, fontSize = 11.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MobileChoicePill("一式（默认）", app.config.pageTransition != "STYLE_2") {
                                app.setPageTransition("STYLE_1")
                            }
                            MobileChoicePill("二式（纵深）", app.config.pageTransition == "STYLE_2") {
                                app.setPageTransition("STYLE_2")
                            }
                        }
                    }

                    MobileSettingsCard("歌词") {
                        MobileSwitchRow(
                            "当前歌词常驻灰底方框",
                            "开启时，全屏歌词态当前播放行保留柔和圆角底框；关闭后仅靠字号与透明度高亮。",
                            app.config.highlightActiveLyricBox,
                        ) { app.setHighlightActiveLyricBox(it) }
                    }
                }

                3 -> {
                    MobileSettingsCard("房间服务器") {
                        var serverUrl by remember { mutableStateOf(app.config.serverUrl) }
                        var nickname by remember { mutableStateOf(app.config.nickname) }
                        Text(
                            "与电脑端填同一个房间服务器地址，手机和电脑就能进同一间房同步听到同一秒。",
                            color = AppColors.textDim,
                            fontSize = 12.sp,
                            lineHeight = 19.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        BasicTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it.trim().take(120) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.hover)
                                .border(1.dp, AppColors.borderSoft, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp),
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = AppColors.fontFamily, color = AppColors.text, fontSize = 13.sp),
                            cursorBrush = SolidColor(AppColors.accent),
                            decorationBox = { inner ->
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                    if (serverUrl.isEmpty()) {
                                        Text("ws://1.2.3.4:8848", color = AppColors.textFaint, fontSize = 12.sp)
                                    }
                                    inner()
                                }
                            },
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostPill("保存地址", { app.setServerUrl(serverUrl) })
                            GhostPill("测试连接", { app.testServerConnection(serverUrl) })
                        }

                        Spacer(Modifier.height(18.dp))
                        Text("默认房间昵称", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(8.dp))
                        BasicTextField(
                            value = nickname,
                            onValueChange = { nickname = it.take(20) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AppColors.hover)
                                .border(1.dp, AppColors.borderSoft, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp),
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = AppColors.fontFamily, color = AppColors.text, fontSize = 13.sp),
                            cursorBrush = SolidColor(AppColors.accent),
                            decorationBox = { inner ->
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                    if (nickname.isEmpty()) {
                                        Text("听友", color = AppColors.textFaint, fontSize = 12.sp)
                                    }
                                    inner()
                                }
                            },
                        )
                        Spacer(Modifier.height(10.dp))
                        GhostPill("保存昵称", {
                            app.setNickname(nickname)
                            app.toast("昵称已保存", ToastKind.SUCCESS)
                        })
                    }
                }

                4 -> {
                    MobileSettingsCard("关于") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Brush.linearGradient(listOf(AppColors.accent, AppColors.violet))),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.CheckCircle, null, tint = AppColors.onAccent, modifier = Modifier.size(24.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("同聆屿 · Resonant Fennec", color = AppColors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text("Android v${BuildInfo.VERSION} · Kotlin Multiplatform", color = AppColors.textFaint, fontSize = 11.sp)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "音乐数据来自网易云音乐与 QQ 音乐的非官方接口，仅供个人学习使用。歌曲版权归各平台与版权方所有。",
                            color = AppColors.textFaint,
                            fontSize = 11.sp,
                            lineHeight = 18.sp,
                        )
                        Spacer(Modifier.height(14.dp))
                        GhostPill(
                            "复制近期诊断日志",
                            icon = Icons.Rounded.ContentCopy,
                            onClick = {
                                val logs = bridge.readRecentLogs()
                                if (logs.isBlank()) {
                                    app.toast("暂无日志内容", ToastKind.INFO)
                                } else {
                                    clipboard.setText(AnnotatedString(logs))
                                    app.toast("诊断日志已复制到剪贴板", ToastKind.SUCCESS)
                                }
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(156.dp))
        }
    }
}

@Composable
private fun MobileSettingsCard(title: String, content: @Composable () -> Unit) {
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(18.dp)) {
            SectionTitle(title)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun MobileAccountRow(
    title: String,
    subtitle: String,
    avatar: String,
    loggedIn: Boolean,
    actionText: String,
    action: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (AppColors.isLight) AppColors.surface.copy(alpha = 0.72f) else AppColors.hover)
            .border(1.dp, if (AppColors.isLight) AppColors.panelBorder else AppColors.borderSoft, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loggedIn && avatar.isNotBlank()) {
            CoverArt(avatar, Modifier.size(40.dp), corner = 20.dp, showIcon = false, thumbnail = true)
        } else {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            if (loggedIn) listOf(AppColors.accent, AppColors.violet)
                            else listOf(AppColors.selected, AppColors.hover),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Person, null, tint = if (loggedIn) AppColors.onAccent else AppColors.textDim, modifier = Modifier.size(19.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = AppColors.textFaint, fontSize = 11.sp)
        }
        GhostPill(actionText, action, icon = if (loggedIn) Icons.Rounded.Logout else Icons.Rounded.Login)
    }
}

@Composable
private fun MobileChoicePill(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    !enabled && selected -> AppColors.hover
                    !enabled -> Color.Transparent
                    selected -> AppColors.accent.copy(alpha = if (AppColors.isLight) 0.14f else 0.22f)
                    else -> Color.Transparent
                },
            )
            .border(
                1.dp,
                when {
                    enabled && selected -> AppColors.accent.copy(alpha = 0.55f)
                    enabled -> AppColors.border
                    else -> AppColors.border.copy(alpha = AppColors.border.alpha * 0.6f)
                },
                RoundedCornerShape(50),
            )
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            color = when {
                !enabled -> AppColors.textFaint.copy(alpha = 0.6f)
                selected -> AppColors.accent
                else -> AppColors.textDim
            },
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun MobileSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val knob by animateDpAsState(
        targetValue = if (checked) 21.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 900f),
        label = "mSwitchKnob",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(3.dp))
            Text(subtitle, color = AppColors.textFaint, fontSize = 11.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .size(width = 42.dp, height = 24.dp)
                .clip(RoundedCornerShape(50))
                .background(if (checked) AppColors.accent else AppColors.hover)
                .border(1.dp, if (checked) Color.Transparent else AppColors.border, RoundedCornerShape(50)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .offset(x = knob)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(if (checked) Color.White else AppColors.textFaint),
            )
        }
    }
}
