package app.listentogether.ui.pages

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.AppState
import app.listentogether.core.ToastKind
import app.listentogether.core.party.PartyMember
import app.listentogether.core.party.PartyNoticeMode
import app.listentogether.core.party.PartyTab
import app.listentogether.core.party.PartyUiState
import app.listentogether.core.party.RoomCard
import app.listentogether.core.party.RoomInteractionAction
import app.listentogether.ui.LocalApp
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.components.GlassSurface
import app.listentogether.ui.components.PrimaryPill
import app.listentogether.ui.components.RoomCardOption
import app.listentogether.ui.components.RoomCardSwitcher
import app.listentogether.ui.components.RoomChatContent
import app.listentogether.ui.components.RoomHeaderActionPill
import app.listentogether.ui.components.RoomInteractionOverlay
import app.listentogether.ui.components.SyncImageCarousel
import app.listentogether.ui.components.TagChip
import app.listentogether.ui.components.interactionAccentColor
import app.listentogether.ui.components.interactionIcon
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
    var joinCode by remember { mutableStateOf("") }
    var joinTotp by remember { mutableStateOf("") }
    val compact = LocalIsCompact.current
    val publicTab = app.partyTab == PartyTab.PUBLIC

    // 进入页面先探一次服务器；不可用时把房间入口藏起来，只留「去设置」。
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
            .padding(
                start = if (compact) 20.dp else 30.dp,
                end = if (compact) 20.dp else 30.dp,
                top = 24.dp,
                bottom = if (compact) 24.dp else 0.dp,
            ),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("一起听", style = androidx.compose.material3.MaterialTheme.typography.headlineLarge, color = AppColors.text)
                Spacer(Modifier.height(5.dp))
                Text(
                    when {
                        gateChecking -> "正在确认房间服务器是否可用…"
                        !serverReady && app.config.serverUrl.isBlank() -> "还没有填写服务器地址"
                        !serverReady -> "服务器暂时连不上，请检查地址"
                        publicTab -> "填个昵称，直接进入服务器上的公共房间。"
                        else -> "开个房间，把地址和口令发给朋友，大家就同步到同一首歌。"
                    },
                    color = AppColors.textDim,
                    fontSize = 13.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TagChip("公共房间", selected = publicTab) { app.partyTab = PartyTab.PUBLIC }
                TagChip("私人房间", selected = !publicTab) { app.partyTab = PartyTab.PRIVATE }
            }
        }
        Spacer(Modifier.height(18.dp))

        ServerStatusLine(
            ready = serverReady,
            checking = gateChecking,
        )
        Spacer(Modifier.height(12.dp))

        if (!serverReady) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = if (compact) 0.dp else 116.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (gateChecking) {
                    Text("正在确认房间服务器是否可用…", color = AppColors.textDim, fontSize = 12.sp)
                } else {
                    ServerUnavailableState(
                        serverUrlBlank = app.config.serverUrl.isBlank(),
                        onOpenSettings = { app.openPartyServerSettings() },
                    )
                }
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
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

        // 只有探测通过才露出房间入口，避免连不上时让人白填昵称 / 口令。
        AnimatedVisibility(
            visible = serverReady,
            enter = fadeIn(tween(200)) + expandVertically(tween(260)),
            exit = fadeOut(tween(160)) + shrinkVertically(tween(220)),
        ) {
            if (publicTab) {
                PublicRoomCard(app, nickname, { nickname = it })
            } else {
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
                                        Icon(Icons.Rounded.Wifi, null, tint = AppColors.accent, modifier = Modifier.size(19.dp))
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            "创建房间",
                                            color = AppColors.text,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            "朋友只要 6 位口令",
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
                                    PrimaryPill("创建房间", { app.hostRoom(app.config.roomPort, nickname, hostCode) })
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
                                    "房间开在 ${app.config.serverUrl}。服务器只转发歌单和进度，每位成员用自己的账号取流。",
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
                                            "加入房间",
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
                                Spacer(Modifier.height(14.dp))
                                PartyField(
                                    "房主验证码（可选）",
                                    joinTotp,
                                    "6 位数字，留空以普通成员加入",
                                    { joinTotp = it.filter { c -> c.isDigit() }.take(6) },
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "只有绑定了房主验证器的常驻房间需要。填写手机上的 6 位验证码，验证通过后获得房主权限；留空就是普通成员。",
                                    color = AppColors.textFaint,
                                    fontSize = 10.sp,
                                    lineHeight = 16.sp,
                                )
                                Spacer(Modifier.height(18.dp))
                                PrimaryPill("加入房间", { app.joinRoom("", nickname, joinCode, joinTotp) })
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    "两台电脑连到同一个服务器就行，不用在同一个网络，也不用公网 IP。",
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
                                "服务器只转发「第几首、第几秒」这类状态；每个人用自己的账号取流，音频和登录信息都不经过服务器。",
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
            if (!compact) Spacer(Modifier.height(116.dp))
        }
    }
}
}

@Composable
private fun PublicRoomCard(app: AppState, nickname: String, onNickname: (String) -> Unit) {
    val compact = LocalIsCompact.current
    GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(if (compact) 20.dp else 26.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(AppColors.accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Public, null, tint = AppColors.accent, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "公共房间",
                        color = AppColors.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "不用口令，填一个昵称就能加入",
                        color = AppColors.textFaint,
                        fontSize = 11.sp,
                    )
                }
            }
            Spacer(Modifier.height(if (compact) 20.dp else 24.dp))
            if (compact) {
                PartyField("你的昵称", nickname, "听友", { onNickname(it.take(20)) })
                Spacer(Modifier.height(14.dp))
                PrimaryPill("进入公共房间", { app.joinPublicRoom(nickname) })
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    PartyField("你的昵称", nickname, "听友", { onNickname(it.take(20)) }, Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    PrimaryPill("进入公共房间", { app.joinPublicRoom(nickname) })
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "服务器启动时自动创建的常驻房间，所有连接到这台服务器的人共用它。进入后每个人仍用自己的账号取流，音频不经过服务器。",
                color = AppColors.textFaint,
                fontSize = 11.sp,
                lineHeight = 17.sp,
            )
        }
    }
}

@Composable
private fun ServerUnavailableState(
    serverUrlBlank: Boolean,
    onOpenSettings: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GlassSurface(Modifier.size(92.dp), shape = RoundedCornerShape(26.dp)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Wifi, null, tint = AppColors.textDim, modifier = Modifier.size(38.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            if (serverUrlBlank) "还没有填写服务器地址" else "房间服务器暂时不可用",
            color = AppColors.text,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (serverUrlBlank) {
                "请前往设置页面输入服务器地址，测试并保存。"
            } else {
                "服务器地址可能写错了，或者服务端还没启动。请检查地址和端口后重试。"
            },
            color = AppColors.textDim,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        PrimaryPill("去设置", onOpenSettings)
    }
}

@Composable
private fun ServerStatusLine(ready: Boolean, checking: Boolean) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (ready) AppColors.success else AppColors.textFaint),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                checking -> "正在检测房间服务器…"
                ready -> "房间服务器可用"
                else -> "房间服务器不可用"
            },
            color = if (ready) AppColors.textDim else AppColors.textFaint,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun Room(app: AppState, party: PartyUiState) {
    val clipboard = LocalClipboardManager.current
    // 只订阅「队列 / 当前实例 / 索引」的变化，不跟着每 200ms 的播放进度重组整张房间队列。
    val queueSnapshot by remember(app.player) {
        app.player.state.map { Triple(it.queue, it.currentItemId, it.index) }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.let { Triple(it.queue, it.currentItemId, it.index) })
    val (queue, currentItemId, currentIndex) = queueSnapshot
    val upcomingCount = remember(queue, currentIndex) {
        if (queue.isEmpty()) 0
        else if (currentIndex < 0) queue.size
        else (queue.size - currentIndex - 1).coerceAtLeast(0)
    }
    val port = party.address.substringAfterLast(':', "25888")
    val isPublic = party.isPublic
    val compact = LocalIsCompact.current
    val chatPlugin = app.plugins.roomChat
    val interactionPlugin = app.plugins.roomInteraction
    val interactionActions = remember(interactionPlugin) {
        interactionPlugin?.let { plugin ->
            runCatching { plugin.actions() }.getOrDefault(emptyList()).filter { it.id.isNotBlank() }.take(8)
        }.orEmpty()
    }
    val interactionTitle = remember(interactionPlugin) {
        interactionPlugin?.let { plugin -> runCatching { plugin.title }.getOrDefault("房间互动") } ?: "房间互动"
    }
    val chatTitle = remember(chatPlugin) {
        chatPlugin?.let { runCatching { it.title }.getOrDefault("聊天") } ?: "聊天"
    }
    val cardOptions = if (chatPlugin != null) {
        listOf(
            RoomCardOption(RoomCard.QUEUE, "房间队列"),
            RoomCardOption(RoomCard.CHAT, chatTitle),
        )
    } else {
        listOf(RoomCardOption(RoomCard.QUEUE, "房间队列"))
    }
    val currentCard = if (cardOptions.any { it.card == app.roomCard }) app.roomCard else RoomCard.QUEUE

    LaunchedEffect(chatPlugin == null) {
        if (chatPlugin == null && app.roomCard == RoomCard.CHAT) app.roomCard = RoomCard.QUEUE
    }

    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(
                start = if (compact) 20.dp else 30.dp,
                end = if (compact) 20.dp else 30.dp,
                top = 20.dp,
                bottom = if (compact) 20.dp else 116.dp,
            ),
    ) {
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
                            Text(if (isPublic) "公共房间" else "一起听", color = AppColors.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(12.dp))
                            Text(
                                if (isPublic) "无需口令" else "口令  ${party.roomCode}",
                                color = AppColors.accentSoft,
                                fontSize = 13.sp,
                                letterSpacing = if (isPublic) 1.sp else 2.sp,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                    GhostPill("复制邀请", {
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
                    })
                    Spacer(Modifier.width(8.dp))
                    GhostPill("离开", { app.leaveRoom() }, icon = Icons.Rounded.Logout)
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isPublic) "服务器" else "地址", color = AppColors.textFaint, fontSize = 11.sp)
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
                    if (!isPublic && party.isHost && !app.publicIp.isNullOrBlank()) {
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
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        party.members.forEach { member ->
                            val isMe = member.id == party.myId
                            MemberPill(
                                member = member,
                                avatarUrl = if (isMe) app.currentAvatarUrl else "",
                                menuTitle = interactionTitle,
                                actions = if (isMe) interactionActions else emptyList(),
                                onInteract = { action -> app.party.sendRoomInteraction(action.id) },
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    if (party.isHost) {
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PermissionSwitch("允许成员控制播放", party.allowGuestControl) {
                                app.party.setAllowGuestControl(it)
                            }
                            PermissionSwitch("允许成员添加歌曲", party.allowGuestAddToQueue) {
                                app.party.setAllowGuestAddToQueue(it)
                            }
                            PermissionSwitch("允许成员直接点播", party.allowGuestPlayNow) {
                                app.party.setAllowGuestPlayNow(it)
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
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "直接点播：${if (party.allowGuestPlayNow) "已开放" else "仅房主"}",
                                color = if (party.allowGuestPlayNow) AppColors.success else AppColors.warning,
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
                GlassSurface(Modifier.fillMaxWidth().weight(1f), shape = RoundedCornerShape(20.dp)) {
                    if (currentCard == RoomCard.CHAT && chatPlugin != null) {
                        Column(Modifier.fillMaxSize().padding(16.dp)) {
                            RoomCardHeader(
                                title = chatTitle,
                                subtitle = if (party.chats.isEmpty()) "" else "${party.chats.size} 条",
                                options = cardOptions,
                                current = currentCard,
                                onSelect = { app.roomCard = it },
                                compact = compact,
                                trailing = if (party.chats.isNotEmpty()) {
                                    { RoomHeaderActionPill("清空", { app.party.clearChatHistory() }, compact = compact) }
                                } else {
                                    null
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                            RoomChatContent(Modifier.weight(1f).fillMaxWidth())
                        }
                    } else {
                        Column(Modifier.fillMaxSize().padding(16.dp)) {
                            RoomCardHeader(
                                title = "房间队列",
                                subtitle = if (queue.isEmpty()) "0 首" else "共 ${queue.size} 首 · 待播 $upcomingCount 首",
                                options = cardOptions,
                                current = currentCard,
                                onSelect = { app.roomCard = it },
                                compact = compact,
                                trailing = if (party.isHost && queue.isNotEmpty()) {
                                    {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (upcomingCount > 0) {
                                                RoomHeaderActionPill("清空待播", { app.player.clearQueue(upcomingOnly = true) }, compact = compact)
                                            }
                                            RoomHeaderActionPill("清空", { app.player.clearQueue(upcomingOnly = false) }, compact = compact)
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                            Spacer(Modifier.height(10.dp))
                            when {
                                queue.isEmpty() -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                                    Text(
                                        if (party.isHost) "房间队列里还没有歌" else "房间里还没排歌",
                                        color = AppColors.textDim,
                                        fontSize = 12.sp,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        when {
                                            party.isHost -> "在歌单或搜索结果里点歌，或用歌单的「播放全部」，歌就会排到这里。同一首歌也可以重复点播。"
                                            party.allowGuestPlayNow && party.allowGuestAddToQueue -> "直接点击搜索或歌单里的歌曲即可插播（不清空队列），点右侧按钮可追加到队尾。"
                                            party.allowGuestPlayNow -> "直接点击搜索或歌单里的歌曲即可插播（不清空队列），同一首歌也可以重复点播。"
                                            party.allowGuestAddToQueue -> "直接点击搜索或歌单里的歌曲即可加入待播队尾，同一首歌也可以重复点播。"
                                            else -> "等待房主排歌，或等房主开放成员点歌权限。"
                                        },
                                        color = AppColors.textFaint,
                                        fontSize = 11.sp,
                                        lineHeight = 17.sp,
                                    )
                                }
                                else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (isCurrent) AppColors.accent.copy(alpha = 0.10f) else Color.Transparent)
                                                .clickable { app.player.playQueueItem(item.itemId) }
                                                .padding(horizontal = 6.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                if (isCurrent) "▸" else (index + 1).toString().padStart(2, '0'),
                                                color = if (isCurrent) AppColors.accent else AppColors.textFaint,
                                                fontSize = 11.sp,
                                                modifier = Modifier.width(26.dp),
                                            )
                                            CoverArt(track.coverUrl, Modifier.size(34.dp), corner = 8.dp, thumbnail = true)
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    track.name.ifBlank { "正在加载歌曲信息…" },
                                                    color = if (isCurrent) AppColors.accentSoft else AppColors.text,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (subtitle.isNotBlank()) {
                                                    Text(subtitle, color = AppColors.textDim, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            Text(track.durationText, color = AppColors.textFaint, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 8.dp))
                                            if (canRemove) {
                                                GhostPill("移除", { app.player.removeQueueItem(item.itemId) })
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            GlassSurface(Modifier.width(280.dp).fillMaxHeight(), shape = RoundedCornerShape(20.dp)) {
                val notice = party.notice
                if (notice.mode == PartyNoticeMode.IMAGES && notice.images.isNotEmpty()) {
                    SyncImageCarousel(
                        images = notice.images,
                        onNeedImage = { app.ensureNoticeImage(it) },
                        modifier = Modifier.fillMaxSize(),
                        corner = 20.dp,
                    )
                } else {
                    val noticeText = notice.text.trim()
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(18.dp),
                    ) {
                        Text("公告", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            noticeText.ifEmpty { "服主还没有发布公告" },
                            color = if (noticeText.isEmpty()) AppColors.textFaint else AppColors.textDim,
                            fontSize = 12.sp,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }
        }
    }
    if (interactionPlugin != null) {
        RoomInteractionOverlay(
            events = party.interactions,
            myId = party.myId,
            plugin = interactionPlugin,
            modifier = Modifier.fillMaxSize(),
        )
    }
    }
}

@Composable
private fun MemberPill(
    member: PartyMember,
    avatarUrl: String,
    menuTitle: String,
    actions: List<RoomInteractionAction>,
    onInteract: (RoomInteractionAction) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val canInteract = actions.isNotEmpty()
    val pillShape = RoundedCornerShape(50)
    val pillBg = when {
        menuOpen -> AppColors.accent.copy(alpha = if (AppColors.isLight) 0.10f else 0.18f)
        hovered && canInteract -> if (AppColors.isLight) AppColors.surface else AppColors.surfaceHigh
        AppColors.isLight -> AppColors.surface.copy(alpha = 0.86f)
        else -> Color.White.copy(alpha = 0.055f)
    }
    val pillBorder = when {
        menuOpen -> AppColors.accent.copy(alpha = 0.45f)
        hovered && canInteract -> AppColors.accent.copy(alpha = 0.28f)
        AppColors.isLight -> AppColors.panelBorder
        else -> AppColors.hover
    }

    Box {
        Row(
            Modifier
                .clip(pillShape)
                .background(pillBg)
                .border(1.dp, pillBorder, pillShape)
                .hoverable(interaction)
                .then(
                    if (canInteract) {
                        Modifier.pointerInput(member.id, actions) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                        menuOpen = true
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (avatarUrl.isNotBlank()) {
                CoverArt(avatarUrl, Modifier.size(22.dp), corner = 11.dp, showIcon = false, thumbnail = true)
            } else {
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
            }
            Spacer(Modifier.width(7.dp))
            Text(member.name, color = AppColors.text, fontSize = 11.sp)
            if (member.isHost) {
                Spacer(Modifier.width(5.dp))
                Text("房主", color = AppColors.accent, fontSize = 9.sp)
            }
        }

        if (canInteract) {
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                offset = DpOffset(0.dp, 6.dp),
                shape = RoundedCornerShape(16.dp),
                containerColor = AppColors.surface,
                tonalElevation = 0.dp,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, if (AppColors.isLight) AppColors.panelBorder else AppColors.border),
                modifier = Modifier.width(196.dp),
            ) {
                Column(
                    Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        menuTitle,
                        color = AppColors.textFaint,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    actions.forEach { action ->
                        val itemInteraction = remember(action.id) { MutableInteractionSource() }
                        val itemHovered by itemInteraction.collectIsHoveredAsState()
                        val tint = interactionAccentColor(action.id)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (itemHovered) {
                                        tint.copy(alpha = if (AppColors.isLight) 0.10f else 0.16f)
                                    } else {
                                        Color.Transparent
                                    },
                                )
                                .hoverable(itemInteraction)
                                .clickable {
                                    menuOpen = false
                                    onInteract(action)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(tint.copy(alpha = if (AppColors.isLight) 0.13f else 0.20f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    interactionIcon(action.id),
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    action.label,
                                    color = if (itemHovered) AppColors.text else AppColors.text.copy(alpha = 0.92f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (action.description.isNotBlank()) {
                                    Text(
                                        action.description,
                                        color = AppColors.textFaint,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}



@Composable
private fun RoomCardHeader(
    title: String,
    options: List<RoomCardOption>,
    current: RoomCard,
    onSelect: (RoomCard) -> Unit,
    compact: Boolean,
    subtitle: String = "",
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = AppColors.textDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(subtitle, color = AppColors.textFaint, fontSize = 10.sp)
        }
        Spacer(Modifier.weight(1f))
        if (trailing != null) {
            trailing()
            if (options.size > 1) Spacer(Modifier.width(8.dp))
        }
        if (options.size > 1) {
            RoomCardSwitcher(
                options = options,
                current = current,
                onSelect = onSelect,
                compact = compact,
            )
        }
    }
}

@Composable
private fun PermissionSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val knob by animateDpAsState(
        targetValue = if (checked) 17.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 900f),
        label = "permKnob",
    )
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null) { onChange(!checked) }
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            color = if (hovered) AppColors.text else AppColors.textDim,
            fontSize = 11.sp,
        )
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(width = 32.dp, height = 18.dp)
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
                ),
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
