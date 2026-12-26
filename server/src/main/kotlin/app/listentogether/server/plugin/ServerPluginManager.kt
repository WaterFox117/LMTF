package app.listentogether.server.plugin

import org.slf4j.LoggerFactory

/**
 * 服务端插件注册表与房间聊天分发。
 *
 * 插件在启动时由 [ServerPluginLoader] 加载；聊天回调都在房间 WebSocket 协程里同步执行，
 * 宿主负责捕获插件异常并记日志，不让单个插件把聊天或房间连接带崩。
 */
class ServerPluginManager {

    private val logger = LoggerFactory.getLogger("LMTF-Server")
    private val lock = Any()
    private val loaded = mutableListOf<ServerPluginInfo>()
    private var chat: ChatRegistration? = null

    private data class ChatRegistration(val pluginId: String, val handler: RoomChatHandler)

    val plugins: List<ServerPluginInfo>
        get() = synchronized(lock) { loaded.toList() }

    val roomChat: RoomChatHandler?
        get() = synchronized(lock) { chat?.handler }

    val roomChatPluginId: String?
        get() = synchronized(lock) { chat?.pluginId }

    val hasRoomChat: Boolean
        get() = synchronized(lock) { chat != null }

    fun register(plugin: ServerPlugin, dataDir: String, serverVersion: String): Boolean {
        val pluginId = plugin.id
        synchronized(lock) {
            if (loaded.any { it.id == pluginId }) {
                logger.warn("server plugin 跳过重复 id={}", pluginId)
                return false
            }
        }
        val previousChat = synchronized(lock) { chat }
        val loadedOk = try {
            plugin.onLoad(Context(pluginId, serverVersion, dataDir))
            true
        } catch (error: Throwable) {
            logger.warn("server plugin 加载失败 id={}", pluginId, error)
            false
        }
        if (!loadedOk) {
            // onLoad 里已经注册了聊天扩展、然后又抛异常：把这次注册回滚，别留下半启用状态。
            synchronized(lock) {
                if (chat !== previousChat && chat?.pluginId == pluginId) chat = previousChat
            }
            return false
        }
        val info = ServerPluginInfo(
            id = pluginId,
            name = runCatching { plugin.name }.getOrDefault(pluginId),
            version = runCatching { plugin.version }.getOrDefault(""),
            description = runCatching { plugin.description }.getOrDefault(""),
        )
        synchronized(lock) { loaded += info }
        logger.info("server plugin 已加载 id={} name={} v={}", info.id, info.name, info.version)
        return true
    }

    /** 没有聊天插件时按原消息转发；插件抛异常时也回退为原消息，避免聊天整体失效。 */
    fun handleChat(event: RoomChatEvent): List<RoomChatMessage>? {
        val registration = synchronized(lock) { chat } ?: return listOf(event.message)
        return try {
            registration.handler.onChat(event)
        } catch (error: Throwable) {
            logger.warn("server plugin [{}] onChat 失败，回退为原消息", registration.pluginId, error)
            listOf(event.message)
        }
    }

    fun history(room: RoomInfo, member: RoomMember): List<RoomChatMessage> {
        val registration = synchronized(lock) { chat } ?: return emptyList()
        return try {
            registration.handler.history(room, member)
        } catch (error: Throwable) {
            logger.warn("server plugin [{}] history 失败", registration.pluginId, error)
            emptyList()
        }
    }

    fun onJoin(room: RoomInfo, member: RoomMember): List<RoomChatMessage> {
        val registration = synchronized(lock) { chat } ?: return emptyList()
        return try {
            registration.handler.onJoin(room, member)
        } catch (error: Throwable) {
            logger.warn("server plugin [{}] onJoin 失败", registration.pluginId, error)
            emptyList()
        }
    }

    fun onLeave(room: RoomInfo, member: RoomMember): List<RoomChatMessage> {
        val registration = synchronized(lock) { chat } ?: return emptyList()
        return try {
            registration.handler.onLeave(room, member)
        } catch (error: Throwable) {
            logger.warn("server plugin [{}] onLeave 失败", registration.pluginId, error)
            emptyList()
        }
    }

    fun onRoomClosed(room: RoomInfo) {
        val registration = synchronized(lock) { chat } ?: return
        try {
            registration.handler.onRoomClosed(room)
        } catch (error: Throwable) {
            logger.warn("server plugin [{}] onRoomClosed 失败", registration.pluginId, error)
        }
    }

    private inner class Context(
        private val pluginId: String,
        override val serverVersion: String,
        dataDirPath: String,
    ) : ServerPluginContext {
        override val dataDir: String = dataDirPath

        override fun log(message: String) {
            logger.info("[{}] {}", pluginId, message)
        }

        override fun registerRoomChat(handler: RoomChatHandler) {
            synchronized(lock) {
                val existing = chat
                if (existing != null) {
                    logger.warn("server plugin [{}] 房间聊天扩展已被 {} 占用，忽略", pluginId, existing.pluginId)
                    return
                }
                chat = ChatRegistration(pluginId, handler)
            }
            logger.info("server plugin [{}] 注册房间聊天", pluginId)
        }
    }
}
