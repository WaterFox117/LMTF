# LMTF · 一起听（Listen to Music Together Fox）

> 想听歌的时候，先别纠结开哪个 App：网易云和 QQ 音乐的歌都在同一个搜索框里，点一下就能听。
> 想和朋友一起听，把 6 位口令发过去，大家就同步到同一秒——不用同一个网络，也不用共享账号。
>
> 用你自己的账号听你自己的歌，它只负责两件事：**把歌放好**，和**把“在听什么、听到哪儿”告诉朋友**。
>
> **LMTF** = **L**isten to **M**usic **T**ogether, **F**ox —— 项目代号，作者自称 Fox。

[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/Compose%20Multiplatform-1.8-4285F4)](https://www.jetbrains.com/lp/compose-multiplatform/)
[![License](https://img.shields.io/badge/license-GPL--3.0-FF6B9D)](LICENSE)
[![Release](https://img.shields.io/github/v/release/WaterFox117/LMTF)](https://github.com/WaterFox117/LMTF/releases)
[![build-desktop](https://github.com/WaterFox117/LMTF/actions/workflows/build-desktop.yml/badge.svg)](https://github.com/WaterFox117/LMTF/actions/workflows/build-desktop.yml)

## 下载

到 [Releases](https://github.com/WaterFox117/LMTF/releases) 下载，第一次用建议装 MSI，装完从开始菜单就能打开：

- `ListenTogether-1.5.8.msi`：Windows 安装包（推荐）；
- `ListenTogether-windows-x64-1.5.8.zip`：免安装版，解压后双击 `ListenTogether.exe`（Windows x64）；
- `SHA256SUMS.txt`：校验值，介意完整性可以核一下。

> 不用装 Java：两个包都自带运行时。1.5.3 起不再发布 jar。

> **代码签名**：Windows 构建通过 [SignPath Foundation](https://signpath.org/) 的免费开源代码签名服务签名，证书由 SignPath Foundation 签发。

你听的歌、登录的账号、房间里的播放进度都在本机处理，隐私说明见 [PRIVACY.md](PRIVACY.md)。

![首页](docs/screenshots/home.png)

| 搜索 | 正在播放 |
|:---:|:---:|
| ![](docs/screenshots/search.png) | ![](docs/screenshots/now-playing.png) |

| 一起听 | 设置 |
|:---:|:---:|
| ![](docs/screenshots/party.png) | ![](docs/screenshots/settings.png) |

> 截图是 1.5.1 的浅色主题（默认主题）；另有「液态玻璃」「深色」两套，按房间光线挑就行。

## 功能

- **一个搜索框，两个平台**：网易云和 QQ 音乐一起搜，歌名、歌手、专辑都能搜；哪边有版权就用哪边放，不用来回切 App。
- **能好好听歌的播放器**：播放 / 暂停 / 上一首 / 下一首、拖进度条、音量、随机、单曲循环、列表循环、播放队列。
- **边下边播**：不用等整首下完，缓冲几秒就出声；听过的歌会自动留在本地，下次点开就是秒播。
- **想接音箱就接**：设置里可以指定声卡 / DAC，切换后当前这首从原来的位置接着放，不用重新找。
- **歌词**：逐字歌词 + 翻译，当前行高亮、自动滚动，点某一句就跳到那句。
- **找歌不难**：推荐歌单、排行榜、歌单详情，封面和模糊背景把“正在听什么”摆得清楚。
- **和朋友一起听**，两种方式按场景选：
  - **局域网直连**：同一个 Wi-Fi 下最省事，房主开个口子，好友填 `IP:端口` + 6 位口令；
  - **Firebase 云房间**：异地也能用，只凭 6 位口令，不用公网 IP、不用端口转发；
  - **每个人用自己的账号取流**，只同步“第几首、第几秒”。不共享 Cookie，音频也不经过房主或云端。
- **账号可以带在身上**：网易云扫码登录，QQ 音乐粘 Cookie；设置里一键复制 / 导入登录状态，换台电脑不用重新扫码。
- **不挡路的界面**：无边框圆角窗口、左侧竖坞、底部悬浮播放胶囊，正在播放页是大封面 + 逐行歌词。三套主题（液态玻璃 / 深色 / 浅色），默认浅色。
- **最小化也能看**：播放时最小化窗口，屏幕顶部会出现一颗“灵动岛”——封面、歌名、音浪，切歌时展开显示歌手和进度；点一下就能回主窗口，或者展开成能切歌 / 暂停的小控制台。不占任务栏、不抢焦点，背景、透明度、大小、点击行为都能调。
- **Windows / Linux 同一套体验**：代码共用，界面一致，后续 Android 版从同一份业务代码里长出来。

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

## 使用已构建的 Windows 版本

仓库里的 `dist/` 已经包含构建好的 Windows x64 便携版：

- `dist/ListenTogether-windows-x64-1.5.8/ListenTogether.exe`（整个文件夹；压缩包是 `dist/ListenTogether-windows-x64-1.5.8.zip`）
- 安装包：`dist/ListenTogether-1.5.8.msi`；重新打包用 `pwsh tools/package-msi.ps1`（见下文）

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
pwsh tools/package-msi.ps1   # Windows：便携版 + MSI，输出到 dist/
./gradlew packageDeb         # Linux
```

脚本会自己准备 WiX 3.14（缺了就从 GitHub 下载到 `tools/wix314`），先出便携版，再用 jpackage 生成
镜像和 wixobj，最后手工 `light -sval` 链出 MSI。

> 为什么不直接 `gradlew packageMsi`：jpackage 调 light 时会跑 ICE 校验（ICE05/06/07/09），
> 这些校验要通过 Windows Installer 服务建临时数据库，在部分机器或非交互会话里会被拒
> （Error 1719），light 以 216 退出，jpackage 就报「不支持的参数」。脚本跳过 ICE 校验即可，
> 校验本身只做静态检查，不影响安装包能用。
>
> 另一条路：jpackage 自己下载的 WiX 有时版本不对，`packageMsi` 会直接失败——用便携版或这个脚本都行。

### 跨平台可执行 jar（仅开发自用，不再随 Release 发布）

```bash
./gradlew packageUberJarForCurrentOS
```

输出在 `build/compose/jars/`。注意：Compose 的 fat jar 只包含**当前操作系统**的 Skiko 原生库，Linux 版需要在 Linux 上构建，Windows 版需要在 Windows 上构建。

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
│  ├─ ui/                            主题、通用组件（含灵动岛胶囊）、页面、播放栏、歌词页
│  └─ platform/                      expect 接口（HTTP / 平台 / 图片 / 二维码）
└─ desktopMain/kotlin/app/listentogether/
   ├─ Main.kt                        窗口入口
   ├─ App.kt                         无边框窗口、标题栏、页面容器
   ├─ island/                        灵动岛浮层窗口（透明置顶、窗口区域裁剪、点击穿透）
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

Android 版在 **`android` 分支**上开发，`main` 只保证桌面版干净、可构建、可发布。两个分支共享
`commonMain`（业务模型、接口、播放控制、房间协议、全部 Compose UI），差异只在各自的平台层。

当前状态（2026-12-08）：已能在手机上运行——底部悬浮坞 + 迷你播放器 + 全屏舞台，Media3 ExoPlayer
播放，封面用系统解码，局域网 TCP 房间和 Firebase 云房间都能用。

```bash
# 需要 Android SDK（local.properties 指向 sdk.dir）
./gradlew :assembleDebug
# 产物：build/outputs/apk/debug/listentogether-debug.apk
adb install -r build/outputs/apk/debug/listentogether-debug.apk
```

结构：

- `jvmSharedMain`：桌面 / Android 共用的一份实现——TCP 房间（`TcpPartyService`）、ZXing 二维码、
  网易云 EAPI/weapi 加密、Ktor CIO 客户端、局域网 / 公网 IP。
- `androidMain`：`AndroidStorage`（`filesDir` / `cacheDir`）、`AndroidAudioEngine`（Media3）、
  `AndroidImageLoader`（BitmapFactory）、`MainActivity` / `LmtfApplication`、`MobileApp` 手机外壳。
- `commonMain/ui/mobile`：手机端外壳与全屏舞台；`LocalIsCompact` 控制页面在窄屏下的列数、
  间距和堆叠方式，桌面窗口不受影响。

限制：音频目前是流式播放（没有落地缓存），也还没有前台服务 / 媒体通知；平板与横屏尚未单独排版。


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
- 音频解码支持 MP3 与 FLAC；音质菜单里 MP3 按码率（320k）、FLAC 按采样率（44.1kHz / 48kHz / 96kHz）显示，账号拿不到无损会依次降级。
- 登录后仍无法播放时：先确认歌曲本身在你的账号下可听（会员 / 版权），再到“设置 → 音频输出”确认没有选到 Steam Streaming / VB-Audio 等虚拟设备；网易云取流走的是 EAPI 加密接口。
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





