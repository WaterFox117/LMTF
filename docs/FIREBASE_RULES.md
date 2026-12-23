# Firebase 数据库规则（规则版本 3）

> 可直接粘贴的完整规则：[firebase-rules.json](firebase-rules.json)。
> 应用 1.6.0 里「设置 → Firebase 云房间 → 复制规则」给的是同一份内容
> （源码里用 `@@` 占位符代替 `$`，复制时会替换，避免 Kotlin 字符串插值）。

## 这版规则

- 对应应用版本 **1.6.0**（2026-12-23），规则版本 **3**。
- `rooms/$code` 的接管超时是 **400000ms**（约 6 分 40 秒）：房主每 5 秒写一次心跳，正常不会触发；
  房主进程崩溃且不再心跳时，其他成员可以接管房间。
- `queue` / `req.tracks` 上限 **400000 字符**。1.5.0 起队列只存
  `source|id|mediaId` 行格式（1000 首约 25KB），400k 足够。
- `state` / `req` 里的 `name / artists / cover / albumId` 校验保留，但 1.5.0
  **不再写这些字段**（`@EncodeDefault(NEVER)` 直接省略），只用于兼容旧客户端。
- 其余结构保持 DangoMusic 兼容：`rooms/$code`、`members/$uid`、`state`、`queue`、`req`、`clock/$uid`。

## 路径与权限

| 路径 | 读 | 写 | 内容 |
|---|---|---|---|
| `rooms/$code` | 已登录 | 建房 / 房主 / 房主失联接管 | `host`、`hostName`、`protocol`、`memberControl`、`addControl`、`createdAt` |
| `rooms/$code/members/$uid` | 已登录 | 本人（房主可清理） | `name`、`lastSeen`、预留 `failedTrack` |
| `rooms/$code/state` | 已登录 | 仅房主 | 当前曲身份（`source/nativeId/mediaId`）、`duration`、`pos`、`playing`、`at`、`queueRev` |
| `rooms/$code/queue` | 已登录 | 仅房主 | 队列身份行（`source|id|mediaId`，≤400k 字符） |
| `rooms/$code/req` | 已登录 | 成员 + `memberControl` 或 `addControl`（房主可删） | 一次控制 / 加歌请求；`by` 必须等于写入者；`tracks` 是队列身份行 |
| `clock/$uid` | 仅本人 | 仅本人 | 服务器时间戳，用于对时 |

规则语义补充：

- `.read` / `.write` 向下继承：`rooms/$code` 的读权限让整个房间（包括 `queue`、`req`）可读。
- `$other: false` 表示只允许列出的字段；多写一个字段整笔写入会被拒绝（401）。
- 1.5.0 的 `state` / `req` 会省略展示字段，不违反 `$other` / 各字段校验。

## 部署

1. Firebase 控制台 → **Authentication → Sign-in method → Anonymous** 启用；
2. **Realtime Database → 规则**，用 `firebase-rules.json` 整段替换并发布；
3. 应用设置里填入 Database URL 和 Web API Key；
4. **如果填了 `relayUrl`，请求会走中转站**，规则和额度由中转站控制；要使用自己的规则请清空 `relayUrl` 直连。

## 安全与限制

- `rooms/$code` 对所有已登录用户可读，房间口令是唯一门槛。口令是 4–8 位数字，
  知道口令的人可以把自己写进 `members`，并在 `memberControl=true` 时控制播放、在 `addControl=true` 时申请加歌；不要公开到不可信的地方。
- 房主 400 秒无心跳后可被接管；离开房间会删除整个 `rooms/$code`。
- 规则里没有 `chats` 节点：应用尝试写聊天会被拒，聊天只在本机显示。
- 1.5.0 与旧版本混用：旧客户端收到新消息时歌名/封面为空（只按 ID 播放），
  新客户端能解码旧消息（完整 Track JSON 仍兼容）。两台设备建议都升级到 1.5.0。
- 队列节点仍会被每 5 秒的整房读取带下来；普通点歌后只有 1 首（约 20B），
  “播放全部”的大歌单会大一些，后续可把轮询拆成只读 `members` + `memberControl`。

## 变更记录

- **v3 · 2026-12-23（应用 1.6.0）**：新增 `addControl`，把「允许成员添加歌曲」从
  `memberControl` 里拆成独立开关；`req` 写入只要任一权限为真，具体操作由房主端校验。
- **v2 · 2026-12-01（应用 1.5.0）**：接管 400000ms；`queue` / `tracks` 上限 400000；
  兼容只传歌曲身份的新同步协议。
- **v1 · 2026-11-30**：在 DangoMusic 规则基础上加入 `queue` 节点与 `state.queueRev`。
