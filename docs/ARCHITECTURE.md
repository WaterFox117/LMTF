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
│ 队列 / 歌词 / 同步 │     │ 实现：WebSocket 房间服务        │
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
| `AudioEngine` | JLayer + jFLAC + `SourceDataLine` | Media3 ExoPlayer |
| `Storage` | 安装版默认 `%APPDATA%\ResonantFennec`（兼容旧 `%APPDATA%\ListenTogether`，安装时可改 `data_dir.txt`）/ 便携版 `userdata/` + `java.nio` | `Context.filesDir` / DataStore |
| `ImageLoader` | Ktor + Skia `Image.makeFromEncoded` | Coil |
| `QrRenderer` | ZXing + Compose Canvas（不依赖 ImageIO） | ZXing Android Embedded |
| `Platform` | `System.currentTimeMillis` / `Desktop.browse` / 网卡枚举 | Android 对应 API |
| `PartyService` | WebSocket 服务器房间（公共 / 私人） | 复用 `jvmSharedMain` 的 `ServerPartyService` |

## 2. 数据流：播放一首歌

1. UI 调 `AppState.player.playTrack(track, queue)`。
2. `PlaybackController` 更新 `PlayerState`（当前歌、队列、缓冲状态），并立即通知一起听房主端。
3. 并发请求歌词（`NeteaseApi.lyrics` / `QqApi.lyrics`），解析为 `Lyrics` 后更新状态。
4. 解析播放地址：
   - 网易云：登录 Cookie + `/api/song/enhance/player/url/v1`，按音质降级，MP3 / FLAC 都支持；
   - QQ：`music.vkey.GetVkey / UrlGetVkey`，请求 `F000` FLAC / `M800` 320k MP3 / `M500` 128k MP3，解析 `purl` 后拼 CDN；App 登录通过 MQTT 扫码并保存续期凭证。
5. `DesktopAudioEngine` 把音频下载到缓存文件（带进度），MP3 用 JLayer、FLAC 用 jFLAC 解码，写入 `SourceDataLine`。
6. 音频线程每 200ms 回调进度；结束回调触发下一首。

缓存文件位于 `<数据目录>/cache/audio/`，以 `源-ID-音质.mp3/flac` 命名；再次播放同一首歌不需要重新下载。

## 3. “一起听”协议

只有一套 `PartyService` 实现：[`ServerPartyService`](../src/jvmSharedMain/kotlin/app/listentogether/party/ServerPartyService.kt)，
桌面端和 Android 共用 `PartyUiState` / `PartySnapshot` / `PartyCommand` 模型。客户端和房间服务器之间走一条
WebSocket；协议细节见 [SERVER.md](SERVER.md)。

房间分两类：

- **公共房间**：服务端启动时自动创建，口令固定为 `public`（只作为内部参数，客户端不展示、不让用户输入）；
  所有连接到这台服务器的人共用一个房间，第一个进入的人成为房主，房主离开后下一位成员接管。
- **私人房间**：客户端创建 / 加入，用 4–8 位数字口令；房主离开后房间关闭。

同步策略：

- 房间消息只带歌曲身份（`source / id / mediaId`）、播放位置、播放状态和队列版本；歌名、封面由接收端查
  `TrackMetaCache` 或按 ID 回源。
- `state.at` 由服务端盖时间戳；接收端按当前位置外推，位置差超过阈值才 seek。
- 队列只在变化时单独发，避免每几秒重复传整张歌单。
- 成员的播放控制和加歌分别受房主两个开关限制；请求只转给房主，由房主决定是否执行。

### 安全性

- 私人房间口令只是防止误加入的门槛，不是加密认证；公共房间则对服务器上的所有人开放。
- 传输走明文 WebSocket（`ws://`），公网部署建议用反代上 TLS（`wss://`）。
- 只包含歌曲身份、进度、成员昵称和聊天；**不包含** Cookie、账号、音频流。
- 每位成员用自己的账号向平台取流，因此版权与会员状态各自独立。
- 服务端和 Web 控制台没有鉴权，公网暴露前请自己加反代 / 访问保护。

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
- 一起听：WebSocket 由 IO 协程读写，`PartyUiState` 是线程安全的 `StateFlow`。

## 6. 已知技术债 / 下一步

- QQ 音乐扫码登录（ptlogin）尚未实现，目前 Cookie 导入。
- FLAC / AAC 解码未支持；可在 `AudioEngine` 中接入 FFMpeg / ExoPlayer。
- 桌面无边框窗口的缩放热区只做了右 / 下 / 左与右下角；顶边与左上角未做。
- Android 端尚未接入构建，但 `commonMain` 已按可移植方式拆分。
