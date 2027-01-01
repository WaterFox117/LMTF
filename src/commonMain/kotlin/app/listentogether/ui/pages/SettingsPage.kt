package app.listentogether.ui.pages

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.BuildInfo
import app.listentogether.core.ToastKind
import app.listentogether.core.platform.Platform
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.components.GlassSurface
import app.listentogether.ui.components.SectionTitle
import app.listentogether.ui.components.SeekBar
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme
import kotlin.math.roundToInt

@Composable
fun SettingsPage() {
    val app = LocalApp.current
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()

    val sections = listOf("账号", "播放", "外观", "一起听", "关于")
    var section by remember { mutableStateOf(app.config.settingsSection.coerceIn(0, sections.lastIndex)) }
    val compact = LocalIsCompact.current

    Column(
        Modifier.fillMaxSize().padding(
            start = if (compact) 20.dp else 30.dp,
            end = if (compact) 20.dp else 30.dp,
            top = 24.dp,
            bottom = if (compact) 24.dp else 0.dp,
        ),
    ) {
        Text("设置", style = MaterialTheme.typography.headlineLarge, color = AppColors.text)
        Text("按你的习惯调好，改完立刻生效", color = AppColors.textDim, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        // 分组导航：一页里塞太多卡片很难找，按用途分四类
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sections.forEachIndexed { index, title ->
                SettingsTab(
                    title = title,
                    selected = index == section,
                    onClick = { section = index; app.setSettingsSection(index) },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Column(
            Modifier.weight(1f).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (section == 0) {

        SettingsCard("账号") {
            AccountRow(
                title = "网易云音乐",
                subtitle = if (app.neteaseLoggedIn) {
                    app.config.neteaseNickname.ifBlank { "已登录" }
                } else {
                    "未登录 · 播放需要扫码登录"
                },
                avatar = app.config.neteaseAvatar,
                loggedIn = app.neteaseLoggedIn,
                actionText = if (app.neteaseLoggedIn) "退出" else "扫码登录",
                action = {
                    if (app.neteaseLoggedIn) app.logoutNetease() else app.openLogin(0)
                },
            )
            Spacer(Modifier.height(10.dp))
            AccountRow(
                title = "QQ 音乐",
                subtitle = if (app.qqLoggedIn) {
                    app.config.qqNickname.ifBlank { "已登录" }
                } else {
                    "未登录 · 扫码登录"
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
            Spacer(Modifier.height(8.dp))
            val useQqAvatar = app.config.avatarSource.equals("QQ", ignoreCase = true)
            val previewAvatar = app.currentAvatarUrl
            SettingLine(
                "用户头像来源",
                if (previewAvatar.isNotBlank()) {
                    "选择房间胶囊等处显示哪一平台的账号头像。"
                } else {
                    "当前所选平台尚未获取到头像，登录该平台后会自动显示。"
                },
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (previewAvatar.isNotBlank()) {
                            CoverArt(previewAvatar, Modifier.size(28.dp), corner = 14.dp, showIcon = false, thumbnail = true)
                        } else {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.hover),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Person, null, tint = AppColors.textFaint, modifier = Modifier.size(15.dp))
                            }
                        }
                        ChoicePill("网易云", !useQqAvatar) { app.setAvatarSource("NETEASE") }
                        ChoicePill("QQ 音乐", useQqAvatar) { app.setAvatarSource("QQ") }
                    }
                },
            )
        }

        SettingsCard("搜索页歌单") {
            SettingLine(
                "在搜索页显示我的歌单",
                "开启后在搜索页右侧展示当前搜索平台下你自己创建的歌单；关闭时不请求歌单接口也不加载封面，绝不浪费额外资源。",
                trailing = { IslandSwitch(app.config.showSearchUserPlaylists) { app.setShowSearchUserPlaylists(it) } },
            )
            if (app.config.showSearchUserPlaylists) {
                val bothLoggedIn = app.bothMusicAccountsLoggedIn
                val sourceMode = app.config.searchPlaylistSource.uppercase()
                val defaultSource = app.defaultSearchPlaylistSource
                val sourceDesc = if (!bothLoggedIn) {
                    if (defaultSource != null) {
                        "仅在同时登录网易云和 QQ 音乐时可设置；当前仅登录${defaultSource.label}，自动默认展示该平台的自建歌单。"
                    } else {
                        "仅在同时登录网易云和 QQ 音乐时可设置；双账号登录后可指定默认展示哪一平台的自建歌单。"
                    }
                } else {
                    when (sourceMode) {
                        "NETEASE" -> "默认展示网易云音乐自建歌单；在搜索页切换音源时，下方歌单也会同步切换。"
                        "QQ" -> "默认展示 QQ 音乐自建歌单；在搜索页切换音源时，下方歌单也会同步切换。"
                        else -> "默认展示首个登录平台的自建歌单（当前默认：${defaultSource?.label ?: "网易云"}）；在搜索页切换音源时，下方歌单也会同步切换。"
                    }
                }
                SettingLine(
                    "默认展示歌单平台",
                    sourceDesc,
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ChoicePill("默认（首个登录）", sourceMode != "NETEASE" && sourceMode != "QQ", enabled = bothLoggedIn) {
                                app.setSearchPlaylistSource("AUTO")
                            }
                            ChoicePill("网易云", sourceMode == "NETEASE", enabled = bothLoggedIn) {
                                app.setSearchPlaylistSource("NETEASE")
                            }
                            ChoicePill("QQ 音乐", sourceMode == "QQ", enabled = bothLoggedIn) {
                                app.setSearchPlaylistSource("QQ")
                            }
                        }
                    },
                )
            }
        }

        SettingsCard("多设备登录") {
            Text(
                "同一个网易云 / QQ 账号可以在多台设备同时登录。把这里的登录状态复制到另一台电脑，就不用重复扫码；两台设备再加入同一个一起听房间，就能同步播放进度。",
                color = AppColors.textDim,
                fontSize = 12.sp,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
            Spacer(Modifier.height(8.dp))
            Text(
                "注意：这段文本包含登录 Cookie，等同账号凭据，不要发给不可信的人。",
                color = AppColors.warning,
                fontSize = 10.sp,
            )
        }

            }
            if (section == 1) {
        SettingsCard("播放") {
            SettingLine(
                "音质",
                "MP3 显示码率（320k），FLAC 显示采样率（44.1kHz / 48kHz / 96kHz）；拿不到无损会依次降级。",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "standard" to "标准",
                            "higher" to "较高",
                            "exhigh" to "极高",
                            "lossless" to "无损",
                        ).forEach { (key, label) ->
                            val selected = app.config.quality == key
                            ChoicePill(label, selected) { app.setQuality(key) }
                        }
                    }
                },
            )
            SettingLine(
                "取流策略",
                "按所选音质请求 eapi，拿不到再依次降级；只有试听片段时会提示。",
            )
            SettingLine(
                "缓存占用",
                "${(app.cacheBytes / 1048576.0 * 10).toInt() / 10.0} MB",
                trailing = {
                    GhostPill("清理缓存", { app.clearCache() }, icon = Icons.Rounded.DeleteOutline)
                },
            )
            val cacheDirTrigger = app.config.cacheDir
            val currentCacheDir = remember(cacheDirTrigger) { app.storage.cacheDir() }
            val isDefaultCache = remember(cacheDirTrigger) { app.storage.isDefaultCacheDir() }
            SettingLine(
                "缓存目录",
                currentCacheDir,
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GhostPill("更改目录", { app.pickCacheDir() })
                        if (!isDefaultCache) {
                            GhostPill("恢复默认", { app.setCacheDir("") })
                        }
                        GhostPill("打开", { app.openUrl("file:///" + currentCacheDir.replace("\\", "/")) }, icon = Icons.Rounded.OpenInNew)
                    }
                },
            )
            SettingLine(
                "数据目录",
                app.storage.appDir(),
                trailing = {
                    GhostPill("打开", { app.openUrl("file:///" + app.storage.appDir().replace("\\", "/")) }, icon = Icons.Rounded.OpenInNew)
                },
            )
        }

        SettingsCard("音频输出") {
            var devices by remember { mutableStateOf(app.audio.outputDevices()) }
            var selected by remember { mutableStateOf(app.config.audioDevice) }
            val exclusive = app.config.audioExclusive
            val shownDevices = devices.filter { if (exclusive) it.id.startsWith("asio:") else !it.id.startsWith("asio:") }
            Text(
                "默认跟随 Windows 当前默认输出设备。如果切歌后没有声音，或声音进了虚拟声卡 / 串流设备，可以在这里指定物理声卡；切换后当前歌曲会从当前位置重新打开输出。",
                color = AppColors.textDim,
                fontSize = 12.sp,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(10.dp))
            SettingLine(
                "蓝牙耳机静音唤醒",
                "按下播放或暂停恢复前先送出约 0.3 秒极短静音流激活休眠中的蓝牙耳机，避免开头前奏被吞。",
                trailing = { IslandSwitch(app.config.bluetoothWakeupEnabled) { app.setBluetoothWakeupEnabled(it) } },
            )
            Spacer(Modifier.height(8.dp))
            if (app.audio.supportsExclusive) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("独占模式（ASIO）", color = AppColors.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (exclusive) "只列出系统里安装的 ASIO 驱动；ASIO 会独占声卡，能绕过系统混音。"
                            else "关闭时使用普通 Java Sound 输出；开启后列出 ASIO 驱动（如 Topping / ASIO4ALL）。",
                            color = AppColors.textFaint,
                            fontSize = 11.sp,
                            lineHeight = 17.sp,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    IslandSwitch(exclusive) { on ->
                        app.setAudioExclusive(on)
                        selected = app.config.audioDevice
                        devices = app.audio.outputDevices()
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (shownDevices.isEmpty()) {
                Text(
                    if (exclusive) "没有找到 ASIO 驱动。请先安装声卡厂商的 ASIO 驱动或 ASIO4ALL，再点下面刷新设备。"
                    else "没有找到可用输出设备。",
                    color = AppColors.textFaint,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(4.dp))
            }
            shownDevices.forEach { device ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected == device.id) AppColors.accent.copy(alpha = 0.1f)
                            else Color.White.copy(alpha = 0.025f),
                        )
                        .clickable {
                            selected = device.id
                            app.setAudioDevice(device.id)
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected == device.id) AppColors.accent else Color.Transparent,
                            )
                            .border(1.dp, AppColors.textFaint, CircleShape),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            device.name,
                            color = if (selected == device.id) AppColors.text else AppColors.textDim,
                            fontSize = 12.sp,
                        )
                        if (device.isDefault) {
                            Text("系统默认", color = AppColors.textFaint, fontSize = 10.sp)
                        }
                    }
                    if (selected == device.id) {
                        Text("使用中", color = AppColors.accentSoft, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(8.dp))
            GhostPill("刷新设备", { devices = app.audio.outputDevices() })
        }

        SettingsCard("播放页") {
            SettingLine(
                "没有播放时隐藏返回按钮",
                "舞台页还没有播放歌曲时隐藏右上角返回按钮；有歌曲播放时仍显示。",
                trailing = { IslandSwitch(app.config.hideStageBackWhenEmpty) { app.setHideStageBackWhenEmpty(it) } },
            )
        }

            }
            if (section == 3) {
        SettingsCard("房间服务器") {
            var serverUrl by remember { mutableStateOf(app.config.serverUrl) }
            var nickname by remember { mutableStateOf(app.config.nickname) }
            Text(
                "所有平台默认连同一台服务器：把服务端跑在任意一台常开的电脑 / 云主机上，大家填同一个地址就能听同一秒。不知道填什么就用默认值，那是打包时写进客户端的共用地址。",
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
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.hover)
                    .border(1.dp, AppColors.hover, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp),
                singleLine = true,
                textStyle = TextStyle(fontFamily = AppColors.fontFamily, color = AppColors.text, fontSize = 12.sp),
                cursorBrush = SolidColor(AppColors.accent),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        if (serverUrl.isEmpty()) {
                            Text("ws://1.2.3.4:8848", color = AppColors.textFaint, fontSize = 11.sp)
                        }
                        inner()
                    }
                },
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                GhostPill("保存地址", { app.setServerUrl(serverUrl) })
                GhostPill("测试连接", { app.testServerConnection(serverUrl) })
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "启动服务端：在仓库根目录运行 gradlew :server:run（默认监听 0.0.0.0:8848，可用 RF_PORT / LMTF_PORT 改端口）。",
                color = AppColors.textFaint,
                fontSize = 11.sp,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(16.dp))
            SettingLine("房间昵称", "成员在房间里看到的名字")
            BasicTextField(
                value = nickname,
                onValueChange = { nickname = it.take(20) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.hover)
                    .border(1.dp, AppColors.hover, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp),
                singleLine = true,
                textStyle = TextStyle(fontFamily = AppColors.fontFamily, color = AppColors.text, fontSize = 12.sp),
                cursorBrush = SolidColor(AppColors.accent),
            )
            Spacer(Modifier.height(10.dp))
            GhostPill("保存昵称", { app.setNickname(nickname) })
        }

            }
            if (section == 2) {
        SettingsCard("外观") {
            Text("主题", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTheme.entries.forEach { theme ->
                    val selected = app.themeKey == theme.key
                    ChoicePill(theme.label, selected) { app.setTheme(theme.key) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "液态玻璃会跟随当前封面做模糊背景，界面面板半透明；浅色适合明亮环境。切换立即生效并记住。",
                color = AppColors.textFaint,
                fontSize = 11.sp,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(16.dp))
            SettingLine(
                "页面转场",
                "一式为原版柔和淡入淡出（默认）；二式区分平级轻滑与歌单 / 舞台纵深缩放。",
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChoicePill("一式（旧版）", app.config.pageTransition != "STYLE_2") {
                            app.setPageTransition("STYLE_1")
                        }
                        ChoicePill("二式（新版）", app.config.pageTransition == "STYLE_2") {
                            app.setPageTransition("STYLE_2")
                        }
                    }
                },
            )
        }

        val seasonPlugin = app.plugins.seasonTheme
        if (seasonPlugin != null) {
            val seasonTitle = remember(seasonPlugin) { runCatching { seasonPlugin.title }.getOrDefault("冬日落雪 · 季节主题") }
            val seasonDesc = remember(seasonPlugin) {
                runCatching { seasonPlugin.description }.getOrDefault("在底部播放胶囊上方飘落细雪并覆上一层起伏积雪，营造冬日氛围。")
            }
            SettingsCard(seasonTitle) {
                SettingLine(
                    "启用胶囊落雪装扮",
                    seasonDesc,
                    trailing = { IslandSwitch(app.config.seasonThemeEnabled) { app.setSeasonThemeEnabled(it) } },
                )
                if (app.config.seasonThemeEnabled) {
                    SettingLine(
                        "雪花密度",
                        "调节底部播放胶囊上方飘雪的稀疏程度，立即生效。",
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(0.65f to "轻雪", 1.0f to "适中", 1.45f to "大雪").forEach { (value, label) ->
                                    ChoicePill(label, kotlin.math.abs(app.config.seasonSnowDensity - value) < 0.08f) {
                                        app.setSeasonSnowDensity(value)
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }

        val moodPlugin = app.plugins.backdropMood
        if (moodPlugin != null) {
            val moodTitle = remember(moodPlugin) { runCatching { moodPlugin.title }.getOrDefault("音乐情绪沉浸") }
            val moodDesc = remember(moodPlugin) {
                runCatching { moodPlugin.description }.getOrDefault("在正在播放页渲染整屏专辑氛围；切到其他页面时只影响底部播放胶囊内部，不打扰主页面配色。")
            }
            SettingsCard(moodTitle) {
                SettingLine(
                    "启用音乐情绪沉浸",
                    "正在播放页全屏呈现封面色温；其他页面仅收敛在底部播放胶囊内部。",
                    trailing = { IslandSwitch(app.config.moodBackdropEnabled) { app.setMoodBackdropEnabled(it) } },
                )
                if (app.config.moodBackdropEnabled) {
                    SettingLine(
                        "氛围浓度",
                        "控制封面色温与浅色柔焦背景的透出强度，立即生效。",
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(0.65f to "轻淡", 1.0f to "标准", 1.35f to "浓郁").forEach { (value, label) ->
                                    ChoicePill(label, kotlin.math.abs(app.config.moodBackdropIntensity - value) < 0.08f) {
                                        app.setMoodBackdropIntensity(value)
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }

        val dockTooltipPlugin = app.plugins.dockTooltip
        if (dockTooltipPlugin != null) {
            val tipTitle = remember(dockTooltipPlugin) { runCatching { dockTooltipPlugin.title }.getOrDefault("左侧 Dock 悬停提示") }
            val tipDesc = remember(dockTooltipPlugin) {
                runCatching { dockTooltipPlugin.description }.getOrDefault("鼠标悬停在左侧竖坞图标上时，在右侧浮现名称提示。")
            }
            SettingsCard(tipTitle) {
                SettingLine(
                    "启用悬停提示",
                    tipDesc,
                    trailing = { IslandSwitch(app.config.dockTooltipEnabled) { app.setDockTooltipEnabled(it) } },
                )
                if (app.config.dockTooltipEnabled) {
                    SettingLine(
                        "弹出延迟",
                        "鼠标停在图标上多久后出现右侧名称胶囊。",
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(0 to "立即", 180 to "轻柔", 380 to "防误触").forEach { (ms, label) ->
                                    ChoicePill(label, app.config.dockTooltipDelayMs == ms) {
                                        app.setDockTooltipDelayMs(ms)
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }

        FontSettingsCard()

        SettingsCard("歌词") {
            SettingLine(
                "当前进度歌词常驻显示灰底方框",
                "开启时，舞台页当前播放到的歌词行会一直保留圆角灰底方框；关闭后仅靠字号和透明度高亮，鼠标悬停时才出现底框。",
                trailing = { IslandSwitch(app.config.highlightActiveLyricBox) { app.setHighlightActiveLyricBox(it) } },
            )
        }

        SettingsCard("灵动岛") {
            SettingLine(
                "播放时最小化窗口显示灵动岛",
                "最小化后，屏幕顶部出现一颗深色胶囊：封面、歌名和播放进度。它不占任务栏，也不会抢走当前窗口的焦点。",
                trailing = { IslandSwitch(app.config.islandOnMinimize) { app.setIslandOnMinimize(it) } },
            )
            // 总开关关掉时收起下面的细项：一排无效设置只会让人怀疑自己改错了
            if (app.config.islandOnMinimize) {
                Spacer(Modifier.height(6.dp))
                SettingLine(
                    "背景",
                    "深色玻璃会透出一点桌面；纯黑的文字对比最稳，适合亮色壁纸。",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ChoicePill("深色玻璃", app.config.islandBackground != "black") {
                                app.updateIsland { it.copy(islandBackground = "glass") }
                            }
                            ChoicePill("纯黑", app.config.islandBackground == "black") {
                                app.updateIsland { it.copy(islandBackground = "black") }
                            }
                        }
                    },
                )
                // 纯黑背景是不透明的，「透明度」只对玻璃背景有意义
                if (app.config.islandBackground != "black") {
                    OpacityRow(
                        value = app.config.islandOpacity,
                        onChange = { v -> app.updateIsland { it.copy(islandOpacity = v) } },
                    )
                }
                SettingLine(
                    "大小",
                    "胶囊和卡片的整体尺寸，按屏幕缩放比例同步放大。",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0.85f to "小", 1f to "标准", 1.2f to "大").forEach { (value, label) ->
                                ChoicePill(label, kotlin.math.abs(app.config.islandScale - value) < 0.01f) {
                                    app.updateIsland { it.copy(islandScale = value) }
                                }
                            }
                        }
                    },
                )
                SettingLine(
                    "切歌时展开",
                    "切歌、暂停、继续时展开成卡片。",
                    trailing = { IslandSwitch(app.config.islandNotify) { on -> app.updateIsland { it.copy(islandNotify = on) } } },
                )
                SettingLine(
                    "信息卡显示歌手名",
                    "在自动展开的信息卡里于歌名下方附带歌手名；点开的控制台始终只显示歌名。",
                    trailing = { IslandSwitch(app.config.islandInfoShowArtist) { on -> app.updateIsland { it.copy(islandInfoShowArtist = on) } } },
                )
                // 这个时长对「点开的控制台」同样生效，所以不受上面开关影响
                SettingLine(
                    "展开停留时长",
                    "每次展开后停留多久再自动收回——切歌顶开的和点开的都算。",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(2000 to "2 秒", 3500 to "3.5 秒", 5000 to "5 秒").forEach { (ms, label) ->
                                ChoicePill(label, app.config.islandNotifyMs == ms) {
                                    app.updateIsland { it.copy(islandNotifyMs = ms) }
                                }
                            }
                        }
                    },
                )
                SettingLine(
                    "点击胶囊",
                    "点胶囊本体时做什么。切歌时自动展开的是信息卡，只有主动点开才是带控制按钮的控制台；控制台里点封面只回主窗口的播放页，点空白处收回。",
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ChoicePill("展开控制台", app.config.islandClickAction == "console") {
                                app.updateIsland { it.copy(islandClickAction = "console") }
                            }
                            ChoicePill("回到主窗口", app.config.islandClickAction != "console") {
                                app.updateIsland { it.copy(islandClickAction = "restore") }
                            }
                        }
                    },
                )
                SettingLine(
                    "点击穿透",
                    "开启后灵动岛完全点不到，鼠标会直接落到它后面的窗口；要用主窗口就从任务栏打开。",
                    trailing = { IslandSwitch(app.config.islandClickThrough) { on -> app.updateIsland { it.copy(islandClickThrough = on) } } },
                )
            }
        }
            }
            if (section == 4) {
        SettingsCard("插件") {
            val pluginList = app.plugins.plugins
            if (pluginList.isEmpty()) {
                Text(
                    "还没有安装插件。把插件 jar 放进程序根目录的 plugins 文件夹，重启后这里会出现。",
                    color = AppColors.textDim,
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                )
            } else {
                pluginList.forEachIndexed { index, plugin ->
                    if (index > 0) Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (AppColors.isLight) AppColors.surface.copy(alpha = 0.72f) else AppColors.hover)
                            .border(1.dp, if (AppColors.isLight) AppColors.panelBorder else AppColors.borderSoft, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "${plugin.name}  v${plugin.version}",
                                    color = if (plugin.enabled) AppColors.text else AppColors.textDim,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    if (plugin.enabled) "已启用" else "已禁用",
                                    color = if (plugin.enabled) AppColors.success else AppColors.textFaint,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            if (plugin.description.isNotBlank()) {
                                Spacer(Modifier.height(3.dp))
                                Text(plugin.description, color = AppColors.textDim, fontSize = 11.sp, lineHeight = 17.sp)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        IslandSwitch(plugin.enabled) { enabled -> app.setPluginEnabled(plugin.id, enabled) }
                    }
                }
            }
            val failures = app.plugins.failures
            if (failures.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "有 ${failures.size} 个插件加载失败（完整堆栈见 app.log）：",
                    color = AppColors.warning,
                    fontSize = 11.sp,
                )
                failures.take(4).forEach { failure ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${failure.source}：${failure.message}",
                        color = AppColors.warning,
                        fontSize = 10.sp,
                        lineHeight = 15.sp,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            val pluginsDir = app.plugins.pluginsDir
            Text(
                "插件目录（程序根目录）：${pluginsDir.ifBlank { "正在扫描…" }}",
                color = AppColors.textFaint,
                fontSize = 11.sp,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("打开插件目录", {
                    if (pluginsDir.isNotBlank()) app.openUrl("file:///" + pluginsDir.replace('\\', '/'))
                })
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "插件接口见 docs/PLUGINS.md：目前开放 PCM 后处理、歌词源和房间聊天扩展点。",
                color = AppColors.textFaint,
                fontSize = 11.sp,
                lineHeight = 18.sp,
            )
        }
        SettingsCard("关于") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.linearGradient(listOf(AppColors.accent, AppColors.violet))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = Color(0xFF1A0710), modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("同聆屿 · Resonant Fennec", color = AppColors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("版本 ${BuildInfo.VERSION} · Kotlin Multiplatform + Compose", color = AppColors.textFaint, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "音乐数据来自网易云音乐与 QQ 音乐的非官方接口，仅供个人学习使用。歌曲版权归各平台与版权方所有。",
                color = AppColors.textFaint,
                fontSize = 11.sp,
                lineHeight = 18.sp,
            )
        }
            }

            Spacer(Modifier.height(if (compact) 16.dp else 118.dp))
        }
    }
}

/**
 * 透明度：和音量条一样是一条可以拖的滑条 + 百分比读数。
 * 范围 40%–100%，低于 40% 文字就压不住桌面了，所以不再往下放。
 */
@Composable
private fun OpacityRow(value: Float, onChange: (Float) -> Unit) {
    val min = 0.4f
    val max = 1f
    val shown = value.coerceIn(min, max)
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("透明度", color = AppColors.text, fontSize = 12.sp)
            Spacer(Modifier.height(2.dp))
            Text(
                "玻璃背景的不透明度。越低越能看见背后的桌面，文字对比度也会跟着变差。",
                color = AppColors.textFaint,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.width(16.dp))
        SeekBar(
            progress = ((shown - min) / (max - min)).coerceIn(0f, 1f),
            onSeek = { onChange((min + it * (max - min)).coerceIn(min, max)) },
            modifier = Modifier.width(132.dp),
            live = true,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            "${(shown * 100).roundToInt()}%",
            color = AppColors.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(36.dp),
        )
    }
}

/**
 * 开关：42×24 的胶囊轨道 + 18 的圆钮。
 * 不用 Material 的 Switch——它的尺寸和描边跟这套界面（细高光描边、胶囊按钮）不搭。
 */
@Composable
private fun IslandSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val knob by animateDpAsState(
        targetValue = if (checked) 21.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 900f),
        label = "islandKnob",
    )
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .size(width = 42.dp, height = 24.dp)
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    checked -> AppColors.accent
                    hovered -> AppColors.selected
                    else -> AppColors.hover
                },
            )
            .border(
                1.dp,
                if (checked) Color.Transparent else AppColors.border,
                RoundedCornerShape(50),
            )
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null) { onChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = knob)
                .size(18.dp)
                .clip(CircleShape)
                // 开启时圆钮用白色，压在主题粉色轨道上。
                .background(if (checked) Color.White else AppColors.textFaint),
        )
    }
}

@Composable
private fun FontSettingsCard() {
    val app = LocalApp.current
    val current = app.config.fontFamily
    var fonts by remember { mutableStateOf(Platform.availableFontFamilies()) }
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(fonts, query) {
        fonts.filter { query.isBlank() || it.contains(query, ignoreCase = true) }
    }

    SettingsCard("字体") {
        Text("界面字体", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text(
            "从系统里已安装的字体中选一个，界面文字会立即切换并记住；没有喜欢的字体可以先安装到系统再刷新列表。",
            color = AppColors.textFaint,
            fontSize = 11.sp,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(12.dp))
        Box {
            GhostPill(
                current.ifBlank { "系统默认（Sans Serif）" }.take(28),
                { expanded = true },
                icon = Icons.Rounded.FormatSize,
            )
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false; query = "" },
                modifier = Modifier.width(320.dp).heightIn(max = 420.dp),
            ) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it.take(40) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppColors.hover)
                            .border(1.dp, AppColors.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp),
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = AppColors.fontFamily, color = AppColors.text, fontSize = 12.sp),
                        cursorBrush = SolidColor(AppColors.accent),
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text("搜索字体…", color = AppColors.textFaint, fontSize = 11.sp)
                                }
                                inner()
                            }
                        },
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            "系统默认（Sans Serif）",
                            color = if (current.isBlank()) AppColors.accent else AppColors.text,
                            fontSize = 12.sp,
                            fontWeight = if (current.isBlank()) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    },
                    onClick = {
                        app.setFontFamily("")
                        expanded = false
                        query = ""
                    },
                )
                if (filtered.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text("没有匹配的字体", color = AppColors.textFaint, fontSize = 12.sp) },
                        onClick = {},
                    )
                } else {
                    filtered.forEach { name ->
                        val selected = name == current
                        DropdownMenuItem(
                            text = {
                                Text(
                                    name,
                                    color = if (selected) AppColors.accent else AppColors.text,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                app.setFontFamily(name)
                                expanded = false
                                query = ""
                            },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostPill("刷新字体列表", { fonts = Platform.availableFontFamilies() })
            Text("${fonts.size} 个可用字体", color = AppColors.textFaint, fontSize = 11.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text("预览", color = AppColors.textFaint, fontSize = 10.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "同聆屿 · 喜欢的声音，和喜欢的人。",
            color = AppColors.text,
            fontFamily = AppColors.fontFamily,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "The quick brown fox jumps over the lazy dog. 0123456789",
            color = AppColors.textDim,
            fontFamily = AppColors.fontFamily,
            fontSize = 12.sp,
        )
    }
}

/** 选项胶囊：选中用强调色淡底，和分组导航保持一致；不可用时弱化展示并屏蔽点击。 */
@Composable
private fun ChoicePill(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    !enabled && selected -> AppColors.hover
                    !enabled -> Color.Transparent
                    selected -> AppColors.accent.copy(alpha = if (AppColors.isLight) 0.14f else 0.2f)
                    hovered -> AppColors.hover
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
            .then(
                if (enabled) {
                    Modifier
                        .hoverable(interaction)
                        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = when {
                !enabled -> AppColors.textFaint.copy(alpha = AppColors.textFaint.alpha * 0.65f)
                selected -> AppColors.accent
                else -> AppColors.textDim
            },
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun SettingsTab(title: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    // 选中的组用强调色淡底，和坞、播放胶囊的「当前状态」语言一致
                    selected -> AppColors.accent.copy(alpha = if (AppColors.isLight) 0.14f else 0.2f)
                    hovered -> AppColors.hover
                    else -> Color.Transparent
                },
            )
            .border(
                1.dp,
                if (selected) AppColors.accent.copy(alpha = 0.55f) else AppColors.border,
                RoundedCornerShape(50),
            )
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = if (selected) AppColors.accent else AppColors.textDim,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(20.dp)) {
            SectionTitle(title)
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun AccountRow(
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
            CoverArt(avatar, Modifier.size(42.dp), corner = 21.dp, showIcon = false, thumbnail = true)
        } else {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            if (loggedIn) listOf(AppColors.accent, AppColors.violet)
                            else listOf(AppColors.selected, AppColors.hover),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Person, null, tint = if (loggedIn) AppColors.onAccent else AppColors.textDim, modifier = Modifier.size(20.dp))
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
private fun SettingLine(title: String, value: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = AppColors.text, fontSize = 12.sp)
            Spacer(Modifier.height(2.dp))
            Text(value, color = AppColors.textFaint, fontSize = 11.sp, lineHeight = 16.sp)
        }
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            trailing.invoke()
        }
    }
}






