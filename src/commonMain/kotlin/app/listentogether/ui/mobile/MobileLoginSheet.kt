package app.listentogether.ui.mobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.MusicSource
import app.listentogether.core.ToastKind
import app.listentogether.core.source.netease.NeteaseQrLogin
import app.listentogether.core.source.qq.QqQrLogin
import app.listentogether.ui.LocalApp
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.components.PrimaryPill
import app.listentogether.ui.theme.AppColors
import kotlinx.coroutines.launch

/**
 * 手机专属登录浮层：
 * - 网易云：一键拉起网易云音乐 App 授权 + 内置网页登录（手机号/验证码直抓 MUSIC_U）+ 存相册/剪贴板导入；
 * - QQ 音乐：一键拉起 QQ 音乐 App 授权（后台 MQTT 自动回票）+ 存相册扫一扫/剪贴板导入；
 * - 保留可展开的二维码卡片供第二台设备扫码。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MobileLoginSheet() {
    val app = LocalApp.current
    val bridge = LocalMobileBridge.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(app.loginTab) }
    var showQr by remember { mutableStateOf(false) }
    val neteaseState by app.login.state.collectAsState()
    val qqState by app.qqLogin.state.collectAsState()
    val light = AppColors.isLight

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xA8000000))
            .clickable { app.closeLogin() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    if (light) {
                        Brush.verticalGradient(listOf(AppColors.surface, AppColors.surfaceHigh))
                    } else {
                        Brush.verticalGradient(listOf(Color(0xFF20192D), Color(0xFF110D19)))
                    },
                )
                .border(1.dp, if (light) AppColors.panelBorder else AppColors.border, shape)
                .pointerInput(Unit) { detectTapGestures { } }
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("登录你的音乐账号", color = AppColors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(AppColors.hover)
                        .clickable { app.closeLogin() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, "关闭", tint = AppColors.textDim, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "登录只保存在本机，不会上传到任何服务器。",
                color = AppColors.textFaint,
                fontSize = 11.sp,
            )
            Spacer(Modifier.height(16.dp))

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppColors.hover)
                    .padding(4.dp),
            ) {
                MobileLoginTab("网易云音乐", tab == 0, Modifier.weight(1f)) {
                    tab = 0
                    app.selectLoginTab(0)
                }
                MobileLoginTab("QQ 音乐", tab == 1, Modifier.weight(1f)) {
                    tab = 1
                    app.selectLoginTab(1)
                }
            }
            Spacer(Modifier.height(18.dp))

            if (tab == 0) {
                if (app.neteaseLoggedIn) {
                    LoggedInBlock(
                        avatar = app.config.neteaseAvatar,
                        name = app.config.neteaseNickname.ifBlank { "网易云用户" },
                        onLogout = {
                            app.logoutNetease()
                            app.closeLogin()
                        },
                    )
                } else {
                    Text(
                        neteaseState.message.ifBlank { "正在准备网易云授权会话…" },
                        color = if (neteaseState.phase == NeteaseQrLogin.Phase.ERROR) AppColors.danger else AppColors.textDim,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(14.dp))

                    PrimaryPill(
                        text = "打开网易云音乐授权登录",
                        icon = Icons.Rounded.OpenInNew,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val url = neteaseState.url
                            if (url.isBlank()) {
                                app.toast("授权链接还在准备中，请稍候", ToastKind.INFO)
                            } else if (!bridge.openMusicAppLogin(MusicSource.NETEASE, url)) {
                                app.toast("未能拉起网易云音乐，可改用下方网页登录或相册扫码", ToastKind.INFO)
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    GhostPill(
                        text = "手机号 / 验证码网页登录",
                        icon = Icons.Rounded.Language,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val opened = bridge.openNeteaseWebLogin { cookie ->
                                app.signInNeteaseWithCookie(cookie)
                            }
                            if (!opened) {
                                app.toast("当前环境暂不支持内置网页登录", ToastKind.ERROR)
                            }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GhostPill(
                            "导入电脑登录",
                            icon = Icons.Rounded.ContentPaste,
                            onClick = {
                                val text = clipboard.getText()?.text.orEmpty()
                                if (text.isBlank()) {
                                    app.toast("剪贴板是空的，请先在电脑端「设置 → 账号」复制登录状态", ToastKind.INFO)
                                } else if (app.importAccountBundle(text)) {
                                    app.closeLogin()
                                }
                            },
                        )
                        GhostPill(
                            "保存二维码",
                            icon = Icons.Rounded.Download,
                            onClick = {
                                val qr = neteaseState.qr
                                if (qr == null) {
                                    app.toast("二维码尚未生成", ToastKind.INFO)
                                } else {
                                    scope.launch {
                                        val ok = bridge.saveQrToGallery(qr, "netease")
                                        app.toast(
                                            if (ok) "已保存到相册 Pictures/ResonantFennec" else "保存失败",
                                            if (ok) ToastKind.SUCCESS else ToastKind.ERROR,
                                        )
                                    }
                                }
                            },
                        )
                        GhostPill(
                            "复制链接",
                            icon = Icons.Rounded.ContentCopy,
                            onClick = {
                                if (neteaseState.url.isNotBlank()) {
                                    clipboard.setText(AnnotatedString(neteaseState.url))
                                    app.toast("登录链接已复制", ToastKind.SUCCESS)
                                }
                            },
                        )
                        GhostPill(
                            if (showQr) "收起二维码" else "显示二维码",
                            icon = Icons.Rounded.QrCode2,
                            onClick = { showQr = !showQr },
                        )
                    }

                    AnimatedVisibility(visible = showQr) {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier
                                    .size(200.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White),
                                contentAlignment = Alignment.Center,
                            ) {
                                val qr = neteaseState.qr
                                if (qr != null) {
                                    Image(qr, "网易云登录二维码", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                } else {
                                    Icon(Icons.Rounded.QrCode2, null, tint = Color(0xFF262030), modifier = Modifier.size(56.dp))
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            GhostPill("刷新二维码", {
                                app.login.cancel()
                                app.login.start()
                            }, icon = Icons.Rounded.Refresh)
                        }
                    }
                }
            } else {
                if (app.qqLoggedIn) {
                    LoggedInBlock(
                        avatar = app.config.qqAvatar,
                        name = app.config.qqNickname.ifBlank { "QQ 用户" },
                        onLogout = {
                            app.logoutQq()
                            app.closeLogin()
                        },
                    )
                } else {
                    Text(
                        qqState.message.ifBlank { "正在建立 QQ 音乐授权通道…" },
                        color = if (qqState.phase == QqQrLogin.Phase.ERROR) AppColors.danger else AppColors.textDim,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(14.dp))

                    PrimaryPill(
                        text = "打开 QQ 音乐授权登录",
                        icon = Icons.Rounded.OpenInNew,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val url = qqState.url
                            if (url.isBlank()) {
                                app.toast("授权链接还在准备中，请稍候", ToastKind.INFO)
                            } else if (!bridge.openMusicAppLogin(MusicSource.QQ, url)) {
                                app.toast("未能拉起 QQ 音乐，可保存二维码后在 QQ 音乐内扫一扫相册", ToastKind.INFO)
                            }
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GhostPill(
                            "导入电脑登录",
                            icon = Icons.Rounded.ContentPaste,
                            onClick = {
                                val text = clipboard.getText()?.text.orEmpty()
                                if (text.isBlank()) {
                                    app.toast("剪贴板是空的，请先在电脑端「设置 → 账号」复制登录状态", ToastKind.INFO)
                                } else if (app.importAccountBundle(text)) {
                                    app.closeLogin()
                                }
                            },
                        )
                        GhostPill(
                            "保存二维码到相册",
                            icon = Icons.Rounded.Download,
                            onClick = {
                                val qr = qqState.qr
                                if (qr == null) {
                                    app.toast("二维码尚未生成", ToastKind.INFO)
                                } else {
                                    scope.launch {
                                        val ok = bridge.saveQrToGallery(qr, "qq")
                                        app.toast(
                                            if (ok) "已保存到相册，打开 QQ 音乐扫一扫选相册即可" else "保存失败",
                                            if (ok) ToastKind.SUCCESS else ToastKind.ERROR,
                                        )
                                    }
                                }
                            },
                        )
                        GhostPill(
                            if (showQr) "收起二维码" else "显示二维码",
                            icon = Icons.Rounded.QrCode2,
                            onClick = { showQr = !showQr },
                        )
                    }

                    AnimatedVisibility(visible = showQr) {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier
                                    .size(200.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White),
                                contentAlignment = Alignment.Center,
                            ) {
                                val qr = qqState.qr
                                if (qr != null) {
                                    Image(qr, "QQ 音乐登录二维码", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                                } else {
                                    Icon(Icons.Rounded.QrCode2, null, tint = Color(0xFF262030), modifier = Modifier.size(56.dp))
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            GhostPill("刷新二维码", {
                                app.qqLogin.cancel()
                                app.qqLogin.start()
                            }, icon = Icons.Rounded.Refresh)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun MobileLoginTab(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AppColors.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) AppColors.onAccent else AppColors.textDim,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LoggedInBlock(avatar: String, name: String, onLogout: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (avatar.isNotBlank()) {
            CoverArt(avatar, Modifier.size(56.dp), corner = 28.dp, showIcon = false, thumbnail = true)
            Spacer(Modifier.height(10.dp))
        }
        Text("已登录：$name", color = AppColors.success, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(14.dp))
        GhostPill("退出登录", onLogout)
    }
}
