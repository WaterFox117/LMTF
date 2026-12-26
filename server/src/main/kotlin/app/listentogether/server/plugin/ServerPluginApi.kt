package app.listentogether.server.plugin

/**
 * 服务端插件入口（房间服务 v1）。
 *
 * 插件 jar 放到服务端启动目录的 `plugins/` 下，实现 [ServerPlugin]，并在
 * `META-INF/services/app.listentogether.server.plugin.ServerPlugin` 里写上实现类全名。
 * 加载失败只记日志，不影响服务和其它插件。
 */
interface ServerPlugin {
    /** 全局唯一，建议 `作者.插件名`，也用作 `plugins/data/` 下的目录名。 */
    val id: String
    val name: String
    val version: String
    val description: String get() = ""

    /** 服务端启动时调用一次；抛异常会被记录并停用该插件。 */
    fun onLoad(context: ServerPluginContext)
}

/** 宿主提供给服务端插件的能力。 */
interface ServerPluginContext {
    val serverVersion: String

    /** 插件自己的数据目录，已创建。 */
    val dataDir: String

    fun log(message: String)

    /**
     * 注册房间聊天扩展。一个服务端只启用第一个注册的聊天处理器；后注册的会被忽略并记日志。
     * 同一个插件 jar 的客户端部分用 `PluginContext.registerRoomChat` 注册聊天面板。
     */
    fun registerRoomChat(handler: RoomChatHandler)
}

/**
 * 房间聊天处理器（服务端）。
 *
 * - 宿主把客户端发来的 `chat` 消息整理成 [RoomChatEvent]，交给 [onChat]；
 * - [onChat] 返回的消息按顺序广播给全房间（包括发送者）；返回 null 或空列表表示丢弃；
 *   返回里可以追加 `system = true` 的系统 / 机器人消息；
 * - 新成员握手后先发 [history]（只发给该成员），再广播 [onJoin] 的返回值；
 * - 成员离开时把 [onLeave] 的返回值广播给仍在房间里的成员。
 *
 * 回调在房间协程里同步调用，**不要做阻塞 IO**；需要共享状态时自己做线程安全保护。
 * 插件抛出的异常会被宿主记日志：onChat 回退为转发原消息，其它回调按空列表处理。
 */
interface RoomChatHandler {
    /** 处理一条成员消息；返回 null / 空列表表示这条消息不广播。 */
    fun onChat(event: RoomChatEvent): List<RoomChatMessage>?

    /** 新成员进房时要补发给他的历史消息（按时间顺序，最多取最近 200 条）。 */
    fun history(room: RoomInfo, member: RoomMember): List<RoomChatMessage> = emptyList()

    /** 成员进房后要广播给全房间的消息（例如“XX 加入了房间”）。 */
    fun onJoin(room: RoomInfo, member: RoomMember): List<RoomChatMessage> = emptyList()

    /** 成员离开后要广播给剩余成员的消息。 */
    fun onLeave(room: RoomInfo, member: RoomMember): List<RoomChatMessage> = emptyList()

    /** 房间关闭 / 被服务端删除时调用（例如临时私人房间房主离开、Web 控制台删除房间）。 */
    fun onRoomClosed(room: RoomInfo) {}
}

/** 给只关心 onChat 的插件用的空实现（Kotlin / Java 都可以继承）。 */
open class RoomChatHandlerAdapter : RoomChatHandler {
    override fun onChat(event: RoomChatEvent): List<RoomChatMessage>? = listOf(event.message)
    override fun history(room: RoomInfo, member: RoomMember): List<RoomChatMessage> = emptyList()
    override fun onJoin(room: RoomInfo, member: RoomMember): List<RoomChatMessage> = emptyList()
    override fun onLeave(room: RoomInfo, member: RoomMember): List<RoomChatMessage> = emptyList()
    override fun onRoomClosed(room: RoomInfo) {}
}

/** 房间信息快照；插件只读。 */
data class RoomInfo @JvmOverloads constructor(
    val code: String,
    val name: String = "",
    val isPublic: Boolean = false,
    val isPersistent: Boolean = false,
    val requiresTotp: Boolean = false,
    val memberCount: Int = 0,
)

/** 成员信息快照；`id` 和房间 WebSocket 的 uid 一致。 */
data class RoomMember @JvmOverloads constructor(
    val id: String,
    val name: String = "",
    val isHost: Boolean = false,
)

/**
 * 一条聊天消息。`id` / `at` 留空时宿主补齐；`system = true` 的消息在客户端显示为系统提示。
 * 和客户端 `PartyChatMessage` 对应，`fromId` 用来判断是不是自己发的。
 */
data class RoomChatMessage @JvmOverloads constructor(
    val id: String = "",
    val fromId: String = "",
    val from: String = "",
    val text: String = "",
    val at: Long = 0L,
    val system: Boolean = false,
)

/** 一条待处理的聊天事件。`message` 已经过宿主的基本裁剪（去掉首尾空白、最多 500 字）。 */
data class RoomChatEvent(
    val room: RoomInfo,
    val sender: RoomMember,
    val message: RoomChatMessage,
)

/** 供日志 / 控制台展示的已加载插件信息。 */
data class ServerPluginInfo(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
)
