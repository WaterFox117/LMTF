package app.listentogether.plugin.interact

import app.listentogether.core.party.PartyInteractionEvent
import app.listentogether.core.party.RoomInteractionAction
import app.listentogether.core.plugin.LmtfPlugin
import app.listentogether.core.plugin.PluginContext
import app.listentogether.core.plugin.RoomInteractionPlugin

/**
 * 房间互动插件的客户端一半。
 *
 * 注册后，右键自己的房间成员胶囊会展开二级互动菜单，向整个房间触发互动特效：
 * - 送爱心 ❤️
 * - 点赞 👍
 * - 泼墨水
 */
class RoomInteractClientPlugin : LmtfPlugin {
    override val id: String = "lmtf.room-interact"
    override val name: String = "房间互动"
    override val version: String = "1.0.0"
    override val description: String =
        "右键自己的房间胶囊展开互动菜单，向整个房间触发送爱心、点赞与泼墨水特效。"

    override fun onLoad(context: PluginContext) {
        context.log("启用房间互动插件")
        context.registerRoomInteraction(RoomInteractClient())
    }
}

private class RoomInteractClient : RoomInteractionPlugin {
    override val title: String = "房间互动"

    override fun actions(): List<RoomInteractionAction> = listOf(
        RoomInteractionAction(
            id = "heart",
            label = "送爱心",
            emoji = "❤️",
            description = "向房间撒出一串飘浮爱心",
        ),
        RoomInteractionAction(
            id = "like",
            label = "点赞",
            emoji = "👍",
            description = "给房间送上星光点赞",
        ),
        RoomInteractionAction(
            id = "ink",
            label = "泼墨水",
            emoji = "🖋️",
            description = "朝房间泼出一滩水墨",
        ),
    )

    override fun formatNotice(event: PartyInteractionEvent, myId: String): String {
        val fromMe = event.fromId.isNotBlank() && event.fromId == myId
        val fromLabel = if (fromMe) "你" else event.fromName.ifBlank { "听友" }
        return when (event.actionId) {
            "heart" -> "$fromLabel 向房间撒了一把爱心 ❤️"
            "like" -> "$fromLabel 给房间点了个赞 👍"
            "ink" -> "$fromLabel 向房间泼了一滩墨水！"
            else -> event.text.ifBlank { "$fromLabel 在房间触发了一次互动" }
        }
    }
}
