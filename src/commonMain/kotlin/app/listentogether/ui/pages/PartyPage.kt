package app.listentogether.ui.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.AppState
import app.listentogether.core.Page
import app.listentogether.core.ToastKind
import app.listentogether.core.party.PartyMode
import app.listentogether.core.party.PartyUiState
import app.listentogether.ui.LocalApp
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.components.GlassSurface
import app.listentogether.ui.components.PrimaryPill
import app.listentogether.ui.components.TagChip
import app.listentogether.ui.theme.AppColors

@Composable
fun PartyPage() {
    val app = LocalApp.current
    val party by app.party.state.collectAsState()
    if (!party.inRoom) {
        Lobby(app, party)
    } else {
        Room(app, party)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Lobby(app: AppState, party: PartyUiState) {
    var nickname by remember { mutableStateOf(app.config.nickname) }
    var hostCode by remember { mutableStateOf(app.generateRoomCode()) }
    var hostPort by remember { mutableStateOf(app.config.roomPort.toString()) }
    var joinAddress by remember { mutableStateOf("") }
    var joinCode by remember { mutableStateOf("") }
    val cloud = app.activePartyMode == PartyMode.FIREBASE
    val compact = LocalIsCompact.current

    // 进入页面先探一次服务器；不可用时把创建 / 加入藏起来，只留「去设置」。
    var serverReady by remember { mutableStateOf(false) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var probeKey by remember { mutableStateOf(0) }
    val gateChecking = !cloud && !serverReady && serverError == null
    // 后端没准备好时先不露出创建 / 加入：自建服务器看探测结果，Firebase 看是否已配置。
    val roomsVisible = if (cloud) app.firebaseConfigured else serverReady

    LaunchedEffect(cloud, app.config.serverUrl, probeKey) {
        if (cloud) return@LaunchedEffect
        serverReady = false
        serverError = null
        app.probePartyServer()
            .onSuccess { serverReady = true }
            .onFailure { serverError = it.message ?: "连不上服务器" }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 20.dp else 30.dp, vertical = 24.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("一起听", style = androidx.compose.material3.MaterialTheme.typography.headlineLarge, color = AppColors.text)
                Spacer(Modifier.height(5.dp))
                Text(
                    when {
                        cloud -> "把 6 位口令发给朋友，不在同一个网络也能听到同一秒。"
                        gateChecking -> "正在确认房间服务器是否可用…"
                        !serverReady -> "服务器暂时连不上，先去设置填写可用地址。"
                        else -> "开个房间，把地址和口令发给朋友，大家就同步到同一首歌。"
                    },
                    color = AppColors.textDim,
                    fontSize = 13.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TagChip("自建服务器", selected = !cloud) { app.usePartyMode(PartyMode.SERVER) }
                TagChip("Firebase", selected = cloud) { app.usePartyMode(PartyMode.FIREBASE) }
            }
        }
        Spacer(Modifier.height(18.dp))

        if (cloud && !app.firebaseConfigured) {
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(AppColors.warning))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "还没有配置 Firebase。填入自己项目的 Web API Key 与 Database URL 后，云端房间才能使用。",
                        color = AppColors.textDim,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(10.dp))
                    GhostPill("去设置", { app.openPartyServerSettings() })
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (party.error != null) {
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(AppColors.danger))
                    Spacer(Modifier.width(10.dp))
                    Text(party.error, color = AppColors.danger, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (!cloud) {
            ServerGateCard(
                url = app.config.serverUrl,
                checking = gateChecking,
                error = serverError,
                onRetry = { probeKey += 1 },
                onOpenSettings = { app.openPartyServerSettings() },
            )
            Spacer(Modifier.height(14.dp))
        }

        // 只有探测通过（或 Firebase 模式）才露出创建 / 加入房间，避免连不上时让人白填口令。
        AnimatedVisibility(
            visible = roomsVisible,
            enter = fadeIn(tween(200)) + expandVertically(tween(260)),
            exit = fadeOut(tween(160)) + shrinkVertically(tween(220)),
        ) {
            Column {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    maxItemsInEachRow = if (compact) 1 else 2,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    GlassSurface(Modifier.weight(1f), shape = RoundedCornerShape(24.dp)) {
                        Column(Modifier.padding(22.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.accent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        if (cloud) Icons.Rounded.Cloud else Icons.Rounded.Wifi,
                                        null,
                                        tint = AppColors.accent,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        if (cloud) "创建 Firebase 房间" else "创建房间",
                                        color = AppColors.text,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        if (cloud) "异地好友只需口令" else "朋友只要 6 位口令",
                                        color = AppColors.textFaint,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            Spacer(Modifier.height(22.dp))
                            PartyField("房间口令", hostCode, "6 位数字", { hostCode = it.filter { c -> c.isDigit() }.take(6) })
                            Spacer(Modifier.height(14.dp))
                            PartyField("你的昵称", nickname, "听友", { nickname = it.take(20) })
                            Spacer(Modifier.height(22.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PrimaryPill(
                                    if (cloud) "创建 Firebase 房间" else "创建房间",
                                    {
                                        app.hostRoom(app.config.roomPort, nickname, hostCode)
                                    },
                                )
                                Spacer(Modifier.width(10.dp))
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(AppColors.hover)
                                        .clickable { hostCode = app.generateRoomCode() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Refresh, "换一个口令", tint = AppColors.textDim, modifier = Modifier.size(16.dp))
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(
                                if (cloud) {
                                    "房间状态保存在 Firebase Realtime Database。每位成员用自己的账号取流，音频不会经过云端。"
                                } else {
                                    "房间开在 ${app.config.serverUrl}。服务器只转发歌单和进度，每位成员用自己的账号取流。"
                                },
                                color = AppColors.textFaint,
                                fontSize = 11.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }

                    GlassSurface(Modifier.weight(1f), shape = RoundedCornerShape(24.dp)) {
                        Column(Modifier.padding(22.dp)) {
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
                                    Text(
                                        if (cloud) "加入 Firebase 房间" else "加入房间",
                                        color = AppColors.text,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "输入房主分享的 6 位口令",
                                        color = AppColors.textFaint,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                            Spacer(Modifier.height(22.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                PartyField("房间口令", joinCode, "6 位数字", { joinCode = it.filter { c -> c.isDigit() }.take(6) }, Modifier.weight(1f))
                                PartyField("你的昵称", nickname, "听友", { nickname = it.take(20) }, Modifier.weight(1.4f))
                            }
                            Spacer(Modifier.height(22.dp))
                            PrimaryPill(
                                if (cloud) "加入 Firebase 房间" else "加入房间",
                                { app.joinRoom("", nickname, joinCode) },
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                if (cloud) {
                                    "不需要同一个服务器，也不需要公网 IP；同一账号在多台设备登录后，各自取流、同步进度。"
                                } else {
                                    "两台电脑连到同一个服务器就行，不用在同一个网络，也不用公网 IP。"
                                },
                                color = AppColors.textFaint,
                                fontSize = 11.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("原理", color = AppColors.accentSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(14.dp))
                        Text(
                            if (cloud) {
                                "Firebase 只保存歌曲元数据、播放位置和聊天；每个人用自己的网易云 / QQ 账号取流，不共享 Cookie 与音频。"
                            } else {
                                "服务器只转发「第几首、第几秒」这类状态；每个人用自己的账号取流，音频和登录信息都不经过服务器。"
                            },
                            color = AppColors.textDim,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            // 一定要给权重：不给的话这一行会按文字宽度撑开，卡片被窗口右边缘切掉
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerGateCard(
    url: String,
    checking: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val ready = !checking && error == null
    val tint = when {
        checking -> AppColors.accent
        ready -> AppColors.success
        else -> AppColors.danger
    }
    val shownUrl = url.trim().ifBlank { "（还没填地址）" }

    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(tint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = AppColors.accent,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            if (ready) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            null,
                            tint = tint,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            checking -> "正在检测服务器…"
                            ready -> "服务器可用"
                            else -> "服务器暂时连不上"
                        },
                        color = if (checking) AppColors.text else tint,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        when {
                            checking -> "正在连接 $shownUrl，最多等 6 秒。"
                            ready -> "$shownUrl 连接正常，可以创建或加入房间了。"
                            else -> "${error ?: "连不上服务器"}\n" +
                                "当前地址：$shownUrl\n" +
                                "到「设置 → 一起听 → 房间服务器」填好地址，保存后再回来。"
                        },
                        color = AppColors.textDim,
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
            if (!checking && !ready) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrimaryPill("去设置", onOpenSettings, icon = Icons.Rounded.Settings)
                    GhostPill("重试", onRetry)
                }
            }
        }
    }
}

@Composable
private fun Room(app: AppState, party: PartyUiState) {
    val clipboard = LocalClipboardManager.current
    val snapshot = party.snapshot
    // 只订阅「队列 / 当前索引」的变化，不跟着每 200ms 的播放进度重组整张待播放队列。
    val queueAndIndex by remember(app.player) {
        app.player.state.map { it.queue to it.index }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.let { it.queue to it.index })
    val upcoming = remember(queueAndIndex) {
        val (queue, index) = queueAndIndex
        if (queue.isEmpty()) emptyList()
        else queue.drop((index + 1).coerceIn(0, queue.size))
    }
    val port = party.address.substringAfterLast(':', "25888")
    val cloud = party.mode == PartyMode.FIREBASE || app.activePartyMode == PartyMode.FIREBASE


    Column(Modifier.fillMaxSize().padding(horizontal = if (LocalIsCompact.current) 20.dp else 30.dp, vertical = 20.dp)) {
        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(22.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(AppColors.success))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (party.isHost) "你是房主" else "已加入房间",
                                color = AppColors.success,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(party.status, color = AppColors.textFaint, fontSize = 11.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text("一起听", color = AppColors.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "口令  ${party.roomCode}",
                                color = AppColors.accentSoft,
                                fontSize = 13.sp,
                                letterSpacing = 2.sp,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                    GhostPill("复制邀请", {
                        clipboard.setText(
                            AnnotatedString(
                                if (cloud) {
                                    "一起听云房间，口令：${party.roomCode}（打开「一起听 → 加入云房间」输入口令）"
                                } else {
                                    "一起听房间：${party.address}  口令：${party.roomCode}"
                                },
                            ),
                        )
                        app.toast("邀请已复制", ToastKind.SUCCESS)
                    })
                    Spacer(Modifier.width(8.dp))
                    GhostPill("离开", { app.leaveRoom() }, icon = Icons.Rounded.Logout)
                }
                Spacer(Modifier.height(14.dp))
                if (cloud) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("连接方式", color = AppColors.textFaint, fontSize = 11.sp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Firebase 云房间 · 异地同步",
                            color = AppColors.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.hover)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("无需 IP / 端口", color = AppColors.success, fontSize = 10.sp)
                    }
                } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("地址", color = AppColors.textFaint, fontSize = 11.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        party.address,
                        color = AppColors.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(AppColors.hover)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Rounded.ContentCopy,
                        "复制地址",
                        tint = AppColors.textDim,
                        modifier = Modifier
                            .size(22.dp)
                            .clickable {
                                clipboard.setText(AnnotatedString(party.address))
                                app.toast("地址已复制", ToastKind.SUCCESS)
                            }
                            .padding(3.dp),
                    )
                    if (party.isHost && !app.publicIp.isNullOrBlank()) {
                        Spacer(Modifier.width(14.dp))
                        Text("公网", color = AppColors.textFaint, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${app.publicIp}:$port",
                            color = AppColors.textDim,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(AppColors.hover)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("需端口转发", color = AppColors.warning, fontSize = 10.sp)
                    }
                }
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    party.members.forEach { member ->
                        Row(
                            Modifier
                                .padding(end = 8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.055f))
                                .border(1.dp, AppColors.hover, RoundedCornerShape(50))
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(22.dp)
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
                                Text(
                                    member.name.take(1),
                                    color = Color(0xFF1A0710),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.width(7.dp))
                            Text(member.name, color = AppColors.text, fontSize = 11.sp)
                            if (member.isHost) {
                                Spacer(Modifier.width(5.dp))
                                Text("房主", color = AppColors.accent, fontSize = 9.sp)
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (party.isHost) {
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            PermissionSwitch("允许成员控制播放", party.allowGuestControl) {
                                app.party.setAllowGuestControl(it)
                            }
                            PermissionSwitch("允许成员添加歌曲", party.allowGuestAddToQueue) {
                                app.party.setAllowGuestAddToQueue(it)
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "播放控制：${if (party.allowGuestControl) "已开放" else "仅房主"}",
                                color = if (party.allowGuestControl) AppColors.success else AppColors.warning,
                                fontSize = 11.sp,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "添加歌曲：${if (party.allowGuestAddToQueue) "已开放" else "仅房主"}",
                                color = if (party.allowGuestAddToQueue) AppColors.success else AppColors.warning,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CoverArt(snapshot?.track?.coverUrl.orEmpty(), Modifier.size(62.dp), corner = 14.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("正在同步", color = AppColors.textFaint, fontSize = 10.sp)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                snapshot?.track?.name ?: "还没有开始播放",
                                color = AppColors.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                snapshot?.track?.artists ?: "房主播放后会自动同步给所有人",
                                color = AppColors.textDim,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (snapshot?.track != null) {
                            GhostPill("打开播放页", { app.page = Page.Stage })
                        }
                    }
                }

                GlassSurface(Modifier.fillMaxWidth().weight(1f), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.fillMaxSize().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("待播放队列", color = AppColors.textDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(8.dp))
                            Text("${upcoming.size} 首", color = AppColors.textFaint, fontSize = 10.sp)
                            Spacer(Modifier.weight(1f))
                            if (party.isHost && upcoming.isNotEmpty()) {
                                GhostPill("清空", { app.player.clearQueue() })
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        when {
                            upcoming.isEmpty() -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                                Text(
                                    if (party.isHost) "接下来还没排歌" else "房主还没排下一首",
                                    color = AppColors.textDim,
                                    fontSize = 12.sp,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    if (party.isHost) "在歌单或搜索结果里点歌曲右边的「加入队列」，歌就会排到这里，一首接一首放完。"
                                    else "房主排好歌会自动同步过来；想听什么可以点歌，房主点了就能放。",
                                    color = AppColors.textFaint,
                                    fontSize = 11.sp,
                                    lineHeight = 17.sp,
                                )
                            }
                            else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                itemsIndexed(upcoming, key = { _, track -> track.key }) { index, track ->
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            (index + 1).toString().padStart(2, '0'),
                                            color = AppColors.textFaint,
                                            fontSize = 11.sp,
                                            modifier = Modifier.width(26.dp),
                                        )
                                        CoverArt(track.coverUrl, Modifier.size(34.dp), corner = 8.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(track.name, color = AppColors.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(track.artists, color = AppColors.textDim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(track.durationText, color = AppColors.textFaint, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp))
                                        if (party.isHost) {
                                            GhostPill("移除", { app.player.removeFromQueue(app.player.state.value.index + 1 + index) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            GlassSurface(Modifier.width(280.dp).fillMaxHeight(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxSize().padding(18.dp)) {
                    Text("同步说明", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    InfoLine("进度实时推送，断线自动回退轮询")
                    InfoLine("迟到加入会跳到当前进度")
                    InfoLine("每个人用自己的账号取流")
                    InfoLine("待播放队列只在变化时同步")
                    InfoLine("不共享 Cookie 与音频")
                    Spacer(Modifier.height(18.dp))
                    Text("遇到卡顿？", color = AppColors.textDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "让房主确认端口已放行，或使用同一个局域网 / 内网穿透地址。",
                        color = AppColors.textFaint,
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
    }
}



@Composable
private fun PermissionSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = AppColors.textDim, fontSize = 11.sp)
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF1A0710),
                checkedTrackColor = AppColors.accent,
                uncheckedThumbColor = AppColors.textDim,
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f),
            ),
        )
    }
}

@Composable
private fun InfoLine(text: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(4.dp).clip(CircleShape).background(AppColors.accent))
        Spacer(Modifier.width(8.dp))
        Text(text, color = AppColors.textDim, fontSize = 11.sp)
    }
}

@Composable
private fun PartyField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(label, color = AppColors.textFaint, fontSize = 10.sp)
        Spacer(Modifier.height(6.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AppColors.hover)
                .border(1.dp, AppColors.hover, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp),
            singleLine = true,
            textStyle = TextStyle(color = AppColors.text, fontSize = 13.sp),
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
