# 进度与上下文（会话交接）

> 目的：新会话不必翻聊天记录就能接上进度。这里只记「现状 / 为什么 / 下一步」，
> 设计层面的硬规则在 [DESIGN.md](DESIGN.md)，分层与协议在 [ARCHITECTURE.md](ARCHITECTURE.md)。
> 最近更新：2026-12-31，版本 1.9.1。

## 一、现在长什么样

Compose Desktop 单窗口播放器：无边框 + 圆角 14dp + DWM 亚克力，左侧 60dp 竖坞常驻，
中间是页面内容，底部是悬浮的「播放胶囊」（舞台页除外）。主题三套：液态玻璃 / 深色 / 浅色，
默认浅色，配置项在 `config.json` 的 `theme`。播放队列从右侧以 390dp 浮层滑出。

页面：舞台（StagePage）、发现（HomePage）、搜索、一起听（PartyPage）、设置、歌单详情。
导航状态在 `AppState.page`，`App.kt` 负责窗口级布局，页面只负责内容。

## 二、最近完成（从新到旧）

| 提交 | 内容 |
|---|---|
| `ff34f3b` | FLAC 无损播放；音质菜单 MP3 显示码率、FLAC 显示采样率（1.5.2） |
| `3f8a324` | 首页主卡恢复深色对比（视觉落点）；播放胶囊与内容对齐；坞随页面切换按内容中心 spring 滑移 |
| `1fdea66` | 音量条改成连体自绘滑块，浅色下不再出现断头滑块 |
| `86b887c` | 弹窗 / 输入框等浮层改用主题色，浅色下不再出现深色块（**只改了一部分**，见第五节） |
| `7b06fcd` | 舞台播放控制三段式居中 + 音量 / 音质 / 队列工具行 |
| `43b3a47` | 坞固定为窗口级悬浮；舞台封面按宽高双约束自适应 |
| `6bc12f1` | 封面点击统一进入舞台页；歌词可点击跳转进度 |
| `e06321d` | 亚克力真透明 + 圆角窗口 + 连体进度条 + 浅色默认 + 首页 hero 去渐变 |
| `742715c` | 舞台页 + 竖坞 + 三主题 |
| `8edbda1` | 设计规范 |

本会话（2026-11-30 深夜至 12-01 凌晨）在此基础上补了：

1. **播放队列浮层浅色化**（`ui/components/QueueDrawer.kt`）
   - 浅色：面板改为不透明的 `surface → surfaceHigh` 竖向渐变，左侧 1dp `panelBorder` 分隔线，
     遮罩从 33% 黑降到 20% 黑；
   - 深色 / 玻璃：保持原来的深色渐变与 33% 遮罩，不回归。
2. **播放胶囊比卡片再外扩 20dp**（`App.kt`）
   - 页面内容左右内边距是 30dp，胶囊原本是 `contentStart + 38 / 56`，等于比「推荐歌单」卡片
     两边各**缩进** 8dp；现在改成 `contentStart + 10 / 28`，即两边各**外扩** 20dp。
3. **舞台右栏歌词块右移 16dp**（`ui/pages/StagePage.kt`）
   - 「正在播放 / 歌名 / 歌手」保持贴左；歌词和「接下来」作为一个正文块
     加 `padding(start = 16.dp)`；
   - 目的：标题和歌词不再共用同一条左边线，标题像封面、正文往后退一格，层级更清楚。
4. **播放胶囊离开舞台页时向下收回**（`App.kt`）
   - 原来 `if (page !is Stage)` 直接抽走；现在用 `animateFloatAsState` 驱动一个可视区域：
     容器高度按进度收拢，胶囊用 `requiredHeight` 保持原高度、跟着容器顶边一起下沉，
     底边被窗口裁掉，同时 alpha 淡出。去舞台 240ms（加速），回其他页 300ms（减速）。
   - 页面内容（`Row(weight(1f))`）跟着高度平滑长高 / 缩短，不再瞬跳。
   - 胶囊本体高度抽成 `PlayerBarHeight` 常量（`ui/components/PlayerBar.kt`），
     收起时的可视区域按 10 + 88 + 16dp 计算。
5. **云房间只传歌曲身份，展示信息走本地缓存**
   - `CloudModels.kt`：state / req 里 `name / artists / cover / albumId` 加
     `@EncodeDefault(NEVER)`，值为空时直接不写进 JSON；只留 `source / id / mediaId /
     duration / pos / playing / at`。`queue` 和 `req.tracks` 从“完整 Track JSON”改成
     `source|id|mediaId` 一行一首，1000 首约 25KB；解码兼容旧 JSON。
   - `core/TrackMetaCache.kt`：内存 + 数据目录 `track_meta.json` 的元信息缓存；
     接收端先查缓存，没有再按 ID 回源（网易云 `/api/song/detail?ids=[...]` 批量，
     QQ `fcg_play_single_song.fcg` 单首，队列回查上限 40）。
   - `FirebasePartyService`：解析器注入、`state` 先解析当前曲再应用；`queue` 节点在
     `state` 之前写，避免访客按新 rev 拉到旧队列；规则不支持 `queueRev` 时会清空旧队列。
   - 实测：state 从约 250B 降到 121–133B；两首歌的 req 从约 674B 降到 200–265B。
6. **列表点歌：已在队列里就在队列内切歌**（`ui/pages/PlaylistPage.kt`、`SearchPage.kt`）
   - 新增 `player.playFromList(track)`：当前队列里已有这首歌 → `playAt(index)`，**保留整张队列**；
     不在队列里才把这一首作为单曲队列；
   - 「播放全部 / 随机播放」仍然带整张歌单，行尾的“+”仍然只往现有队列追加一首；
   - 云房间请求也遵循同样规则：已在队列里时带的是现有队列的 refs，而不是点击页面的整张歌单。
7. **队列面板改为右侧滑入 / 滑出**（`ui/components/QueueDrawer.kt`、`App.kt`）
   - 遮罩单独淡入淡出（220 / 200ms）；面板 `slideInHorizontally`（320ms，FastOutSlowIn）和
     `slideOutHorizontally`（260ms，FastOutLinearIn）再叠加轻微淡入淡出；
   - 面板空白处加 `pointerInput` 吃掉点击，避免穿透到遮罩；`App.kt` 不再包一层只做 fade 的
     `AnimatedVisibility`，`QueueDrawer` 常驻但关闭时无内容、不拦点击。
8. **Firebase 规则 v2 + 版本 1.5.0**
   - `docs/firebase-rules.json`：统一为规则版本 2（接管 400000ms、`queue`/`tracks` 400000 字符），
     与设置页「复制规则」内容完全一致；新增 [FIREBASE_RULES.md](FIREBASE_RULES.md) 说明部署与安全边界。
   - README 的 Firebase 章节改为引用规则文件，并补了匿名登录、relay 和 1.5.0 同步协议的说明。
   - 版本号 1.4.0 → 1.5.0（`build.gradle.kts`、README、本文档）。
9. **Windows DPI 半张界面修复**（`platform/DpiAwareness.kt`、`Main.kt`、`App.kt`）
   - 启动第一行显式 `SetProcessDpiAwarenessContext(PER_MONITOR_AWARE_V2)`，老系统退回
     `shcore.SetProcessDpiAwareness(2)`；必须在任何 AWT/Swing/Compose 窗口之前调用。
   - `app.log` 记录 `dpi apply=…`、`awareness=…`、`runtime=…`、`jarMode=…`、
     `window actual=… density=… gcScale=… monitorScale=…`。
   - **真相（2026-12-01 修正）**：上面这条 18:37 的“jar 和 exe 一致满屏”是误判——那两张图是
     进程被系统当成 DPI unaware 时拍的，Windows 把整张窗口位图放大，所以看着满、其实是糊的。
     实测 `skiaLayer=1200x740 scale=1.75`：窗口是 1200×740 dp（设备 2100×1296），但 Skia 表面
     只有 1200×740 像素，布局按 1.75 排、表面按 1.0 建 → 内容只画左上角 1/1.75。见第 11 条。
   - 真正会“只画左上角”的环境，是进程被系统强制成 DPI unaware：此时 AWT density=1.0、
     但 `monitorScaleFactor()`（GetScaleFactorForMonitor，不做虚拟化）仍是 1.75。App 现在会
     检测到 density≈1.0 且 monitorScale>1.1 时弹原生提示框，给出兼容性设置修改步骤。
   - README 增加 FAQ：取消 exe 的高 DPI 兼容性覆盖、关闭“修复应用缩放问题”、
     不要用非 DPI-aware 的 `java -jar` 运行。

11. **高 DPI 只画左上角的真正原因与修复**（`Main.kt`、`App.kt`）
    - 根因不是“进程不感知”，而是**两套缩放打架**：JDK 21 在 DPI-aware 进程里把 AWT 组件尺寸
      换算成逻辑单位（1200×740），同时 `getDefaultTransform()` 报 1.75；而 Skiko 直接按组件
      width/height 建 Skia 绘制表面（不再乘缩放）。于是 Compose 布局按 1.75 排、表面只有 1.0，
      右侧 / 下方 43% 被裁掉，露出的部分就是 DWM 亚克力（所以右下角是直角那层）。
    - 修复：`main()` 里在 AWT 加载前设 `sun.java2d.uiScale=1`，让 **组件尺寸 = 设备像素**；
      窗口按 `1200dp × scale` 计算设备像素尺寸；`App()` 里用
      `CompositionLocalProvider(LocalDensity provides Density(scale))` 把缩放交回 Compose。
      现在日志是 `window=2100x1296 pane=2100x1296 skiaLayer=2100x1296 scale=1.0 density=1.75`。
    - `scale` 取三源最大值兜底（`GetScaleFactorForMonitor`、`GetDpiForSystem/96`、
      `Toolkit.screenResolution/96`），JNA 没加载起来时也不会退化成 100%。
    - 副作用：AWT 坐标从此是设备像素，`window.minimumSize`、拖拽缩放热区都要按 scale 换算。
    - **JNA 临时目录兜底**（12-02）：JNA 第一次加载要把 `jnidispatch.dll` 解压到临时目录，
      进程的 TEMP 不可写时整条 JNA 失效（日志 `awareness=unknown systemDpi=0`、
      `glass: HWND not found`），exe 就没有亚克力。`JnaBootstrap` 在 JNA 初始化前依次试
      系统 TEMP → `~/.listentogether/jnatmp` → 程序目录 `jnatmp`，挑第一个能写文件的塞给
      `jna.tmpdir`。受限环境实测 `jna.tmpdir=…\jnatmp`、`acrylic=true`。
    - **背景三态**：`Backdrop(cover, transparent, acrylic)`——透明且有亚克力 → 薄纱 + 桌面模糊；
      透明但没有亚克力 → 压到 90% 不透明的磨砂（绝不露出锐利桌面）；窗口本身不透明 →
      不透明底 + 模糊封面。这样任何一条链路断了都不会出现“太透”或“纯黑”。
    - **四角直角**（12-02）：透明（分层）窗口的亚克力由 DWM 单独合成，不受 `SetWindowRgn`
      影响，所以内容是圆角、外面的模糊层还是直角；标题栏按钮的悬停底色也会露出方角。
      现在 `roundCorners()` 做三件事：① 窗口区域裁内容（`CreateRoundRectRgn` 后两个参数是
      整椭圆宽高，半径要 ×2）；② 同一半径再喂给 `DwmEnableBlurBehindWindow` 的
      `hRgnBlur`（本机返回失败，保留不影响）；③ Win11 设 `DWMWA_WINDOW_CORNER_PREFERENCE
      = DWMWCP_ROUND`。Compose 侧根容器 clip 半径改成 16dp，与窗口区域一致。

10. **5 秒心跳只读房间元信息**（`FirebasePartyService`）
    - 新增 `getRoomMeta`：分别读 `rooms/$code/host`、`/members`、`/memberControl`，
      都是几百字节；不再 `GET rooms/$code` 把 `state/queue/req` 一起拉下来。
    - `state` 仍走 SSE（或 1 秒轮询），`queue` 只在 `queueRev` 变化时单独拉；
      “播放全部”的大歌单不会再被每 5 秒重复下载。
    - 房间是否关闭用 `host` 节点判断；网络异常仍走轮询循环的 catch，不会误判为房主关闭。

验证截图（本机 175% 缩放、窗口 1200×740dp）：`build/screens/v4-home.png`、
`build/screens/v7-queue-filled.png`、`build/screens/stage-after3.png`、
`build/screens/retract-strip.png`（收起动作的 2.4s 慢放截帧）、
`build/screens/queue-switch.png`（在 35 首队列内切到第 3 首）、
`build/screens/slide_02.png`（队列面板滑入中间帧）、
`build/screens/queue-one.png`（单曲队列时的样子）
（build/ 不入库，重装可能没有）。

## 三、主题系统怎么工作

- `ui/theme/Theme.kt`：`AppColors` 是一张 `mutableStateOf` 的全局颜色表，`apply(theme)` 一次性
  写入整套值；因为字段可观察，切主题时所有界面自动重组，不需要重启。
- 文字只用 `text / textDim / textFaint`；浮层用 `surface / surfaceHigh`；功能层（坞、胶囊）
  用 `panelFill / panelBorder`；悬停叠色用 `hover / selected`。
- **不要硬编码颜色**。例外只有两类：
  1. 首页主卡 `HeroCard` 有意保持深色（`Color(0xFF1E1226)`），无论主题，作为一屏的视觉落点；
  2. 封面遮罩、唱片、logo 这类装饰性深色。
- 玻璃只允许用在功能层（坞、播放胶囊、悬浮面板），列表和正文保持实底，理由见 DESIGN.md。
- `ListenTheme` 同步 Material3 的 `lightColorScheme / darkColorScheme`，下拉菜单、输入框等
  Material 组件跟着主题走。

## 四、布局关键数字

| 位置 | 值 |
|---|---|
| 窗口 | 无边框、`transparent`、根容器圆角 14dp；浅 0x8CFFFFFF / 玻璃 0x590B0912 亚克力 |
| 标题栏 | 44dp |
| 内容行 | `padding(start = contentStart, end = 18.dp)`；窗口 < 940dp 时 `contentStart = 86dp`，否则 96dp |
| 页面内边距 | 首页 / 搜索 / 设置 / 一起听 / 歌单都是水平 30dp；舞台 34dp |
| 播放胶囊 | 高 88dp、圆角 28dp、内边距 18dp；水平 = `contentStart + 30 - 20` 到 `18 + 30 - 20`，即比卡片两边各宽 20dp；底部 16dp |
| 竖坞 | 宽 60dp、圆角 30dp、内边距 10dp，左 16dp 垂直居中；非舞台页整体上移 53dp（spring） |
| 队列浮层 | 宽 390dp、内边距 18dp；浅色 surface 渐变 + 左 1dp 描边；遮罩浅 20% / 深 33% |
| 舞台右栏 | 标题块（正在播放 / 歌名 / 歌手）贴左；歌词正文块（含「接下来」）再右移 16dp |
| 胶囊收起 | 可视区域高度 114dp（10 + 88 + 16）随动画收拢；离场 240ms 加速、进场 300ms 减速 |
| 字体 | 实际字号在 `AppTypography`（44/30/24/18/15/14/13/11）；DESIGN.md 里的 5 档是目标规范 |

## 五、已知问题 / 下一步

按优先级：

1. **登录浮层在浅色下几乎不可读**：`LoginOverlay` 面板仍是硬编码深色渐变
   （`0xFF211A2E → 0xFF100C18`），而文字用 `AppColors.text`，浅色主题下是深色字叠深色底。
   同一文件里的输入框还用 `Color.White.copy(alpha = …)` 做底，在浅色面板上会消失。
   处理方式与本次队列浮层一致：浅色用 `surface / surfaceHigh` + `panelBorder`，深色保留原渐变。
2. **GhostPill 在浅色下没有底**：它是 5% 白底 + 10% 白描边，浅色页面上几乎只剩文字。
   建议改成 `AppColors.hover` + `AppColors.border`（深色下观感变化很小），需要统一回归一次。
3. 队列行没有 hover 态（选中态有），鼠标扫过时反馈偏弱。
4. 队列浮层打开时会盖住窗口右上角的最小化 / 最大化 / 关闭按钮，属既有行为，暂未处理。
5. 编译期还有一批 `Icons.Rounded.*` / `LocalClipboardManager` 的弃用警告，不影响构建。
6. QQ 的队列回查上限是 40 首，超过的部分先用身份占位，播到时再由
   `PlaybackController.fillMetadata()` 补；如果以后 QQ 房间用得多，可以找批量详情接口。

> 已修：每 5 秒的整房读取已拆成只读 `host` / `members` / `memberControl`，见第二节第 10 条。

## 六、构建与验证

本机环境：JDK 21（Zulu 21.0.3）、Gradle 8.14.3 在 `tools/` 下、依赖缓存在**工程内**的
`.gradle-home/`。**必须带 `-g .gradle-home`**，否则会去 `~/.gradle` 找缓存，离线构建会失败。

```powershell
# 只打可执行 jar
.\gradlew.bat --offline -g .gradle-home packageUberJarForCurrentOS

# 打带运行时的应用目录（验证 UI 用这个）
.\gradlew.bat --offline -g .gradle-home createDistributable
# 产物：build\compose\binaries\main\app\ListenTogether\ListenTogether.exe
```

**验证 UI 的坑**：不要用 `java -jar` 跑 jar。Zulu 的 `java.exe` 不是 DPI-aware，在 175%
缩放下窗口只渲染左上 1200×740 物理像素，其余是亚克力，会让人误以为布局坏了。
必须跑 `createDistributable` 出来的 `ListenTogether.exe`（自带 JBR，缩放正常）。

截图可以先 `python build/screens/shot.py shot out.png`（DPI-aware + Pillow，见 build/screens/），
点击用 `python build/screens/shot.py click <窗口内x> <窗口内y>`。注意这些脚本在 `build/` 下，
`build/` 不入库，下一次会话可能需要重写。

发布目录 `dist/`（不入库）：`ListenTogether-windows-x64-1.5.0.jar`、解压后的
`ListenTogether-windows-x64-1.5.0/`、同名 zip 和 `SHA256SUMS.txt`。更新时复制 jar 与
`createDistributable` 的 `app/` + `ListenTogether.exe`，重新压缩（zip 根目录是
`ListenTogether-windows-x64/`），再刷新两个 SHA256。




## 七、1.5.3 开发中（目标：foobar2000 解码调研 / 设置分组 / 插件接口）

1. **foobar2000 解码调研**（docs/AUDIO_PIPELINE_NOTES.md）
   - 本机 E:\foobar2000 是 v2：oo_input_std.dll 里塞了 FLAC/MP3/AAC/Vorbis/Opus/APE/WavPack/AIFF/DSD，
     二进制里能查到 libFLAC、fmpeg；主程序有 output.exclusive.useEvent/prerollMS/hardwareBufferMS。
   - 结论：三段（input → DSP → output）+ 解码与输出解耦 + 按采样 seek + WASAPI 事件驱动。
   - 已借鉴：FLAC 改用 RandomFileInputStream + FLACDecoder.seek(sample) 按采样定位
     （实测目标 120000 → 实际 119808），进度按实际落点算。
   - 下一轮：解码线程 + 环形缓冲、开播 preroll。
2. **设置页分四组**：账号 / 播放 / 一起听 / 关于，顶部胶囊切换，不再是一整页长滚动。
   顺带把「关于」里写死的 1.4.0 改成 BuildInfo.VERSION（core/BuildInfo.kt），发版要两处一起改。
3. **插件接口 v1（已落地）**：`core/plugin/` 放 API（`LmtfPlugin`、`PluginContext`、`AudioProcessor`、
   `LyricsProvider`），`PluginManager` 做注册表；桌面端 `DesktopPluginLoader` 扫 `<数据目录>/plugins`
   里的 jar，用 `ServiceLoader` 加载，单个插件失败只记日志。设置 → 关于 → 插件 里能看到列表和目录。
   音频处理器接进了解码管线（16bit PCM 后处理，MP3/FLAC 两条路都生效），歌词源在内置歌词为空时兜底。
   文档：[PLUGINS.md](PLUGINS.md)。实测：编译一个 Java 演示插件放进 plugins/，日志出现
   `plugin 已加载 id=demo.halfvol …` 与 `注册音频处理器 half-volume`，设置页也能列出。



4. **设置页记住分组**：`AppConfig.settingsSection` 持久化，下次进设置还在上次那一组。
5. **音频冒烟测试**（`gradlew audioSmoke [-PaudioUrl=<本地文件>]`）：本地起临时 HTTP 服务把文件喂给
   `DesktopAudioEngine`，校验 started / progress / pause-resume / seek，并统计插件 PCM 处理器的
   open/process/close。实测 FLAC（48kHz/24bit→16bit）与 MP3 两条路径都是 `result ok=true`。

## 八、Android 版（`android` 分支，2026-12-08）

目标：手机竖屏能真正用起来，和桌面共用 `commonMain`；平台差异只落在 `androidMain`。

### 已完成

- **构建**：AGP 8.7.3 + Kotlin 2.1.21，`compileSdk 35 / minSdk 26`，`assembleDebug` 产出约 21MB APK。
- **共用层下沉**：新增 `jvmSharedMain`，桌面 / Android 共用一份实现——
  `TcpPartyService`（原 `DesktopPartyService`，纯 `java.net` + JSON）、`ZxingQrRenderer`、
  `JvmNeteaseCrypto`（EAPI / weapi）、`JvmHttpClient`（Ktor CIO）、`JvmPlatformSupport`
  （网卡枚举 / 公网 IP / 时间）。各自的 `actual` 只做一行转发。
- **androidMain**：`AndroidStorage`（`filesDir` / `cacheDir`，日志进 logcat + `app.log`）、
  `AndroidAudioEngine`（Media3 ExoPlayer，带音频焦点、耳机拔出暂停、400ms 进度回调）、
  `AndroidImageLoader`（`BitmapFactory` + 内存 LRU）、`MainActivity` / `LmtfApplication`
  （`AppState` 挂在 Application 上，旋转不丢队列）。
- **手机界面**：`ui/mobile/MobileApp` 是手机外壳——底部悬浮坞（曲库 / 搜索 / 一起听 / 设置）+
  迷你播放器（封面、歌名、进度线、播放 / 下一首，点开进舞台）；`MobileStagePage` 是全屏舞台——
  封面占满宽度、标题歌手居中、控制条在拇指区、歌词在下半屏、所有可点目标 ≥ 48dp。
  `LocalIsCompact` 让共用页面自适应：首页 2 列、搜索音源切换换行、设置分组可横滑、
  `TrackRow` 隐藏专辑 / 时长 / 音源徽章、一起听创建 / 加入卡改为竖排、登录浮层按屏宽收窄
  （顺手修了浅色主题下登录浮层深底深字的问题）。

### 请你在手机上验证

```bash
adb install -r build/outputs/apk/debug/listentogether-debug.apk
```

重点看：首页两列是否舒服、迷你播放器点开是否顺、播放 / 暂停 / 拖动进度、搜索并播放、
网易云扫码登录、局域网建房（两台设备同一 Wi-Fi）、锁屏后是否还在放。

### 已知缺口（下一步）

1. 音频是流式播放，没有落地缓存；断网重播要重新拉流。可接 Media3 `SimpleCache`。
2. 没有前台服务 / 媒体通知，切后台久了系统可能回收；下一步上 `MediaSessionService`。
3. 平板 / 横屏还没单独排版（当前按手机竖屏设计）。
4. 系统深色模式未联动，主题仍以 App 设置为准。
5. 一起听「房间内」页面还没按窄屏重排（大厅已经竖排）。

## 九、1.6.0（2026-12-23）

1. **服务端配置文件**：`server.conf` 可指定 Java 路径（留空先用系统 PATH、起不来退回 JAVA_HOME）、
   端口、监听地址和 JVM 参数；服务端也会读同目录 / 当前目录的 `server.conf`。
2. **一起听入口先探测服务器**：进入页面先隐藏创建 / 加入房间并检测 `/health`；连不上时显示原因
   和「去设置」按钮（直达 设置 → 一起听 → 房间服务器），可用后才显示房间卡片。
3. **一起听权限拆分**：房主分别控制「允许成员控制播放」和「允许成员添加歌曲」；成员按权限
   发起播放 / 加歌请求，服务端只把请求转给房主。Firebase 规则升到 v3（新增 `addControl`）。
4. **修复客人中途加入一直「缓冲中 0%」**：无损 FLAC 需要顺序解码到房主进度，之前每 4 秒快照
   都会 seek 打断加载；现在加载/seek 落点前不追快照，下载完成后走完整文件随机定位，并在真正
   出声前持续刷新缓冲进度。
5. **灵动岛二级点击**：展开控制台后点封面只回主窗口播放页；点其他空白处收回；控制按钮各自生效。
6. **长待播放列表滚动优化**：队列只订阅队列 / 当前曲目变化，不再随每 200ms 播放进度重组；
   房间待播放队列补 item key。
7. **首页「随便听听」**：只从当前已登录的音乐平台里随机，未登录 QQ 音乐时不会再抽到 QQ 歌单。

## 十、1.6.1（2026-12-23）

1. **搜索支持歌单**：搜索页新增「歌曲 / 歌单」切换，网易云和 QQ 音乐都可以按关键词搜歌单并进入详情。
2. **桌面端 ASIO 独占输出**：设置 → 播放 → 音频输出新增「独占模式（ASIO）」，列出系统 ASIO 驱动；
   ASIO 只在真正播放时加载，暂停 / 切换输出设备立即卸载驱动释放独占设备，恢复播放时重新获取。
3. 打包时带上 JAsioHost 原生库，并记录第三方许可；ASIO 实际出声需要接上对应声卡驱动验证。

## 十一、2026-12-24 取消 Firebase + 公共房间

1. **彻底移除 Firebase 方案**：删除 `FirebasePartyService.kt`、`docs/FIREBASE_RULES.md`、
   `docs/firebase-rules.json`、`firebase.properties.example`；配置里不再有 Firebase 字段，
   设置页去掉 Firebase 卡片，`PartyMode` / 云房间注入接口 / HTTP SSE 一并删除。
2. **服务端启动时创建公共房间**：`ServerMain.kt` 启动后创建 `public` 房间（名称「公共房间」），
   不写入 `rooms.json`、Web 控制台不能删除。第一个进入的人成为房主；房主离开时由下一位成员自动接管，
   播放状态和队列保留，房间不关闭。
3. **客户端大厅改成 公共房间 / 私人房间 两个切换**：默认停在公共房间；公共房间卡片只需要昵称，
   不显示口令；私人房间保留创建 / 加入卡片、6 位口令和原理说明。房间内公共房间不再显示口令。
4. **服务器可用状态改成一个小点**：删掉原来的 `ServerGateCard`，在房间入口上方只留一行
   小绿点「房间服务器可用」/ 小灰点「房间服务器不可用 · 去设置」，整行可点进设置页。
5. 约定：公共房间的内部口令 `public` 在 `PartyDefaults.PUBLIC_ROOM_CODE` 和服务端各有一份，改动需同步。

## 十二、2026-12-24 一起听体验修复 + 同步说明轮播图

1. **断线后错误卡片不消失**：大厅探测服务器成功时调用 `clearPartyError()`，`ServerPartyService`
   在 `welcome` / `connect` 时也清掉 `error`；服务器恢复后「连接已断开」卡片自动消失。
2. **服务器状态样式**：`ServerStatusLine` 不再整行可点、不做胶囊底；可用时只有小绿点 + 文字，
   不可用时才额外出现一个小号「去设置」GhostPill。
3. **舞台页返回**：`AppState.stageBackPage` 记录进入舞台前的页面，`StagePage` 右上角
   （以及空舞台）出现「返回歌单 / 返回曲库 / 返回搜索」等按钮；手机舞台的下拉返回也走同一逻辑。
4. **删掉房间里的「正在同步 / 还没有开始播放」卡片**：房间左侧只留待播放队列，底部已有播放胶囊。
5. **右侧卡片改成房间公告（默认文字，图片可选）**：
   - 第一版曾内置 3 张默认图，已按用户要求删除：服务端不内置任何图片、默认文字公告，不产生图片流量；
   - Web 控制台新增「房间公告」：`notice.json` 保存 `mode=text|images` 和文字；图片模式才上传
     `notice-images/` 里的图片；接口为 `GET/POST /api/notice`、`POST /api/notice/images`、
     `DELETE /api/notice/images/{name}`、`GET /api/notice/image`；
   - 客户端只有图片模式且服务端有图时才下载，按「服务器地址 + 图片 SHA-256」缓存到
     `cache/notice_images/<host_port>/<hash>.img`；同哈希不重复下载，变化时补下并清旧图；
   - 文字模式显示服主公告；图片模式有图时循环淡入淡出、不显示页码小点；没有图退回文字公告。
6. **舞台页比例重排**：内容整体限制最大宽度 1240dp 并居中；左栏封面占 46%，右侧正文区收窄；
   歌词字号放大到 18/22，高亮框只包裹文字并留 16dp 水平内边距，不再出现整条贴字的大灰框。
7. **舞台返回按钮去掉文字**：舞台页只保留圆形返回箭头；歌单页仍保留「歌单」文字。
8. **首页刷新按钮**：`loadHome()` 取消上一次请求再重发，避免 loading 卡住后按钮永远失效；
   刷新时图标旋转给出反馈。

## 十三、2026-12-24 公告图懒加载 + 浅色主题粉统一

1. **公告图片懒加载**：`refreshNotice` 只拉清单并按哈希检查本地缓存，不再进入房间就下载整组；
   轮播显示到哪张，UI 才调用 `ensureNoticeImage(hash)` 下载哪张，写入 `notice_images/` 缓存后再显示。
2. **浅色主题粉色**：曾尝试把 `accent` / `accentSoft` 统一成 `#EF0872`，用户确认后已改回原来的
   `#E24E86` / `#C23A6E`，左侧坞选中态背景也恢复为 `accent.copy(alpha = 0.14f)`。

## 十四、2026-12-24 常驻私人房间 TOTP 房主验证

1. **服务端**：Web 控制台新建常驻私人房间改成两步：`/api/rooms/begin` 生成临时会话和二维码
   （此时不创建房间）→ `/api/totp/confirm` 验证 6 位码通过后才创建并写入 `rooms.json`；
   成功后二维码弹窗关闭；旧常驻房间同样走「绑定验证器」扫码 + 确认。
2. **进入与权限分离**：任何人进 TOTP 房间都可以不填验证码，默认是普通成员；
   只有加入时带上正确 6 位验证码才会成为房主并获得控制权限（错误码会拒绝这次加入，留空则普通进入）。
   房主权限只在进房这一关决定，房间里不提供中途提权；想获得权限需退出后重新带码加入。
   多人分别带码加入可以同时是房主；客户端有本地缓存密钥时进房会自动带上 `totp`，验证失败会清缓存。
3. **客户端**：大厅加入卡片有可选的「房主验证码」字段；留空以普通成员进入，填对 6 位码才以房主进入；
   验证成功后 `TotpVault` 用本机 AES-256-GCM 加密缓存到 `totp_vault.json`（密钥在 `totp_key.txt`），
   按「服务器地址 + 房间口令」隔离；后续进房自动带码，无需再次输入。旧缓存被服务端判无效时自动清除并提示错误。
4. **权限解耦**：房主身份由 TOTP 密钥决定，昵称只用于显示；TOTP 房间可多个房主，
   主房主离开时自动移交给下一位已验证成员；一个房主都不在时普通成员仍留在房间，只是暂时没有控制权限。
5. **Web 控制台重设计**：三套主题（至上主义 / 浅色 / 深色，localStorage 记住选择）；
   顶部品牌 + 地址 + 主题切换，统计卡、左右双栏布局；「房间公告」改名为「服务器公告」；
   创建房间走扫码 → 输入 6 位码确认的弹窗流程。
6. **默认端口改为 8848**：服务端默认端口、客户端默认 `ws://127.0.0.1:8848`、Docker、启动配置、
   Web 控制台和文档统一从 8090 改为 8848；本机服务端已重启到 8848，本机客户端地址同步更新。

## 十五、2026-12-24 1.7.0

这一版汇总了本日所有大改动：

- 取消 Firebase，公共房间 + 私人房间；
- 房间公告（默认文字，服主上传图片可选、客户端懒加载 + 哈希缓存）；
- 舞台页比例与歌词高亮重排；舞台只保留圆形返回箭头；首页刷新按钮修复；
- 常驻私人房间 TOTP 房主验证：两步入房绑定、加入时决定权限、可多房主、本地 AES 加密缓存密钥；
- Web 控制台重设计：至上主义 / 浅色 / 深色三主题、服务器公告、扫码→验证→创建的弹窗流程；
- 默认端口改为 8848；
- 默认昵称改为留空（不再自动生成「听友xxxx」，昵称字段由用户自己填）。

## 十六、2026-12-25 界面字体选择

1. 设置 → 外观新增「字体」卡片：从系统已安装字体里搜索、选择，或恢复系统默认；支持刷新字体列表。
2. 字体名保存在 `config.json` 的 `fontFamily`；`AppColors.fontFamily` 驱动 `ListenTheme` 动态重建
   Material3 Typography，所有页面、弹窗、输入框和预览文字立即跟随，重启后保持。
3. 桌面端通过 `Platform.availableFontFamilies()` / `Platform.fontFamily(name)` 枚举并创建系统字体，
   找不到时回退 `FontFamily.SansSerif`；Android 分支后续需要补对应 actual。

## 十七、2026-12-25 歌单详情返回来源

1. `AppState.playlistBackPage` 记录进入歌单详情前的页面；从搜索进入就回搜索，从曲库进入就回曲库。
2. 歌单页的返回按钮改为 `backFromPlaylist()`，不再写死 `Page.Home`。

## 十八、2026-12-26 1.7.1

- **QQ 音乐 App 扫码登录**：`CreateQRCode` 申请二维码，MQTT 5 over WebSocket 等手机确认，确认后
  `LoginServer.Login` 换票并用 `GetLoginUserInfo` 校验；保留 `refresh_key` 在后台续期，扫码图用本地
  ZXing 重新渲染清晰版。网易云/QQ 都只保留扫码入口，旧的网页 Cookie 粘贴入口已移除。
- **QQ 音乐播放修复**：搜索从已失效的 `c.y.qq.com/soso` 迁到桌面端原生 `DoSearchForQQMusicDesktop`；
  支持 `F000` FLAC / `M800` / `M500` 三档音质探测；修复 FLAC 解码到末尾 jflac 卡死导致不自动切歌，
  以及单曲循环不能重播；封面改用最大 800×800，列表小图用缩略图。
- **数据目录与安装**：安装版默认 `%APPDATA%\ListenTogether`，安装页可选其他目录；zip 便携版用
  `portable.flag` 固定写到解压目录 `userdata/`；QQ 登录态也会额外写 `qq_cookie.txt`。MSI 改为
  系统级安装修复非系统盘 per-user 卸载的 1926/Error 5；安装/卸载会弹 UAC。
- **界面与性能**：默认主题固定浅色并写进 AGENTS 第 7 条；登录切换按钮统一主题粉；舞台页返回键恢复为有/无歌曲同一位置，设置里可开关“没有播放时隐藏返回按钮”；
  一起听不可用状态与可用状态共用状态行和居中的“去设置”按钮；歌单页不再跟播放进度重组，列表/队列
  封面用缩略图；修复浅色主题颜色未应用的发白问题；修复从剪贴板导入登录状态后账号卡片仍显示“未登录”的问题。
- **账号退出清理**：修复退出网易云 / QQ 后，晚到的资料同步把昵称、头像、歌单写回配置导致“未登录仍显示头像”的问题；
  退出时取消在途的资料 / 歌单请求、清空账号歌单和已解析的播放地址，启动时也会清掉没有 Cookie 的残留账号资料。

## 十九、2026-12-27 房间聊天双端插件

- 客户端新增房间聊天扩展点：`PluginContext.registerRoomChat(RoomChatPlugin)`；宿主只在有插件
  注册时显示房间右上角的「聊天」入口和右侧 L4 聊天抽屉（消息列表、快捷短语、输入框、回车发送）；
  `chats` 现在带 `fromId` / `system`，自己的消息按成员 id 对齐。
- 服务端新增插件加载：扫描启动目录的 `plugins/*.jar`（`LMTF_PLUGINS` / `-Dlmtf.plugins` 可覆盖），
  `ServerPluginContext.registerRoomChat(RoomChatHandler)` 可改写 / 丢弃 / 追加聊天消息，提供
  `history` / `onJoin` / `onLeave` / `onRoomClosed` 生命周期回调；没有插件时聊天仍走内置转发。
- 新增 `room-chat-plugin` 子工程，同一个 jar 同时包含客户端和服务端两半：最近 80 条内存历史、
  进离房系统提示、`/help`、`/roll`、`/clear`、300ms 防刷；客户端提供快捷短语。
  构建：`.\gradlew.bat --offline -g .gradle-home :room-chat-plugin:jar`，产物
  `room-chat-plugin/build/libs/room-chat-plugin.jar`，分别放进客户端数据目录和服务端启动目录的
  `plugins/`（详见 docs/PLUGINS.md）。
- 文档：PLUGINS.md 增加双端聊天插件接口、参考实现与安装说明；SERVER.md 增加服务端插件加载、
  `chat` 的 `fromId` / `system` 字段和插件历史说明。

## 二十、2026-12-27 房间聊天改为可切换卡片 / 插件目录调整

- **聊天卡片**：去掉右侧 L4 聊天抽屉和房间头部「聊天」按钮。待播放队列和房间聊天共用左侧同一个
  主卡片位置，由 `RoomCard` 状态切换；聊天输入草稿存在 `AppState.roomChatDraft`，切卡不丢。
- **卡片切换按钮**：队列/聊天卡片右上角新增客户端本体按钮，右下角画小三角表示有二级菜单；
  左键切到下一张卡，右键弹出 Photoshop 工具组式菜单直接选择；只有一张可用卡片（没装聊天插件）时
  不显示该按钮；当前「清空」按钮仍保留在队列卡头部。
- **插件目录**：客户端改为扫描**程序根目录的 `plugins/`**（与 ListenTogether.exe 同级，便携版是解压目录），
  不再使用 `userdata/plugins`；首次启动自动创建并把实际路径显示在 设置 → 关于 → 插件。服务端首次启动
  也自动创建启动目录的 `plugins/` 并写日志，方便直接放 jar。
- 旧客户端日志 `NoClassDefFoundError: app/listentogether/core/plugin/RoomChatPlugin` 的原因是客户端
  jar 还没重新构建、没有新插件接口；新客户端需要重新构建，已放在旧 `userdata/plugins` 的 jar 也要
  移到程序根目录的 `plugins/`。

## 二十一、2026-12-27 每版必须构建并打包

- `AGENTS.md` 新增第 8 条硬规则：凡是会影响可执行程序、服务端或插件的改动，收尾时必须完成构建和
  打包，默认执行 `pwsh tools\package-release.ps1`；版本号按第 5 条不升，直接覆盖当前版本产物。
- 新增 `tools/package-server.ps1`（fatJar + 启动脚本 + Dockerfile + 自带插件的服务端 zip）和
  `tools/package-release.ps1`（便携 zip + MSI + 服务端 zip + dist 文档 + SHA256SUMS）。后者也会同步
  dist 下已经解压的客户端 / 服务端目录：内容相同的文件跳过，被运行中进程占用的文件会列出来提示关闭后重试。
- `createDistributable` 现在会把 `room-chat-plugin.jar` 放进 app image 根目录的 `plugins/`；
  便携 zip 自动带上它；MSI 通过 `packaging/wix/chat-plugin.wxs` 把插件装到安装根目录；
  服务端 zip 自带 `plugins/room-chat-plugin.jar`。
- `package-msi.ps1` 只把 `main.wxs` / `ui.wxf` 交给 jpackage，插件片段单独编译后参与 light 链接。

## 二十二、2026-12-28 1.8.0

- **房间聊天体验与持久化升级**：
  - `RoomChatContent` 重塑聊天气泡、系统消息浅色配色与一体化输入栏；预设短语改为仅在鼠标悬停输入框时弹性浮现于上方，随鼠标灵动微动，且当鼠标朝某颗气泡移动时立刻刹停等待点击（仅真正悬停气泡上才亮悬停态）；
  - 新增 `ChatHistoryStore`（`commonMain`），按「服务器 + 房间口令」将聊天记录持久化到 `chat_history.json`，退出重进或重启不再丢失，自动去重合并；
  - 修复 `RoomChatServerPlugin` 在公共 / 常驻房间无人时误清历史的问题；服务端新增 `GET /api/rooms/{code}/chat/export` 与 Web 控制台一键导出 `.txt`（带 UTF-8 BOM）。
- **服务端通用插件底座（零改服务端扩展）**：
  - 服务端新增通用 `type = "plugin"` WebSocket 房间消息总线（`ServerRoomExtension` + `RoomPluginHost`，未装服务端插件时透明中继）以及插件专属 HTTP 路由 `/api/plugin/<pluginId>/*`（`ServerPluginHttpHandler`）；后续开发新插件只需放 jar 进 `plugins/`，无需修改服务端核心。
- **三个全新第一方插件模块**：
  - `room-interact-plugin`（双端默认打包）：基于通用插件通道实现，右键自己的房间成员胶囊展开二级菜单，向全房触发送爱心 ❤️ / 点赞 👍 / 泼墨水特效；会话级记录已播事件彻底避免切页重播；
  - `mood-backdrop-plugin`（客户端默认打包）：HSV 色相分桶提取封面情绪双色，**仅在舞台页全屏沉浸，其他页面收敛在底部播放胶囊内**，保护浏览页固定视觉搭配；可在设置 → 外观开关与调浓度；
  - `dock-tooltip-plugin`（客户端可选插件，输出到 `dist/optional-plugins/`）：安装后悬停左侧竖坞在右侧弹出名称胶囊，并在设置 → 外观出现开关与延迟项。
- **界面美学与易用性打磨**：
  - 美化 `RoomCardSwitcher`、`MemberPill` 与 `QualitySelector` 弹出菜单；新增 `AppColors.onAccent` 提亮浅色主题主按钮与图标，清除浅色下残留透明白 hover；
  - 舞台页封面加入播放/暂停呼吸缩放，歌词区加入上下柔和羽化遮罩并在 设置 → 外观 → 歌词 新增「当前进度歌词常驻显示灰底方框」开关；
  - `QueueDrawer` 改为标题栏下方 24dp 圆角悬浮岛，不再遮挡右上角窗口控制按钮；
  - 设置 → 外观 新增 **一式（旧版，默认）/ 二式（新版）** 页面转场一键切换；
  - 灵动岛精雕：纯深底 + 极淡内层封面微光、取消本体悬停提亮、保留三根对称音浪、信息卡去进度线（歌手名可在设置中开启）、控制台精调主题粉播放键与 2.5dp 精致进度线；
  - 设置 → 账号卡片底部新增「用户头像来源（网易云 / QQ 音乐）」切换并同步至房间成员胶囊；
  - 发现音乐页右上角改为网易云 ↔ QQ 音乐一键切换发现页，补齐 QQ 音乐推荐歌单与 6 大热榜。


## 二十二、2026-12-28 品牌升级为「同聆屿 · Resonant Fennec」+ 暮月听屿新版图标

- **品牌全套更名**：中文名升级为 **同聆屿**，英文名升级为 **Resonant Fennec**（前代项目代号 `LMTF`）。
  - 客户端主窗口标题、左上角标题栏、关于页、字体预览、房间邀请文案及灵动岛窗口标题全部换装；顶部标题栏左上角嵌入新版 `icon.png`。
  - 数据目录升级为 `%APPDATA%\ResonantFennec` / `~/.resonant-fennec`，首次启动若检测到旧目录 `ListenTogether` 存在配置或插件本地聊天记录，自动做一次非破坏性迁移并保留旧目录回退读取，升级零丢数据。
  - 服务端可执行包与 Docker 镜像升级为 `resonant-fennec-server.jar` / `resonant-fennec-server`，Web 控制台标题、月牙音符 SVG favicon、TOTP 标签及聊天记录导出 `.txt` 同步更新；环境变量和 JVM 属性保持新旧双兼容（`RF_PORT`/`LMTF_PORT`、`RF_HOST`/`LMTF_HOST`、`RF_PLUGINS`/`LMTF_PLUGINS`、`-Drf.config`/`-Dlmtf.config`）。
  - 构建产物与安装器升级为 `ResonantFennec.exe`、`ResonantFennec-<ver>.msi`、`ResonantFennec-windows-x64-<ver>.zip`、`resonant-fennec-server-<ver>.zip`；保留 `app.listentogether` 底层包名与 `LmtfPlugin` / `ServerPlugin` 接口兼容。
- **新版 App 图标（暮月听屿 · Moonlit Isle）**：导出 512×512 无损 `icon.png` 与 7 帧多分辨率 `icon.ico`（16/24/32/48/64/128/256）。


## 二十三、2026-12-31 1.9.1

- **一起听权威队列与精细权限**：
  - 服务端协议升级为权威队列 `queue_v2` + 轻量 `playback` + 原子指令 `room_cmd`（支持队尾入队不去重、当前曲后立即插播、按 `itemId` 跳播与撤回自己点的歌、多房主自动切歌幂等）；
  - 房主新增「允许成员直接点播」独立开关，房间权限开关全面重构为 32×18dp 迷你定制胶囊开关，不再撑高顶部房间卡片。
- **服务端 Web 控制台安全保护**：
  - 内置路径安全入口（`/<安全口令>`）+ 管理员账号/密码（PBKDF2-HMAC-SHA256 加盐加密、HttpOnly Session、防爆破限流），支持控制台在线修改安全设置及 `server.conf` 覆盖重置。
- **冬日落雪季节主题插件与插件管理**：
  - 新增第一方客户端插件 `season-snow-plugin`（默认随便携版与 MSI 打包），在底部播放胶囊上方飘落雪花并覆盖起伏积雪，可在 设置 → 外观 开关与调节雪花密度；
  - 设置 → 关于 → 插件 升级为卡片式独立开关管理，支持单独启用/禁用已加载插件。
- **播放胶囊与列表视觉打磨**：
  - 页面内容自然延伸至悬浮播放胶囊后方，播放胶囊全主题采用 100% 不透明实底防透字并拦截空白区误点；内容区底部采用藏在胶囊背面的 `DstIn` 精准渐隐裁切，彻底消除割裂白边与胶囊底缝漏字。
