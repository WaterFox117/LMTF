package app.listentogether.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.ToastKind
import app.listentogether.core.source.netease.NeteaseQrLogin
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors

@Composable
fun LoginOverlay() {
    val app = LocalApp.current
    var tab by remember { mutableStateOf(app.loginTab) }
    val state by app.login.state.collectAsState()
    val clipboard = LocalClipboardManager.current
    var cookie by remember { mutableStateOf("") }
    var neteaseCookie by remember { mutableStateOf("") }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color(0xB8000000))
            .clickable { app.closeLogin() },
        contentAlignment = Alignment.Center,
    ) {
        // 手机竖屏放不下 540dp：按屏宽收窄，桌面仍保持原来的 540。
        val panelWidth = minOf(maxWidth * 0.92f, 540.dp)
        val light = AppColors.isLight
        Column(
            Modifier
                .width(panelWidth)
                .clip(RoundedCornerShape(26.dp))
                .background(
                    if (light) {
                        Brush.verticalGradient(listOf(AppColors.surface, AppColors.surfaceHigh))
                    } else {
                        Brush.verticalGradient(
                            listOf(Color(0xFF211A2E), Color(0xFF100C18)),
                        )
                    },
                )
                .border(
                    1.dp,
                    if (light) AppColors.panelBorder else Color.White.copy(alpha = 0.1f),
                    RoundedCornerShape(26.dp),
                )
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(26.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("登录你的音乐账号", color = AppColors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(30.dp)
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
                "用你自己的账号登录，听你能听的歌。登录只发生在这台电脑上，凭据保存在本地数据目录，不会上传。",
                color = AppColors.textFaint,
                fontSize = 11.sp,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.hover)
                    .padding(4.dp),
            ) {
                LoginTab("网易云扫码", tab == 0) { tab = 0 }
                LoginTab("QQ Cookie", tab == 1) { tab = 1 }
            }
            Spacer(Modifier.height(20.dp))

            if (tab == 0) {
                if (app.netease.loggedIn) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "已登录：${app.config.neteaseNickname.ifBlank { "网易云用户" }}",
                            color = AppColors.success,
                            fontSize = 13.sp,
                        )
                        Spacer(Modifier.height(14.dp))
                        GhostPill("退出登录", { app.logoutNetease(); app.closeLogin() })
                    }
                } else {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier
                                .size(236.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.White),
                            contentAlignment = Alignment.Center,
                        ) {
                            val qr = state.qr
                            if (qr != null) {
                                Image(qr, "网易云登录二维码", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Rounded.QrCode2, null, tint = Color(0xFF262030), modifier = Modifier.size(56.dp))
                                    Spacer(Modifier.height(8.dp))
                                    Text("生成失败，请刷新", color = Color(0xFF6F6987), fontSize = 10.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            state.message.ifBlank { "打开网易云音乐 App，扫描二维码" },
                            color = if (state.phase == NeteaseQrLogin.Phase.ERROR) AppColors.danger else AppColors.textDim,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "扫码后需要在手机上点确认；登录后可播放账号有权限的歌曲。",
                            color = AppColors.textFaint,
                            fontSize = 10.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GhostPill("刷新二维码", {
                                app.login.cancel()
                                app.login.start()
                            }, icon = Icons.Rounded.Refresh)
                            GhostPill("复制登录链接", {
                                if (state.url.isNotBlank()) {
                                    clipboard.setText(AnnotatedString(state.url))
                                    app.toast("登录链接已复制", ToastKind.SUCCESS)
                                }
                            }, icon = Icons.Rounded.ContentCopy)
                            GhostPill("在浏览器登录", { app.openUrl("https://music.163.com/") }, icon = Icons.Rounded.OpenInNew)
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "扫码一直失败？可以在浏览器登录 music.163.com，F12 → 网络 → 复制请求头里的 Cookie 粘到这里（至少包含 MUSIC_U）。",
                            color = AppColors.textFaint,
                            fontSize = 10.sp,
                            lineHeight = 16.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        BasicTextField(
                            value = neteaseCookie,
                            onValueChange = { neteaseCookie = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(62.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.045f))
                                .border(1.dp, AppColors.hover, RoundedCornerShape(10.dp))
                                .padding(10.dp),
                            textStyle = TextStyle(fontFamily = AppColors.fontFamily, color = AppColors.text, fontSize = 11.sp, lineHeight = 16.sp),
                            cursorBrush = SolidColor(AppColors.accent),
                            decorationBox = { inner ->
                                Box(Modifier.fillMaxSize()) {
                                    if (neteaseCookie.isEmpty()) {
                                        Text("MUSIC_U=...; __csrf=...;", color = AppColors.textFaint, fontSize = 10.sp)
                                    }
                                    inner()
                                }
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                        GhostPill("保存网易云 Cookie", {
                            app.saveNeteaseCookie(neteaseCookie)
                        })
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        "1. 浏览器打开 y.qq.com 并登录\n2. F12 → 网络 → 任意请求 → 请求头 Cookie\n3. 复制包含 uin 和 qqmusic_key 的整段内容",
                        color = AppColors.textDim,
                        fontSize = 12.sp,
                        lineHeight = 20.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    BasicTextField(
                        value = cookie,
                        onValueChange = { cookie = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.045f))
                            .border(1.dp, AppColors.hover, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        textStyle = TextStyle(fontFamily = AppColors.fontFamily, color = AppColors.text, fontSize = 11.sp, lineHeight = 17.sp),
                        cursorBrush = SolidColor(AppColors.accent),
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxSize()) {
                                if (cookie.isEmpty()) {
                                    Text("uin=...; qqmusic_key=...;", color = AppColors.textFaint, fontSize = 11.sp)
                                }
                                inner()
                            }
                        },
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryPill("保存 Cookie", {
                            if (app.saveQqCookie(cookie)) {
                                app.toast("QQ 音乐已登录", ToastKind.SUCCESS)
                                app.closeLogin()
                            }
                        })
                        GhostPill("打开 y.qq.com", { app.openUrl("https://y.qq.com/") }, icon = Icons.Rounded.OpenInNew)
                    }
                    if (app.qq.loggedIn) {
                        Spacer(Modifier.height(12.dp))
                        Text("已保存 QQ Cookie，可以获取账号有权限的音质。", color = AppColors.success, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginTab(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text,
        color = if (selected) Color(0xFF1A0710) else AppColors.textDim,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (selected) Brush.horizontalGradient(listOf(AppColors.accent, AppColors.violet))
                else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
