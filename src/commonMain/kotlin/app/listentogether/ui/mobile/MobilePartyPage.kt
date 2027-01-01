package app.listentogether.ui.mobile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.AppState
import app.listentogether.core.ToastKind
import app.listentogether.core.party.PartyMember
import app.listentogether.core.party.PartyNoticeMode
import app.listentogether.core.party.PartyTab
import app.listentogether.core.party.PartyUiState
import app.listentogether.ui.LocalApp
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.EqualizerBars
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.components.GlassSurface
import app.listentogether.ui.components.PrimaryPill
import app.listentogether.ui.components.SyncImageCarousel
import app.listentogether.ui.theme.AppColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 移动端一起听页面（大厅 + 房间单栏重构，完全复用 ServerPartyService 协议，不含插件 UI）。
 */
@Composable
fun MobilePartyPage() {
    val app = LocalApp.current
    val party by app.party.state.collectAsState()
    if (!party.inRoom) {
        MobilePartyLobby(app, party)
    } else {
        MobilePartyRoom(app, party)
    }
}

@Composable
private fun MobilePartyLobby(app: AppState, party: PartyUiState) {
    var nickname by remember { mutableStateOf(app.config.nickname) }
    var hostCode by remember { mutableStateOf(app.generateRoomCode()) }
    var joinCode by remember { mutableStateOf("") }
    var joinTotp by remember { mutableStateOf("") }
    var showTotpField by remember { mutableStateOf(false) }

    val publicTab = app.partyTab == PartyTab.PUBLIC
    var serverReady by remember { mutableStateOf(false) }
    var serverError by remember { mutableStateOf<String?>(null) }
    val gateChecking = !serverReady && serverError == null

    LaunchedEffect(app.config.serverUrl) {
        serverReady = false
        serverError = null
        app.probePartyServer()
            .onSuccess {
                serverReady = true
                app.clearPartyError()
            }
            .onFailure { serverError = it.message ?: "连不上服务器" }
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .padding(top = 18.dp),
    ) {
        Text("一起听", style = MaterialTheme.typography.headlineLarge, color = AppColors.text)
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                gateChecking -> "正在确认房间服务器是否可用…"
                !serverReady -> "服务器暂时连不上，请先在设置里检查地址"
                publicTab -> "填个昵称，直接进入服务器上的公共房间。"
                else -> "输入 6 位口令加入朋友的房间，或创建一个新房间。"
            },
            color = AppColors.textDim,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(14.dp))

        // 服务器状态点
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (serverReady) AppColors.success else AppColors.textFaint),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                when {
                    gateChecking -> "正在检测房间服务器…"
                    serverReady -> "房间服务器可用"
                    else -> "房间服务器不可用"
                },
                color = if (serverReady) AppColors.textDim else AppColors.textFaint,
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.height(14.dp))

        // 公共房间 / 私人房间全宽双段胶囊
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(AppColors.hover)
                .border(1.dp, AppColors.borderSoft, RoundedCornerShape(14.dp))
                .padding(4.dp),
        ) {
            PartySegment("公共房间", publicTab, Modifier.weight(1f)) { app.partyTab = PartyTab.PUBLIC }
            PartySegment("私人房间", !publicTab, Modifier.weight(1f)) { app.partyTab = PartyTab.PRIVATE }
        }
        Spacer(Modifier.height(16.dp))

        if (!serverReady) {
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(bottom = 120.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (gateChecking) {
                    Text("正在连接 ${app.config.serverUrl.ifBlank { "房间服务器" }} …", color = AppColors.textDim, fontSize = 12.sp)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        GlassSurface(Modifier.size(80.dp), shape = RoundedCornerShape(24.dp)) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Wifi, null, tint = AppColors.textDim, modifier = Modifier.size(34.dp))
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(
                            if (app.config.serverUrl.isBlank()) "还没有填写服务器地址" else "房间服务器暂时不可用",
                            color = AppColors.text,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            serverError ?: "请前往设置页面检查服务器地址并测试连接。",
                            color = AppColors.textDim,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(18.dp))
                        PrimaryPill("去设置", { app.openPartyServerSettings() })
                    }
                }
            }
        } else {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (party.error != null) {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(AppColors.danger))
                            Spacer(Modifier.width(10.dp))
                            Text(party.error, color = AppColors.danger, fontSize = 12.sp)
                        }
                    }
                }

                if (publicTab) {
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Public, null, tint = AppColors.accent, modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("公共房间", color = AppColors.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Text("无需口令，填昵称即可加入", color = AppColors.textFaint, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            MobilePartyField("你的昵称", nickname, "听友", { nickname = it.take(20) })
                            Spacer(Modifier.height(16.dp))
                            PrimaryPill(
                                "进入公共房间",
                                { app.joinPublicRoom(nickname) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                "服务器只转发歌单与播放进度；每位成员用自己的账号取流，音频与登录凭据不经过服务器。",
                                color = AppColors.textFaint,
                                fontSize = 11.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                } else {
                    // 手机端高频场景优先：加入房间置顶
                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.violet.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Group, null, tint = AppColors.violet, modifier = Modifier.size(19.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("加入私人房间", color = AppColors.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Text("输入房主分享的 6 位数字口令", color = AppColors.textFaint, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            MobilePartyField(
                                "房间口令",
                                joinCode,
                                "6 位数字",
                                { joinCode = it.filter(Char::isDigit).take(6) },
                                numeric = true,
                            )
                            Spacer(Modifier.height(12.dp))
                            MobilePartyField("你的昵称", nickname, "听友", { nickname = it.take(20) })
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showTotpField = !showTotpField }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (showTotpField) "收起房主验证码（可选）" else "常驻房间房主验证码（可选）",
                                    color = AppColors.textDim,
                                    fontSize = 11.sp,
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    if (showTotpField) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    null,
                                    tint = AppColors.textFaint,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            AnimatedVisibility(visible = showTotpField) {
                                Column(Modifier.padding(top = 8.dp)) {
                                    MobilePartyField(
                                        "房主验证码",
                                        joinTotp,
                                        "6 位 TOTP 验证码，留空为普通成员",
                                        { joinTotp = it.filter(Char::isDigit).take(6) },
                                        numeric = true,
                                    )
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            PrimaryPill(
                                "加入房间",
                                { app.joinRoom("", nickname, joinCode, joinTotp) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.padding(20.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Wifi, null, tint = AppColors.accent, modifier = Modifier.size(19.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("创建私人房间", color = AppColors.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Text("生成 6 位口令发给朋友一起听", color = AppColors.textFaint, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(verticalAlignment = Alignment.Bottom) {
                                MobilePartyField(
                                    "房间口令",
                                    hostCode,
                                    "6 位数字",
                                    { hostCode = it.filter(Char::isDigit).take(6) },
                                    numeric = true,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(10.dp))
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(AppColors.hover)
                                        .clickable { hostCode = app.generateRoomCode() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Refresh, "换一个口令", tint = AppColors.textDim, modifier = Modifier.size(19.dp))
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            MobilePartyField("你的昵称", nickname, "听友", { nickname = it.take(20) })
                            Spacer(Modifier.height(16.dp))
                            PrimaryPill(
                                "创建房间",
                                { app.hostRoom(app.config.roomPort, nickname, hostCode) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(152.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MobilePartyRoom(app: AppState, party: PartyUiState) {
    val clipboard = LocalClipboardManager.current
    val queueSnapshot by remember(app.player) {
        app.player.state.map { Triple(it.queue, it.currentItemId, it.index) }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.let { Triple(it.queue, it.currentItemId, it.index) })
    val isPlaying by remember(app.player) {
        app.player.state.map { it.playing }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.playing)
    val (queue, currentItemId, currentIndex) = queueSnapshot
    val upcomingCount = remember(queue, currentIndex) {
        if (queue.isEmpty()) 0
        else if (currentIndex < 0) queue.size
        else (queue.size - currentIndex - 1).coerceAtLeast(0)
    }

    val isPublic = party.isPublic
    var activeTab by remember { mutableIntStateOf(0) } // 0 = 房间队列，1 = 房间公告
    var permsExpanded by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp)
            .padding(top = 14.dp),
    ) {
        // 顶部紧凑房间信息卡
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(AppColors.success))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (party.isHost) "你是房主" else "已加入",
                                color = AppColors.success,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (party.status.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Text(party.status, color = AppColors.textFaint, fontSize = 10.sp, maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                if (isPublic) "公共房间" else "口令 ${party.roomCode}",
                                color = AppColors.text,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (isPublic) {
                                Spacer(Modifier.width(8.dp))
                                Text("无需口令", color = AppColors.accentSoft, fontSize = 11.sp, modifier = Modifier.padding(bottom = 2.dp))
                            }
                        }
                    }
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(AppColors.hover)
                            .clickable {
                                clipboard.setText(
                                    AnnotatedString(
                                        if (isPublic) {
                                            "同聆屿公共房间：${party.address}（打开「一起听 → 公共房间」输入昵称即可加入）"
                                        } else {
                                            "同聆屿房间：${party.address}  口令：${party.roomCode}"
                                        },
                                    ),
                                )
                                app.toast("邀请已复制", ToastKind.SUCCESS)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.ContentCopy, "复制邀请", tint = AppColors.textDim, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(AppColors.danger.copy(alpha = 0.12f))
                            .clickable { app.leaveRoom() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Logout, "离开房间", tint = AppColors.danger, modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(10.dp))
                // 可点击复制的地址行
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppColors.hover)
                        .clickable {
                            clipboard.setText(AnnotatedString(party.address))
                            app.toast("地址已复制", ToastKind.SUCCESS)
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        party.address,
                        color = AppColors.textDim,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Rounded.ContentCopy, null, tint = AppColors.textFaint, modifier = Modifier.size(12.dp))
                }

                Spacer(Modifier.height(12.dp))
                // 横向可滚动成员胶囊
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(party.members, key = { it.id }) { member ->
                        val isMe = member.id == party.myId
                        MobileMemberPill(member, avatarUrl = if (isMe) app.currentAvatarUrl else "")
                    }
                }

                Spacer(Modifier.height(10.dp))
                if (party.isHost) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(AppColors.hover.copy(alpha = 0.65f))
                            .clickable { permsExpanded = !permsExpanded }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Tune, null, tint = AppColors.accent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("房主权限设置", color = AppColors.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.weight(1f))
                        Icon(
                            if (permsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            null,
                            tint = AppColors.textDim,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    AnimatedVisibility(visible = permsExpanded) {
                        Column(
                            Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            MobilePermSwitch("允许成员控制播放", party.allowGuestControl) {
                                app.party.setAllowGuestControl(it)
                            }
                            MobilePermSwitch("允许成员添加歌曲", party.allowGuestAddToQueue) {
                                app.party.setAllowGuestAddToQueue(it)
                            }
                            MobilePermSwitch("允许成员直接点播", party.allowGuestPlayNow) {
                                app.party.setAllowGuestPlayNow(it)
                            }
                        }
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PermBadge("播控", party.allowGuestControl)
                        PermBadge("加歌", party.allowGuestAddToQueue)
                        PermBadge("直点", party.allowGuestPlayNow)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // 主体分段切换：房间队列 / 房间公告
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(AppColors.hover)
                .border(1.dp, AppColors.borderSoft, RoundedCornerShape(14.dp))
                .padding(4.dp),
        ) {
            PartySegment("房间队列 (${queue.size})", activeTab == 0, Modifier.weight(1f)) { activeTab = 0 }
            PartySegment("房间公告", activeTab == 1, Modifier.weight(1f)) { activeTab = 1 }
        }

        Spacer(Modifier.height(12.dp))

        if (activeTab == 0) {
            // 房间队列主体
            Column(Modifier.weight(1f).fillMaxWidth()) {
                if (party.isHost && queue.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "共 ${queue.size} 首 · 待播 $upcomingCount 首",
                            color = AppColors.textFaint,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (upcomingCount > 0) {
                            GhostPill("清待播", { app.player.clearQueue(upcomingOnly = true) })
                            Spacer(Modifier.width(6.dp))
                        }
                        GhostPill("清空", { app.player.clearQueue(upcomingOnly = false) })
                    }
                }
                if (queue.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(bottom = 120.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (party.isHost) "房间队列里还没有歌" else "房间里还没排歌",
                                color = AppColors.textDim,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                when {
                                    party.isHost -> "去发现或搜索页点歌，歌曲就会同步排到这里。"
                                    party.allowGuestPlayNow -> "去发现或搜索页点击歌曲即可直接插播。"
                                    party.allowGuestAddToQueue -> "去发现或搜索页点击歌曲即可加入待播队尾。"
                                    else -> "等待房主排歌，或等房主开放成员点歌权限。"
                                },
                                color = AppColors.textFaint,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 156.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(queue, key = { _, item -> item.itemId }) { index, item ->
                            val track = item.track
                            val isCurrent = item.itemId == currentItemId
                            val isPast = currentIndex >= 0 && index < currentIndex
                            val canRemove = party.isHost ||
                                (item.addedById == party.myId && (!isCurrent || party.allowGuestControl || party.allowGuestPlayNow))
                            val subtitle = listOfNotNull(
                                track.artists.takeIf { it.isNotBlank() },
                                item.addedByName.takeIf { it.isNotBlank() }?.let { "点播：$it" },
                            ).joinToString(" · ")
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .alpha(if (isPast) 0.62f else 1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isCurrent) AppColors.accent.copy(alpha = 0.10f) else Color.Transparent)
                                    .clickable { app.player.playQueueItem(item.itemId) }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) {
                                    if (isCurrent) {
                                        EqualizerBars(playing = isPlaying, modifier = Modifier.size(width = 14.dp, height = 13.dp))
                                    } else {
                                        Text("${index + 1}", color = AppColors.textFaint, fontSize = 11.sp)
                                    }
                                }
                                CoverArt(track.coverUrl, Modifier.size(40.dp), corner = 9.dp, thumbnail = true)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        track.name.ifBlank { "正在加载歌曲信息…" },
                                        color = if (isCurrent) AppColors.accentSoft else AppColors.text,
                                        fontSize = 13.sp,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (subtitle.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(subtitle, color = AppColors.textDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (canRemove) {
                                    Box(
                                        Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .clickable { app.player.removeQueueItem(item.itemId) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, "移除", tint = AppColors.textFaint, modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // 房间公告主体
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                val notice = party.notice
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    if (notice.mode == PartyNoticeMode.IMAGES && notice.images.isNotEmpty()) {
                        SyncImageCarousel(
                            images = notice.images,
                            onNeedImage = { app.ensureNoticeImage(it) },
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f),
                            corner = 20.dp,
                        )
                    } else {
                        val noticeText = notice.text.trim()
                        Column(Modifier.padding(18.dp)) {
                            Text("服务器公告", color = AppColors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                noticeText.ifEmpty { "服主还没有发布公告" },
                                color = if (noticeText.isEmpty()) AppColors.textFaint else AppColors.textDim,
                                fontSize = 13.sp,
                                lineHeight = 21.sp,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(156.dp))
            }
        }
    }
}

@Composable
private fun PartySegment(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) AppColors.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) AppColors.onAccent else AppColors.textDim,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun MobileMemberPill(member: PartyMember, avatarUrl: String) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (AppColors.isLight) AppColors.surface else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (AppColors.isLight) AppColors.panelBorder else AppColors.hover, RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (avatarUrl.isNotBlank()) {
            CoverArt(avatarUrl, Modifier.size(20.dp), corner = 10.dp, showIcon = false, thumbnail = true)
        } else {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                if (member.isHost) AppColors.accent else AppColors.violet,
                                AppColors.cyan.copy(alpha = 0.8f),
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(member.name.take(1), color = Color(0xFF1A0710), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(6.dp))
        Text(member.name, color = AppColors.text, fontSize = 11.sp)
        if (member.isHost) {
            Spacer(Modifier.width(4.dp))
            Text("房主", color = AppColors.accent, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PermBadge(label: String, enabled: Boolean) {
    val color = if (enabled) AppColors.success else AppColors.warning
    Text(
        "$label：${if (enabled) "开放" else "仅房主"}",
        color = color,
        fontSize = 10.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun MobilePermSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val knob by animateDpAsState(
        targetValue = if (checked) 17.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 900f),
        label = "mPermKnob",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = AppColors.textDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .size(width = 32.dp, height = 18.dp)
                .clip(RoundedCornerShape(50))
                .background(if (checked) AppColors.accent else AppColors.hover)
                .border(1.dp, if (checked) Color.Transparent else AppColors.border, RoundedCornerShape(50)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .offset(x = knob)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(if (checked) Color.White else AppColors.textFaint),
            )
        }
    }
}

@Composable
private fun MobilePartyField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    numeric: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(label, color = AppColors.textFaint, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.hover)
                .border(1.dp, AppColors.borderSoft, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
            ),
            textStyle = TextStyle(fontFamily = AppColors.fontFamily, color = AppColors.text, fontSize = 13.sp),
            cursorBrush = SolidColor(AppColors.accent),
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(placeholder, color = AppColors.textFaint, fontSize = 12.sp)
                    }
                    inner()
                }
            },
        )
    }
}
