package app.listentogether.ui.pages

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
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Wifi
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
                    if (cloud) {
                        "同一个账号可以在多处登录；只凭 6 位口令，靠 Firebase 同步到同一秒。"
                    } else {
                        "房主开一个房间，好友输入地址和口令，就能同步到同一首歌、同一秒。"
                    },
                    color = AppColors.textDim,
                    fontSize = 13.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TagChip("局域网", selected = !cloud) { app.usePartyMode(PartyMode.LOCAL) }
                TagChip("Firebase 云端", selected = cloud) { app.usePartyMode(PartyMode.FIREBASE) }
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
                    GhostPill("去设置", { app.page = Page.Settings })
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
                                if (cloud) "创建云房间" else "创建房间",
                                color = AppColors.text,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (cloud) "异地好友只需口令" else "让好友连到你的电脑",
                                color = AppColors.textFaint,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    PartyField("房间口令", hostCode, "6 位数字", { hostCode = it.filter { c -> c.isDigit() }.take(6) })
                    Spacer(Modifier.height(14.dp))
                    if (cloud) {
                        PartyField("你的昵称", nickname, "听友", { nickname = it.take(20) })
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PartyField("端口", hostPort, "25888", { hostPort = it.filter { c -> c.isDigit() }.take(5) }, Modifier.weight(1f))
                            PartyField("你的昵称", nickname, "听友", { nickname = it.take(20) }, Modifier.weight(1.4f))
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PrimaryPill(
                            if (cloud) "创建云房间" else "创建房间",
                            {
                                val port = hostPort.toIntOrNull() ?: 25888
                                app.hostRoom(port, nickname, hostCode)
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
                            "需要公网联机时，在路由器把端口转发到这台电脑；也可以使用内网穿透工具。"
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
                                if (cloud) "加入云房间" else "加入房间",
                                color = AppColors.text,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (cloud) "输入房主分享的 6 位口令" else "输入房主分享的地址",
                                color = AppColors.textFaint,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    if (!cloud) {
                        PartyField("房主地址", joinAddress, "192.168.1.8:25888", { joinAddress = it.trim() })
                        Spacer(Modifier.height(14.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PartyField("房间口令", joinCode, "6 位数字", { joinCode = it.filter { c -> c.isDigit() }.take(6) }, Modifier.weight(1f))
                        PartyField("你的昵称", nickname, "听友", { nickname = it.take(20) }, Modifier.weight(1.4f))
                    }
                    Spacer(Modifier.height(22.dp))
                    PrimaryPill(
                        if (cloud) "加入云房间" else "加入房间",
                        { app.joinRoom(if (cloud) "" else joinAddress, nickname, joinCode) },
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        if (cloud) {
                            "不需要同一个服务器，也不需要公网 IP；同一账号在多台设备登录后，各自取流、同步进度。"
                        } else {
                            "房主在房间页可以看到自己的局域网地址和公网地址，复制给好友即可。"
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
                        "只同步歌曲信息和播放进度，每个人用自己的账号取流；音频不会经过房主，也不会共享登录信息。"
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

@Composable
private fun Room(app: AppState, party: PartyUiState) {
    val clipboard = LocalClipboardManager.current
    val snapshot = party.snapshot
    val playerState by app.player.state.collectAsState()
    val upcoming = remember(playerState.queue, playerState.index) {
        if (playerState.queue.isEmpty()) emptyList()
        else playerState.queue.drop((playerState.index + 1).coerceIn(0, playerState.queue.size))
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
                        Text("允许成员控制播放", color = AppColors.textDim, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = party.allowGuestControl,
                            onCheckedChange = { app.party.setAllowGuestControl(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF1A0710),
                                checkedTrackColor = AppColors.accent,
                                uncheckedThumbColor = AppColors.textDim,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.12f),
                            ),
                        )
                    } else {
                        Text(
                            if (party.allowGuestControl) "房主已开放控制" else "仅房主可控制播放",
                            color = if (party.allowGuestControl) AppColors.success else AppColors.warning,
                            fontSize = 11.sp,
                        )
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
                                    if (party.isHost) "队列还是空的" else "房主还没有添加待播放歌曲",
                                    color = AppColors.textDim,
                                    fontSize = 12.sp,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    if (party.isHost) "在歌单 / 搜索结果里点歌曲右侧的「加入队列」按钮，就会排到这里；只有房主能添加。"
                                    else "房主添加后会自动同步过来，你也可以点歌让房主播放。",
                                    color = AppColors.textFaint,
                                    fontSize = 11.sp,
                                    lineHeight = 17.sp,
                                )
                            }
                            else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                itemsIndexed(upcoming) { index, track ->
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
                                            GhostPill("移除", { app.player.removeFromQueue(playerState.index + 1 + index) })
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
