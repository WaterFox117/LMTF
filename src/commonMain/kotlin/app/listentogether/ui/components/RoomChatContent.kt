package app.listentogether.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.Log
import app.listentogether.core.party.PartyChatMessage
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors

/**
 * 房间聊天卡片的内容区（外层 GlassSurface 和标题栏由 PartyPage 提供）。
 *
 * 只有客户端注册了 `RoomChatPlugin` 时，房间主卡片区才会出现「聊天」这张卡；
 * 消息收发仍由宿主的 PartyService 负责，插件只决定文案、快捷短语和消息处理。
 */
@Composable
fun RoomChatContent(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val plugin = app.plugins.roomChat ?: return
    val party by app.party.state.collectAsState()

    val placeholder = remember(plugin) { runCatching { plugin.placeholder }.getOrDefault("说点什么…") }
    val maxLength = remember(plugin) {
        runCatching { plugin.maxLength }.getOrDefault(500).coerceIn(1, 500)
    }
    val quickReplies = remember(plugin) {
        runCatching { plugin.quickReplies() }
            .getOrDefault(emptyList())
            .filter { it.isNotBlank() }
            .take(8)
    }
    val chats = party.chats
    val messages = remember(chats, plugin) {
        chats.mapNotNull { message ->
            runCatching { plugin.onMessage(message) }.getOrElse { error ->
                Log.e("room chat plugin onMessage 失败", error)
                message
            }
        }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
    }

    val send: (String) -> Unit = { raw ->
        val clean = raw.trim()
        if (clean.isNotEmpty()) {
            val processed = runCatching { plugin.beforeSend(clean) }.getOrElse { error ->
                Log.e("room chat plugin beforeSend 失败", error)
                clean
            }
            val text = processed?.trim().orEmpty().take(maxLength)
            if (text.isNotEmpty()) {
                app.party.sendChat(text)
                app.roomChatDraft = ""
            }
        }
    }

    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty()) {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("还没有人说话", color = AppColors.textDim, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "打个招呼吧，房间里的人都会看到。",
                        color = AppColors.textFaint,
                        fontSize = 11.sp,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(messages) { message ->
                        val mine = !message.system && (
                            (message.fromId.isNotBlank() && message.fromId == party.myId) ||
                                (message.fromId.isBlank() && message.from.isNotBlank() && message.from == party.myName)
                            )
                        ChatBubble(message = message, mine = mine)
                    }
                }
            }
        }
        if (quickReplies.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                quickReplies.forEach { reply ->
                    GhostPill(reply, { send(reply) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                value = app.roomChatDraft,
                onValueChange = { app.roomChatDraft = it.take(maxLength) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp, max = 96.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AppColors.hover)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown &&
                            event.key == Key.Enter &&
                            !event.isShiftPressed
                        ) {
                            send(app.roomChatDraft)
                            true
                        } else {
                            false
                        }
                    },
                textStyle = TextStyle(color = AppColors.text, fontSize = 12.sp, lineHeight = 18.sp),
                cursorBrush = SolidColor(AppColors.accent),
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send(app.roomChatDraft) }),
                decorationBox = { innerTextField ->
                    Box {
                        if (app.roomChatDraft.isEmpty()) {
                            Text(placeholder, color = AppColors.textFaint, fontSize = 12.sp)
                        }
                        innerTextField()
                    }
                },
            )
            val canSend = app.roomChatDraft.isNotBlank()
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (canSend) AppColors.accent else AppColors.hover)
                    .clickable(enabled = canSend) { send(app.roomChatDraft) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Send,
                    "发送",
                    tint = if (canSend) Color(0xFF1A0710) else AppColors.textFaint,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ChatBubble(message: PartyChatMessage, mine: Boolean) {
    if (message.system) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                message.text,
                color = AppColors.textFaint,
                fontSize = 10.sp,
                lineHeight = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.hover.copy(alpha = 0.7f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        return
    }
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        Text(
            if (mine) "我" else message.from.ifBlank { "听友" },
            color = AppColors.textFaint,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (mine) AppColors.accent.copy(alpha = 0.18f) else AppColors.hover)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                message.text,
                color = AppColors.text,
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )
        }
    }
}
