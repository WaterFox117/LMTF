package app.listentogether.core.party

/**
 * 一起听的默认服务端地址：**所有平台共用同一个**。
 *
 * 桌面（Windows / Linux）和 Android 都读这一处，打包时不需要各自再配一遍。
 * 自己部署好服务端后，只改这里一行、重新出桌面包和 APK，所有客户端就都指向同一个房间服务器；
 * 用户也可以在「设置 → 房间服务器」里临时改成别的地址（比如公司内网的那台）。
 *
 * 服务器本身不区分平台：同一个进程里的所有房间对所有客户端可见，Windows 房主 + Android 成员
 * 可以进同一个房间。协议见 docs/SERVER.md。
 */
object PartyDefaults {
    /** `ws://` / `wss://` 都行；公网部署建议上 TLS 用 `wss://`。 */
    const val SERVER_URL: String = "ws://127.0.0.1:8848"

    /**
     * 服务端启动时创建的公共房间口令。客户端不展示也不让用户输入，
     * 仅作为 WebSocket 的 room 参数使用；必须和服务端 `ServerMain.kt` 里的常量一致。
     */
    const val PUBLIC_ROOM_CODE: String = "public"
}
