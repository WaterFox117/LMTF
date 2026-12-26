# AGENTS.md · 本项目的协作规则

> 用户（Fox）在 2026-12-08 明确立下的规则。后续所有会话、所有分支都按这里执行；
> 与旧文档冲突时以本文为准，产品/视觉细节以 [docs/DESIGN.md](docs/DESIGN.md) 为准。

## 一、八条硬规则

1. **不要请求审批**。会话策略是「从不询问用户」，需要权限的操作直接做，不要弹审批、
   不要因为怕越权而停下来问。做完在回复里说清楚改了什么即可。
2. **少测试，测试交给我**。不要主动跑单元测试、UI 测试、冒烟播放、真机安装这类耗时验证；
   编译只确认能通过。需要人工确认的（外观、触摸手感、真机行为）写清「请你在手机上验证 X」，
   由用户自己测。只有编译失败、必须拿到错误信息时才去跑测试 / 冒烟；构建和打包按第 8 条做。
3. **不重复造轮子**。优先用成熟开源方案：音频 Media3 ExoPlayer、二维码 ZXing、
   HTTP Ktor、序列化 kotlinx。项目里已有实现的（房间同步协议、主题系统）
   直接复用/下沉，不要为平台再写一份。图片加载在 common 侧只是一个 `suspend load(url)`，
   Android 直接用系统 `BitmapFactory` + 内存 LRU（和桌面用 Skia 解码对称），不为这一个函数
   引入整套图片库。新增依赖要记进 `THIRD_PARTY_NOTICES.md`。
4. **外观改动先过设计**。任何会影响界面的功能，先按 [docs/DESIGN.md](docs/DESIGN.md) 的三条硬规则做
   设计取舍（玻璃只给功能层、一屏一个焦点、一个强调色），再写代码。手机端不能照搬桌面尺寸：
   按触摸目标 ≥ 48dp、系统安全区、单手可达、竖屏优先重新排布；宁可少一个装饰，不要多一层廉价玻璃。
5. **改进不升版本号**。已有功能的效果/交互改进，直接顶掉当前版本号重新构建，不单独升小版本。
   只有对外发布新能力（例如 Android 版首次发布）才升版本，并同步
   `build.gradle.kts`、`core/BuildInfo.kt`、`README.md`、`docs/PROGRESS.md` 四处。
6. **分支纪律**。`main` 只保证桌面版干净、可构建、可发布；Android 相关代码只在 `android` 分支。
   两个分支共享 `commonMain`，差异只允许出现在各自平台层（`desktopMain` / `androidMain`）。
   **改之前先判断改动属于哪边**：桌面端（`desktopMain`、灵动岛、打包、发布脚本）、`commonMain`、
   `jvmSharedMain`、`server/` 的改动都归 `main`；只有 `androidMain`（以及 Android 构建配置 / 资源）
   的改动才归 `android`。共享代码先落 `main`，再同步到 `android`。
   发版、打 tag、推 Release 前先确认发布的是 `main` 上的桌面版，不要从 `android` 分支发 Windows 版本。
7. **默认主题固定为浅色**。`AppConfig.theme` 的默认值、`AppTheme.fromKey` 的兜底和文档里的默认说明都必须是
   `LIGHT`；除非用户明确要求，不要修改默认主题，也不要写任何自动迁移/自动切换主题的启动逻辑。
   用户在设置里保存过的主题保持原样。
8. **改完必须构建并打包新版**。只要改动会影响可执行程序、服务端或插件（不仅限界面），收尾时必须实际
   完成构建和打包，不能只停在校验编译：
   - 默认跑 `pwsh tools\package-release.ps1`，产出 `dist\ListenTogether-windows-x64-<version>.zip`、
     `dist\ListenTogether-<version>.msi`、`dist\lmtf-server-<version>.zip`，并同步 dist 里的文档副本、
     现有解压目录和 `dist\SHA256SUMS.txt`；
   - 版本号按第 5 条不升，直接覆盖当前版本产物；`room-chat-plugin` 要重新构建，并确认客户端程序根目录
     的 `plugins/` 和服务端发布包根目录的 `plugins/` 都带上了最新 jar；
   - 如果目标文件正被运行中的客户端 / 服务端占用导致无法覆盖，不要杀进程或静默跳过：先完成其余构建
     和打包，在回复里明确写出哪些产物已更新、哪些因被占用需要关闭后重试。
   测试仍然按第 2 条交给用户；构建和打包不是可选验证，每次都要做。

## 二、工程约束（实现时必须遵守）

- `commonMain` 不出现 `java.*`、`javax.*`、AWT/Swing、Skiko 桌面 API；平台差异用 `expect/actual`
  或 `core/platform` 里的接口收敛。
- 颜色、字号、圆角、间距只从 `ui/theme` 取，不硬编码；例外只有 DESIGN.md 列出的装饰性深色。
- 新页面/新组件先在 `commonMain/ui` 里做成可复用组件，再由各平台壳层装配，不要把业务写进平台层。
- 数据目录、缓存、日志都走 `Storage` 接口；Android 用 `Context.filesDir`，不要写到外部存储。
- 提交信息沿用现有风格：`feat(scope): …` / `fix(scope): …` / `docs: …`，一次提交只做一件事。

## 三、上下文入口

- 现状、为什么、下一步：[docs/PROGRESS.md](docs/PROGRESS.md)
- 分层与协议：[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
- 视觉规范：[docs/DESIGN.md](docs/DESIGN.md)
- 插件接口：[docs/PLUGINS.md](docs/PLUGINS.md)

## 四、构建备忘（Windows 本机）

```powershell
# 桌面：Gradle 在本机 tools/，依赖缓存在工程内 .gradle-home
.\gradlew.bat --offline -g .gradle-home compileKotlinDesktop

# 新版完整打包（便携 zip + MSI + 服务端 zip + dist 文档 + SHA256SUMS）
pwsh tools\package-release.ps1

# 只重建某一部分时（仍属于新版打包）：
pwsh tools\package-portable.ps1
pwsh tools\package-msi.ps1
pwsh tools\package-server.ps1
.\gradlew.bat --offline -g .gradle-home :room-chat-plugin:jar

# Android：需要 ANDROID_HOME / local.properties 指向 SDK
.\gradlew.bat -g .gradle-home :assembleDebug
```

不要用 `java -jar` 验证桌面 UI（DPI 问题，见 PROGRESS.md 第六节）。
