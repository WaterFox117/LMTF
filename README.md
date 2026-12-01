# LMTF · 一起听（Listen to Music Together Fox）

> 一款 Windows / Linux 桌面音乐播放器：在同一个界面里搜索网易云音乐和 QQ 音乐，歌词、封面、歌单俱全，还能创建房间和朋友“一起听”。
>
> **LMTF** = **L**isten to **M**usic **T**ogether, **F**ox —— 项目代号，作者自称 Fox。

[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/Compose%20Multiplatform-1.8-4285F4)](https://www.jetbrains.com/lp/compose-multiplatform/)
[![License](https://img.shields.io/badge/license-GPL--3.0-FF6B9D)](LICENSE)
[![Release](https://img.shields.io/github/v/release/WaterFox117/LMTF)](https://github.com/WaterFox117/LMTF/releases)
[![build-desktop](https://github.com/WaterFox117/LMTF/actions/workflows/build-desktop.yml/badge.svg)](https://github.com/WaterFox117/LMTF/actions/workflows/build-desktop.yml)

## 下载

到 [Releases](https://github.com/WaterFox117/LMTF/releases) 下载：

- `ListenTogether-windows-x64-<版本>.zip`：免安装版，解压后运行 `ListenTogether.exe`（Windows x64）；
- `ListenTogether-windows-x64-<版本>.jar`：单文件 jar，需要本机 JDK 21；
- `SHA256SUMS.txt`：校验值。

> **代码签名**：Windows 构建通过 [SignPath Foundation](https://signpath.org/) 的免费开源代码签名服务签名，证书由 SignPath Foundation 签发。
>
> 在签名流程接入前发布的旧版本未签名，首次运行可能被 SmartScreen 拦截：点「更多信息 → 仍要运行」一次即可（同一个 exe 只需放行一次）。

隐私说明见 [PRIVACY.md](PRIVACY.md)。

![首页](docs/screenshots/home.png)

| 搜索 | 正在播放 |
|:---:|:---:|
| ![](docs/screenshots/search.png) | ![](docs/screenshots/now-playing.png) |

| 一起听（局域网） | 一起听（Firebase 云端） |
|:---:|:---:|
| ![](docs/screenshots/party.png) | ![](docs/screenshots/party-cloud.png) |

| 登录 |
|:---:|
| ![](docs/screenshots/login.png) |

## 功能

- **双音源**：网易云音乐、QQ 音乐，一个搜索框同时覆盖；支持歌曲、专辑、歌手关键词。
- **完整播放器**：播放 / 暂停 / 上一首 / 下一首、进度跳转、音量、随机、单曲循环、列表循环、播放队列。\n- **音频输出设备**：设置里可选择系统默认或指定声卡 / DAC，切换后当前歌曲从原位置重新打开输出。
- **歌词**：LRC / 网易云 YRC 逐字歌词、翻译行、当前行高亮、点击歌词跳转、自动滚动。
- **封面与歌单**：高清封面、模糊封面背景、推荐歌单、排行榜、歌单详情。
- **一起听（两种后端）**：
  - **局域网直连**：房主开端口，好友输入 `IP:端口` + 6 位口令；适合同一个局域网 / 内网穿透。
  - **Firebase 云房间**：只凭 6 位口令，不要求同一个服务器或公网 IP；适合异地、多台设备。
  - 只同步歌曲信息和进度，每个人用自己的账号取流；不共享 Cookie，也不经过云端 / 房主转发音频。
- **账号与多设备**：网易云 App 扫码登录；QQ 音乐粘贴浏览器 Cookie；设置里可以一键复制 / 导入登录状态，让同一个账号在多台设备同时使用。
- **界面**：参考 [DangoMusic](https://github.com/Sorihiko/DangoMusic) 的暗色玻璃拟态风格，自绘无边框窗口、动态模糊封面背景、悬浮播放栏、全屏歌词页。
- **跨平台**：Windows 与 Linux 共用同一套 Compose 代码；Kotlin Multiplatform 工程结构，为 Android 移植预留了平台接口。

## 运行

### 环境

- JDK **21**（项目使用 Java 21 toolchain）
- Windows 10/11 或主流 Linux 桌面（X11 / Wayland）
- 网络可访问 `music.163.com`、`y.qq.com`、`c.y.qq.com`、`u.y.qq.com`
- Linux 中文界面建议安装 `fonts-noto-cjk`（否则可能显示方框）

### 从源码运行

```bash
# Windows
gradlew.bat run

# Linux / macOS
./gradlew run
```

首次构建需要下载 Gradle 依赖与 Compose / Skiko 运行时，耗时几分钟。Linux 下如果 `gradlew` 没有执行权限，先运行 `chmod +x gradlew`。

### 首次运行被 Windows SmartScreen 拦截？

程序没有代码签名证书，Windows 会按「未签名 + 低信誉」拦一次。先看 exe 属性里有没有**「解除锁定」**复选框：

- **有**：说明文件带「来自 Internet」标记（下载的 zip 解压出来的）。勾选并确定，或解压前右键 zip → 属性 → 解除锁定，再解压。包里的 `取消安全提示.bat` 等价于批量做这件事。
- **没有**（本次构建就是这种情况）：说明没有下载标记，拦的是 SmartScreen 的**应用声誉检查**。点弹窗左上「更多信息」→「仍要运行」即可，**每个 exe 二进制只需要放行一次**：启动器 exe 的内容在后续版本里不会变化（已验证重建后 SHA256 完全一致），所以以后换 jar 不会再弹。

想彻底不弹：

1. Windows 安全中心 → 应用和浏览器控制 → 基于声誉的保护 →「检查应用和文件」选择关闭（会降低整机的防护，自行权衡）；
2. 或者购买代码签名证书（EV 证书可立即通过 SmartScreen），这是发行方的成本，程序本身无法绕过。

### 打开后只显示左上角一块、其余是白色/桌面？

这是 **Windows 缩放（DPI）与进程 DPI 感知不一致**，不是文件损坏。典型特征：窗口本身是大的，但界面只画在左上角一块（尺寸刚好是 100% 缩放下的大小），其余区域透明/白色。

原因：进程被系统当成 DPI 不感知（unaware），Windows 按 125% / 150% / 175% 放大了窗口 HWND，但 Compose / Skia 仍按 100% 创建绘制表面，于是只有左上角那一块有内容。常见触发：

- 在 exe 的「属性 → 兼容性 → 更改高 DPI 设置」里勾了「替代高 DPI 缩放行为」并选成「系统」/「系统（增强）」；
- Windows 设置 → 系统 → 显示 → 高级缩放设置里的「修复应用缩放问题」被打开；
- 远程桌面 / 混合 DPI 多显示器（主屏 100%、副屏 150% 等），窗口开在了缩放不一致的屏幕上；
- 用系统 JDK 的 `java -jar` 运行（普通 `java.exe` 不是 DPI-aware），而不是用它自带的 `ListenTogether.exe`。

1.5.0 起程序在 `main()` 第一行显式调用 `SetProcessDpiAwarenessContext(PER_MONITOR_AWARE_V2)`，并在 `app.log` 里记录 `dpi apply=…`、`awareness=…`、`runtime=…`、`jarMode=…` 和 `window actual=… density=… gcScale=… monitorScale=…`。`density`/`gcScale` 与 `monitorScale` 不一致（例如 175% 屏上 density=1.0、monitorScale=1.75）就说明进程被强制成了 DPI unaware，程序会弹出一个原生提示框，按提示改兼容性设置即可。

> **已实测**：在正常 175% 缩放的 Windows 上，`java -jar`（用 Zulu/JetBrains 这类 manifest 带 Per-Monitor V2 的 JDK 21）和打包 `ListenTogether.exe` 渲染完全一致、都是满屏；并不会“jar 必坏”。真正会坏的是上面列出的几种环境（兼容性覆盖、修复缩放、不同 DPI 双屏、非 PMv2 的 JDK）。所以 Windows 上仍优先用 exe，但 jar 在正常环境可用。

如果仍出现：

1. 右键 `ListenTogether.exe` → 属性 → 兼容性 → 更改高 DPI 设置 → **取消**「替代高 DPI 缩放行为」，或改为「应用程序」；
2. Windows 设置 → 系统 → 显示 → 高级缩放设置 → 关闭「修复应用缩放问题」；
3. 把窗口拖到主屏 / 关掉远程桌面的「智能缩放」，或把远程会话缩放设为 100%；
4. 只运行文件夹里的 `ListenTogether.exe`，不要用 `java -jar`（除非确认那个 JRE 是 Per-Monitor V2 aware）；
5. 临时拖动窗口边缘或把窗口移到另一块屏幕，通常能强制 Skia 重建绘制表面、把剩余区域画出来。

## 使用已构建的 Windows 版本

仓库里的 `dist/` 已经包含构建好的 Windows x64 便携版：

- `dist/ListenTogether-windows-x64/ListenTogether.exe`（整个文件夹，或直接下载 `dist/ListenTogether-windows-x64-1.5.0.zip`）
- `dist/ListenTogether-windows-x64-1.5.0.jar`（需要 JDK 21；建议用 manifest 带 Per-Monitor V2 的 JDK，如 Zulu / JetBrains Runtime；Windows 上优先用 exe）

整个 `ListenTogether-windows-x64` 文件夹可以拷贝到其他 Windows 电脑直接运行，不需要安装 JDK。

### 构建 Windows 便携版

```bash
gradlew.bat createDistributable
```

输出：`build/compose/binaries/main/app/ListenTogether/ListenTogether.exe`。整个 `ListenTogether` 文件夹可以直接拷贝到其他 Windows 电脑运行（需要 x64）。

### 构建 Linux 版本

```bash
sudo apt install -y fakeroot dpkg-dev   # Debian / Ubuntu
./gradlew createDistributable           # 免安装目录
./gradlew packageDeb                    # .deb 安装包
```

`createDistributable` 输出：`build/compose/binaries/main/app/ListenTogether/bin/ListenTogether`。

### 构建安装包

```bash
gradlew.bat packageMsi     # Windows：可选，需要兼容的 WiX 3.x
./gradlew packageDeb       # Linux
```

> 部分 Windows 环境里 jpackage 会误判自动下载的 WiX 版本，导致 `packageMsi` 失败。此时直接使用上面的 `createDistributable` 便携版即可，功能完全一致。

### 跨平台可执行 jar

```bash
./gradlew packageUberJarForCurrentOS
```

输出在 `build/compose/jars/`。注意：Compose 的 fat jar 只包含**当前操作系统**的 Skiko 原生库，Linux 版需要在 Linux 上构建，Windows 版需要在 Windows 上构建。仓库附带 GitHub Actions 工作流，可同时产出两个平台的产物。

## 首次运行被 Windows SmartScreen 拦截？

程序没有代码签名证书，从浏览器/聊天软件下载的 zip 带「来自 Internet」标记，解压后 Windows 会弹「已保护你的电脑 / 发布者未知」。任选一种处理：

1. 解压前右键 zip → 属性 → 勾选「解除锁定」→ 确定，再解压（推荐，一劳永逸）；
2. 解压后进 `ListenTogether-windows-x64` 目录，双击 `取消安全提示.bat`；
3. 在弹出的蓝色窗口点「更多信息」→「仍要运行」。

想彻底不再提示只能购买代码签名证书（EV 证书可快速建立信誉），程序本身的 exe 图标、版本信息都已内置。
## 使用

### 网易云音乐

1. 点击左下角头像或设置里的“扫码登录”。
2. 打开网易云音乐 App 扫描二维码，并在手机上确认。
3. 登录成功后推荐歌单、个人歌单和播放权限会自动刷新。

> 网易云现在对未登录请求基本不再返回播放地址，**播放必须登录**；能播放哪些歌取决于账号本身的版权 / 会员状态。

### QQ 音乐

QQ 音乐没有可直接扫码的网页登录接口，本项目采用 Cookie 导入：

1. 浏览器打开 <https://y.qq.com/> 并登录。
2. 按 `F12` → **网络（Network）** → 点任意请求 → 复制请求头里的 `Cookie`。
3. 在播放器“设置 → QQ 音乐 Cookie”里粘贴并保存。至少需要 `uin` 和 `qqmusic_key` 两个字段。
4. 搜索、歌词不需要登录；播放、会员音质需要 Cookie 有效。

Cookie 只保存在本机配置目录，不会上传，也不会在“一起听”中共享。

### 一起听

页面右上角可以切换两种后端：

#### 局域网直连

1. 房主进入“一起听 → 局域网”，确认端口（默认 `25888`），点“创建房间”。
2. 把页面上显示的 **地址**（形如 `192.168.1.8:25888`）和 **6 位口令** 发给好友。
3. 好友在“加入房间”里填入地址、口令和昵称，即可同步。
4. 房主可开关“允许成员控制播放”；成员可以点歌、暂停、跳转和发聊天。

联机提示：

- **同一局域网**：使用房主显示的局域网地址即可，Windows 防火墙首次询问时允许专用网络。
- **公网**：在路由器把 TCP `25888` 端口转发到房主电脑，或使用内网穿透工具；页面会尝试显示公网 IP，但能否直连取决于网络环境。
- 房间协议是明文的 TCP + JSON，仅同步歌曲元数据、进度和聊天，不传音频与账号凭据；请只在可信网络使用。

#### Firebase 云房间

异地、不在同一个 Minecraft / 语音房间，或者没有公网 IP 时使用。房主和成员只需要同一个 **6 位口令**，播放状态通过 Firebase Realtime Database 同步。

1. 打开 [Firebase 控制台](https://console.firebase.google.com/)，新建项目（或使用已有项目）。
2. **Realtime Database → 创建数据库**，复制数据库 URL（形如 `https://xxx-default-rtdb.firebaseio.com` 或 `https://xxx.firebasedatabase.app`）。
3. 在播放器“设置 → Firebase 云房间”填入 Database URL，保存。
4. 在“一起听”页面切到 **Firebase 云端**，创建 / 加入 6 位口令房间。

连接方式推荐用**匿名登录**：

1. **Authentication → Sign-in method → Anonymous → 启用**；
2. 把 **项目设置 → 常规 → Web API Key** 填到应用设置里；
3. 把 [docs/firebase-rules.json](docs/firebase-rules.json) 的完整内容粘贴到 **Realtime Database → 规则** 并发布（规则版本 2，对应应用 1.5.0；应用「设置 → Firebase 云房间 → 复制规则」给的是同一份）。

规则要点：

- 房间口令是唯一门槛：`rooms/$code` 对所有已登录用户可读，知道口令就能加入并（在房主允许时）控制播放；不要公开到不可信的地方，口令建议 6 位以上；
- `members/$uid` 只能写自己的节点；`state`/`queue` 只有房主能写；`req` 只有成员且 `memberControl=true` 时能写；
- 1.5.0 起 `state`/`req` 只传歌曲身份（`source/id/mediaId`）和播放位置，歌名、歌手、封面由客户端本地缓存或按 ID 回查，**不再进数据库**；`queue` 也压缩成 `source|id|mediaId` 行格式，1000 首约 25KB；
- 房主 400 秒没有心跳时，其他成员可以接管房间（房主崩溃后的恢复手段）。

> 填了 `relayUrl` 时，所有 `/db`、`/id`、`/token` 请求走中转站，数据库规则和额度由中转站决定；要使用你自己的规则，请清空 `relayUrl` 直连。

> **房间里不同步 / 对方点了没反应？** 先确认规则已按上面发布；再看客机数据目录 `app.log` 里的 `firebase put 失败`（`req` 过大或 401）。1.5.0 起普通点歌不再携带整张歌单，`req` 通常只有几百字节。

> 云房间只保存歌曲身份、播放位置和成员；音频、Cookie、歌名/封面都不会上传。聊天当前只在本机显示（规则里没有 `chats` 节点）。6 位口令相当于房间密码。

也可以直接把 DangoMusic 的 `firebase.properties` 放到本应用数据目录，格式相同：

> **数据目录**：按顺序探测第一个可写的位置 —— `%APPDATA%\ListenTogether\`（Linux：`~/.local/share/ListenTogether/`）→ `%LOCALAPPDATA%\ListenTogether\` → `~/.listentogether` → 解压目录根下的 `userdata\`（受限令牌 / 绿色版 / 沙箱下的兜底，重新解压覆盖程序文件不会影响它）→ 程序目录内的 `userdata\` → 临时目录。`config.json`（含网易云 / QQ 登录态）、`netease_cookie.txt`、`cache\` 和启动日志 `app.log` 都在该目录下。播放或登录异常时，`app.log` 里会记下具体原因。

```properties
apiKey=AIza...
databaseUrl=https://xxx-default-rtdb.firebaseio.com
relayUrl=
```

> 项目不内置公共 Firebase：房间数据必须放在你自己的 Firebase 项目里，否则任何人都能读写你的房间。没有 Firebase 项目时请使用局域网模式。

#### 同一账号在多地点登录

网易云 / QQ 都支持同一个账号在多台设备登录。用“设置 → 多设备登录”：

1. 在已登录的设备点 **复制登录状态**。
2. 在另一台设备点 **从剪贴板导入**。
3. 两台设备都进入同一个 Firebase 云房间，就能各自取流并同步到同一秒。

登录状态里包含 Cookie，等同账号凭据，只发给自己信任的设备。平台对同时播放的设备数可能有限制，以平台规则为准。

## 项目结构

```
src/
├─ commonMain/kotlin/app/listentogether/
│  ├─ core/
│  │  ├─ model / config / net         数据模型、配置、HTTP、Cookie
│  │  ├─ source/netease              网易云搜索、取流、歌词、歌单、扫码登录
│  │  ├─ source/qq                  QQ 搜索、vkey 取流、歌词、榜单
│  │  ├─ lyrics                      LRC / YRC 解析
│  │  ├─ player                      队列、播放控制、一起听桥接
│  │  ├─ party                       一起听接口、TCP / Firebase 两种实现
│  │  └─ AppState.kt                 Compose 状态与业务编排
│  ├─ ui/                            主题、通用组件、页面、播放栏、歌词页
│  └─ platform/                      expect 接口（HTTP / 平台 / 图片 / 二维码）
└─ desktopMain/kotlin/app/listentogether/
   ├─ Main.kt                        窗口入口
   ├─ App.kt                         无边框窗口、标题栏、页面容器
   ├─ platform/                      Java Sound + JLayer 音频、Skia 图片、存储
   └─ party/                         TCP 房间服务（房主 / 访客）
```

更详细的设计说明见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

## 技术栈

- Kotlin 2.1.21 + Compose Multiplatform 1.8.2
- Ktor Client (CIO) + kotlinx.serialization
- JLayer 1.0.1 + Java Sound（桌面 MP3 解码）
- ZXing core（登录二维码）
- 网易云 / QQ 音乐非官方 Web 接口

## Android 移植

工程已经是 Kotlin Multiplatform，业务模型、接口、播放控制、房间协议和全部 Compose UI 都在 `commonMain`。移植时只需要：

1. 在 `build.gradle.kts` 增加 `androidTarget()` 和 Android Gradle Plugin。
2. 在 `androidMain` 实现这些 `expect` / 接口：
   - `AudioEngine`：用 Media3 ExoPlayer 替换 JLayer + Java Sound；
   - `Storage`：`Context.filesDir`；
   - `ImageLoader`：Coil；
   - `QrRenderer`：ZXing Android Embedded；
   - `Platform`：`nowEpochMs`、`openUrl`、局域网地址；
   - `PartyService`：复用现有 JSON 协议，把 `ServerSocket` / `Socket` 换成 `OkHttp` / Ktor 的 TCP 或 WebSocket。
3. 新建 `androidMain` 的 Activity，用 `setContent { App(...) }` 复用界面；桌面专用的 `App.kt` / `Main.kt` 不参与 Android 编译。

限制：`DesktopAudioEngine`、`DesktopStorage` 等都在 `desktopMain`，不会污染 Android；`commonMain` 没有引用 `java.*`。

## 开发与验证

```bash
# 解码一段公开的 15 秒 MP3，验证下载、JLayer 解码、暂停、恢复、跳转
./gradlew audioSmoke

# 仅编译
./gradlew compileKotlinDesktop
```

音频冒烟测试会实际播放约几秒钟声音，适合排查声卡 / JLayer 问题。

## 已知限制

- 使用各平台**非官方接口**，接口随时可能变更；仅供个人学习与自用，请支持正版。
- 音频解码只支持 MP3；网易云返回 FLAC 时会自动降级到较低码率 MP3，仍失败则提示错误。\n- 登录后仍无法播放时：先确认歌曲本身在你的账号下可听（会员 / 版权），再到“设置 → 音频输出”确认没有选到 Steam Streaming / VB-Audio 等虚拟设备；网易云取流走的是 EAPI 加密接口。
- 网易云播放必须登录；QQ 播放必须有效 Cookie，会员歌曲需要对应会员。
- QQ 音乐扫码登录尚未实现（网页登录协议较复杂），当前使用 Cookie 导入。
- “一起听”支持局域网 TCP 与 Firebase 云房间；Firebase 模式需要自己的项目配置，且依赖两台设备系统时间大致同步（NTP）来换算播放位置。
- 界面按桌面键鼠设计，暂未适配触摸 / 小屏。

## 致谢

- UI 风格参考 [DangoMusic](https://github.com/Sorihiko/DangoMusic)（GPL-3.0），本项目的代码为独立实现。
- [JLayer](https://github.com/umjammer/jlayer)（LGPL-2.1）、[ZXing](https://github.com/zxing/zxing)（Apache-2.0）、[Ktor](https://ktor.io/)（Apache-2.0）、[Compose Multiplatform](https://www.jetbrains.com/compose-multiplatform/)（Apache-2.0）。
- 第三方许可详情见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 许可

[GPL-3.0](LICENSE)。音乐内容版权归各平台与版权方所有，本项目不附带任何音频资源。
