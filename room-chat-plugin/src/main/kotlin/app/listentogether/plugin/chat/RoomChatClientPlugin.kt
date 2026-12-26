package app.listentogether.plugin.chat

import app.listentogether.core.party.PartyChatMessage
import app.listentogether.core.plugin.LmtfPlugin
import app.listentogether.core.plugin.PluginContext
import app.listentogether.core.plugin.RoomChatPlugin

/**
 * 房间聊天插件的客户端一半。
 *
 * 宿主只在注册了 [RoomChatPlugin] 时才在房间卡片区增加「聊天」卡；这里负责卡片文案和快捷短语，
 * 服务端那一半（同一个 jar 里的 [RoomChatServerPlugin]）负责历史记录、进房提示和命令。
 */
class RoomChatClientPlugin : LmtfPlugin {
    override val id: String = "lmtf.room-chat"
    override val name: String = "房间聊天"
    override val version: String = "1.0.0"
    override val description: String =
        "在房间里打开聊天面板，配合服务端插件提供历史记录、进房提示和 /roll 命令。"

    override fun onLoad(context: PluginContext) {
        context.log("启用房间聊天面板")
        context.registerRoomChat(RoomChatClient())
    }
}

private class RoomChatClient : RoomChatPlugin {
    override val title: String = "房间聊天"
    override val placeholder: String = "说点什么…"
    override val maxLength: Int = 500

    override fun quickReplies(): List<String> = listOf("好听", "求歌单", "/roll")

    override fun beforeSend(text: String): String? {
        val clean = text.trim().take(maxLength)
        return clean.ifEmpty { null }
    }

    override fun onMessage(message: PartyChatMessage): PartyChatMessage? = message
}
