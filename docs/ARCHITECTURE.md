# 架构说明

## 1. 总体分层

```
┌──────────────────────────────────────────────────────┐
│ UI (commonMain/ui)                                   │
│  Compose 页面 / 播放栏 / 歌词 / 房间 / 登录弹窗       │
└───────────────┬──────────────────────────────────────┘
                │ 读取 StateFlow / 调用方法
┌───────────────▼──────────────────────────────────────┐
│ AppState (commonMain/core)                           │
│  页面状态、搜索、歌单、账号、提示                        │
└───────┬───────────────────────┬──────────────────────┘
        │                       │
┌───────▼─────────┐     ┌───────▼──────────────────────┐
│ PlaybackController│     │ PartyService（接口）          │
│ 队列 / 歌词 / 同步 │     │ 桌面实现：TCP 房间服务         │
└───────┬─────────┘     └──────────────────────────────┘
        │
┌───────▼─────────────┐  ┌─────────────────────────────┐
│ MusicSource 接口     │  │ AudioEngine（接口）          │
│ 网易云 / QQ 实现     │  │ 桌面实现：JLayer + Java Sound│
└─────────────────────┘  └─────────────────────────────┘
```

`commonMain` 只依赖 Compose、Ktor、kotlinx 等跨平台库，不出现 `java.*`。平台差异通过 `expect` / 接口收敛：

| 接口 | 桌面实现 | Android 规划 |
|---|---|---|
| `AudioEngine` | JLayer + `SourceDataLine` | Media3 ExoPlayer |
| `Storage` | `%APPDATA%` / XDG 目录 + `java.nio` | `Context.filesDir` / DataStore |
| `ImageLoader` | Ktor + Skia `Image.makeFromEncoded` | Coil |
| `QrRenderer` | ZXing + Compose Canvas（不依赖 ImageIO） | ZXing Android Embedded |
| `Platform` | `System.currentTimeMillis` / `Desktop.browse` / 网卡枚举 | Android 对应 API |
| `PartyService` | TCP 房间 / Firebase REST 房间 | Firebase REST（可复用） |

## 2. 数据流：播放一首歌

1. UI 调 `AppState.player.playTrack(track, queue)`。
2. `PlaybackController` 更新 `PlayerState`（当前歌、队列、缓冲状态），并立即通知一起听房主端。
3. 并发请求歌词（`NeteaseApi.lyrics` / `QqApi.lyrics`），解析为 `Lyrics` 后更新状态。
4. 解析播放地址：
   - 网易云：登录 Cookie + `/api/song/enhance/player/url/v1`，按 `exhigh → higher → standard` 降级，只接受 MP3；
   - QQ：`music.vkey.GetVkey / UrlGetVkey`，请求 `M800` / `M500` MP3，解析 `purl` 后拼 CDN。
5. `DesktopAudioEngine` 把音频下载到缓存文件（带进度），用 JLayer 解码，写入 `SourceDataLine`。
6. 音频线程每 200ms 回调进度；结束回调触发下一首。

缓存文件位于 `<数据目录>/cache/audio/`，以 `源-ID.mp3` 命名；再次播放同一首歌不需要重新下载。

## 3. “一起听”协议

有两套 `PartyService` 实现，共用 `PartyUiState` / `PartySnapshot` / `PartyCommand` 模型：

### 3.1 局域网 TCP

房主在 `25888`（可配置）监听 TCP；每条消息是一行 JSON，结构由 `WireMessage` 定义。

| type | 方向 | 内容 |
|---|---|---|
| `hello` | 访客 → 房主 | 房间口令、昵称 |
| `welcome` | 房主 → 访客 | 成员列表、当前快照、聊天记录、是否允许控制 |
| `state` | 房主 → 所有访客 | 歌曲元数据、队列、位置、播放状态、房主时间戳 |
| `members` | 房主 → 所有访客 | 成员列表变化 |
| `chat` | 双向 | 聊天 |
| `command` | 访客 → 房主 | 点歌 / 暂停 / 跳转 / 上一首 / 下一首 |
| `allow` | 房主 → 所有访客 | 是否允许成员控制 |
| `ping` / `pong` | 双向 | 时钟校准，访客计算与房主的时间偏移 |
| `closed` | 房主 → 所有访客 | 房间关闭 |

同步策略：

- 快照里的 `positionMs` 带房主时间戳 `at`；访客用 ping/pong 估算时钟偏移，换算成“此刻应播放到的位置”。
- 访客收到新快照时：
  - 歌曲不同 → 加载新歌并 seek 到目标位置；
  - 歌曲相同 → 播放/暂停状态对齐；位置差超过 1.8 秒才 seek，避免频繁抖动；
- 房主每 4 秒广播一次按时间外推后的快照，迟到加入的人也能跳到当前进度。
- 访客的播放控制和加歌分别受房主两个开关限制；命令被拒绝时以系统聊天提示。

### 3.2 Firebase 云房间

`FirebasePartyService` 直接走 Realtime Database REST（参考 DangoMusic 的 Firebase 客户端），不依赖 Firebase SDK，因此 `commonMain` 和 Android 都能复用。数据布局：

```
rooms/{code}/
  host: uid              hostName: string
  memberControl: bool    addControl: bool    createdAt: ms
  members/{uid}: { name, lastSeen }
  state: { track, pos, playing, queue, at }
  chats/{pushId}: { from, text, at }
  req/{uid}: { id, by, byName, op, track, queue, pos, playing, at }
```

- **认证**：Identity Toolkit 匿名登录（`accounts:signUp`），拿到 idToken / refreshToken 并持久化到 `firebase_auth.json`；数据库请求带 `?auth=<idToken>`，过期前用 securetoken 刷新。API Key 留空时不走 Google 登录，直接按公开规则访问（适合国内网络）。
- **房主**：写 `rooms/{code}` 根；本地播放状态变化时 PUT `state`；每 1 秒轮询房间，处理 `req`、成员心跳、聊天；每 5 秒写自己的 `members/{uid}` 并清理 45 秒无心跳的成员。
- **访客**：读房间，写 `members/{uid}` 心跳；每秒轮询 `state`，变化时应用快照；本地操作写 `req/{uid}`，由房主消费后删除。
- **时间基准**：往 `clock/{uid}` 写入 Firebase 的 `{".sv":"timestamp"}` 再读回，算出本机与服务器时差（与 DangoMusic 相同），用服务器时间写 `at`；避免两台电脑时钟不一致。
- **中转**：可配置 `relayUrl`（Cloudflare Worker），把 `/id`、`/token`、`/db` 请求转发到 Firebase；直连 Google 登录不可用时使用。
- **关闭**：房主删除整个 `rooms/{code}`；访客删除自己的 member 路径。

### 安全性

- 口令是 6 位数字，仅用于防止误加入，不是加密认证。
- TCP 传输为明文；Firebase 传输走 HTTPS，但数据库规则决定谁能读写。推荐规则只允许 `auth != null` 的用户访问 `rooms`。
- 只包含公开歌曲元数据、进度和聊天；**不包含** Cookie、账号、音频流。
- 每位成员用自己的账号向平台取流，因此版权与会员状态各自独立。

## 4. 网易云登录

1. `POST /api/login/qrcode/unikey?type=1` 获取 `unikey`；
2. 二维码内容为 `https://music.163.com/login?codekey=<unikey>`；ZXing 生成模块矩阵后直接用 Compose Canvas 画成 ImageBitmap，避免打包后的 jlink 运行时缺少 ImageIO 编码器时静默失败。
3. 每 2 秒轮询 `/api/login/qrcode/client/login`：
   - 800 过期、801 等待、802 已扫码、803 成功；
4. 从响应的 `Set-Cookie` 吸收 `MUSIC_U`、`__csrf` 等，保存到本地配置，并调用 `/api/nuser/account/get` 获取昵称和头像。

QQ 音乐使用 Cookie 导入，请求时携带 `uin`、`qqmusic_key`，并按 `hash33` 计算 `g_tk`。

## 5. 线程模型

- Compose UI 与 `AppState`：主线程（`Dispatchers.Main`）。
- 网络请求：Ktor 挂起函数，不阻塞 UI。
- 音频下载 / 解码：`Dispatchers.IO` + 专用播放线程；进度通过 `StateFlow` 回到 UI。
- 一起听：TCP 由 IO 协程处理 socket；Firebase 由 `Dispatchers.Default` 上的轮询协程处理 HTTPS；`PartyUiState` 是线程安全的 `StateFlow`。

## 6. 已知技术债 / 下一步

- QQ 音乐扫码登录（ptlogin）尚未实现，目前 Cookie 导入。
- FLAC / AAC 解码未支持；可在 `AudioEngine` 中接入 FFMpeg / ExoPlayer。
- Firebase 使用 REST 轮询（约 1 秒）而不是 SDK 的实时流；房间人数很多时可以考虑改成 SSE 或 SDK。
- 桌面无边框窗口的缩放热区只做了右 / 下 / 左与右下角；顶边与左上角未做。
- Android 端尚未接入构建，但 `commonMain` 已按可移植方式拆分。
