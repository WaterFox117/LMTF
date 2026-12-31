package app.listentogether

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.rememberWindowState
import app.listentogether.core.AppState
import app.listentogether.core.ConfigManager
import app.listentogether.core.Log
import app.listentogether.core.Startup
import app.listentogether.core.net.Http
import app.listentogether.core.platform.createHttpClient
import app.listentogether.island.DynamicIslandWindow
import app.listentogether.party.ServerPartyService
import app.listentogether.platform.DesktopAudioEngine
import app.listentogether.platform.DesktopImageLoader
import app.listentogether.platform.DesktopPluginLoader
import app.listentogether.platform.ZxingQrRenderer
import app.listentogether.platform.DesktopStorage
import app.listentogether.platform.DpiAwareness
import app.listentogether.platform.JnaBootstrap
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme
import java.awt.Dimension
import java.awt.Frame
import java.awt.Toolkit
import kotlin.math.min
import javax.imageio.ImageIO

fun main() {
    Startup.mark("main")
    // Windows 高 DPI 的关键一步，必须在任何 AWT 类加载之前：
    // JDK 会把 AWT 组件尺寸换算成"逻辑单位"（175% 时 1200 物理像素的窗口报 686），
    // 而 Compose/Skiko 是按组件的 width/height 直接建 Skia 绘制表面（不再乘缩放），
    // 于是布局按 1.75 排、表面却只有 1.0 大，界面只画在左上角 1/1.75 的区域。
    // 关掉 AWT 自己的缩放，让组件尺寸 = 设备像素，缩放交给 App 里的 Compose density。
    if (System.getProperty("os.name").orEmpty().startsWith("Windows")) {
        System.setProperty("sun.java2d.uiScale", "1")
    }
    // JNA 会把自己的 jnidispatch.dll 解压到临时目录；TEMP 不可写时整条 JNA 都失效，
    // 亚克力和 DPI 探测就全没了。必须赶在任何 JNA 类初始化之前定好目录。
    // 先建 storage 只是为了让日志有落盘 sink，它不碰 AWT/JNA。
    val storage = DesktopStorage()
    JnaBootstrap.ensureTmpDir()
    // 必须在任何 AWT / Swing / Compose 窗口之前：显式 Per-Monitor V2。
    // 否则在 125%/150%/175% 缩放或混合 DPI 多屏的电脑上，窗口会被系统放大，
    // 但 Skia 仍按 100% 创建绘制表面，表现为界面只画在左上角一块、其余透明。
    val dpiMode = DpiAwareness.apply()
    val http = Http(createHttpClient())
    val config = ConfigManager(storage).load()
    if (config.cacheDir.isNotBlank()) storage.setCacheDir(config.cacheDir)
    val images = DesktopImageLoader(http, storage)
    val audio = DesktopAudioEngine()
    val serverParty = ServerPartyService(storage)
    // 诊断：jar 方式跑时 java.exe 的 manifest 决定进程 DPI 感知，应用内无法覆盖；
    // 打包版 exe 由 jpackage 启动器带 Per-Monitor V2 manifest，所以两者的高 DPI 表现可能不同。
    Log.i(
        "dpi apply=$dpiMode awareness=${DpiAwareness.processAwareness()} systemDpi=${DpiAwareness.systemDpi()} " +
            "runtime=${System.getProperty("java.vm.name")} ${System.getProperty("java.version")} " +
            "jarMode=${System.getProperty("jpackage.app-path").isNullOrBlank()}",
    )
    AppColors.apply(AppTheme.fromKey(config.theme))
    AppColors.applyFont(config.fontFamily)
    Startup.mark("config")
    // 第三方插件：放到后台线程扫描，别拖慢首帧；加载完再把处理器交给音频引擎
    val plugins = app.listentogether.core.plugin.PluginManager().apply {
        setDisabledPlugins(config.disabledPlugins.toSet())
    }
    Thread({
        runCatching {
            val dir = DesktopPluginLoader.pluginsDir()
            val count = DesktopPluginLoader.load(plugins, dir, app.listentogether.core.BuildInfo.VERSION)
            audio.setAudioProcessors(plugins.audioProcessors())
            Log.i("plugin 目录=${dir.absolutePath} 已加载=$count")
            Startup.mark("plugins")
        }.onFailure { Log.e("plugin 扫描失败", it) }
    }, "plugin-loader").apply { isDaemon = true }.start()
    val app = AppState(
        storage = storage,
        http = http,
        images = images,
        qrRenderer = ZxingQrRenderer(),
        audio = audio,
        serverParty = serverParty,
        initialConfig = config,
        plugins = plugins,
    )
    Startup.mark("state")

    // 任务栏 / 标题栏图标要在窗口创建时给，事后设置 iconImage 已经晚了。
    val appIcon: BitmapPainter? = runCatching {
        val bytes = object {}.javaClass.getResourceAsStream("/icon.png")?.readBytes() ?: return@runCatching null
        BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap())
    }.getOrNull()

    // 上面的 uiScale=1 之后 AWT 不再提供缩放，这里自己量一次显示器缩放，交给 Compose 的 density。
    // 三条来源取最大值兜底：个别机器（打包版）JNA 可能没加载起来，只剩 Toolkit 这条。
    val uiScale = run {
        val fromToolkit = runCatching { Toolkit.getDefaultToolkit().screenResolution / 96f }.getOrDefault(1f)
        val candidates = listOf(DpiAwareness.monitorScaleFactor(), DpiAwareness.systemDpi() / 96f, fromToolkit)
        candidates.maxOrNull()?.takeIf { it > 1.05f } ?: 1f
    }

    application {
        // AWT 现在是设备像素：screenSize 和窗口尺寸都按 1200dp * scale 直接算。
        val screen = Toolkit.getDefaultToolkit().screenSize
        val windowWidth = min((1200 * uiScale).toInt(), (screen.width * 0.92).toInt()).coerceAtLeast(760)
        val windowHeight = min((800 * uiScale).toInt(), (screen.height * 0.90).toInt()).coerceAtLeast(440)
        val windowState = rememberWindowState(
            // 窗口这一层 density 还是 1.0（uiScale=1），所以这里的 dp 值就是设备像素。
            // App 内部会再把 LocalDensity 设成 uiScale，于是布局按 1200dp 排。
            size = DpSize(windowWidth.dp, windowHeight.dp),
            position = WindowPosition(androidx.compose.ui.Alignment.Center),
        )
        // 灵动岛是第二个窗口，需要主窗口的 AWT 句柄才能「点一下回来」；
        // 主窗口要等第一帧组合后才存在，所以这里先放个空位。
        val mainWindow = remember { mutableStateOf<ComposeWindow?>(null) }
        Window(
            onCloseRequest = {
                app.party.leave()
                app.player.release()
                app.flushConfig()
                exitApplication()
            },
            title = "同聆屿 · Resonant Fennec",
            icon = appIcon,
            state = windowState,
            undecorated = true,
            transparent = true,
            resizable = true,
        ) {
            SideEffect { mainWindow.value = window }
            // WindowState.isMinimized 由 Compose 维护，但任务栏最小化不一定同步过来；
            // 自己再挂一个监听，保证「从任务栏最小化」也能触发灵动岛。
            DisposableEffect(window) {
                val listener = java.awt.event.WindowStateListener { event ->
                    windowState.isMinimized = (event.newState and Frame.ICONIFIED) != 0
                }
                window.addWindowStateListener(listener)
                onDispose { window.removeWindowStateListener(listener) }
            }
            window.minimumSize = Dimension((820 * uiScale).toInt(), (520 * uiScale).toInt())
            runCatching {
                val icon = ImageIO.read(javaClass.getResourceAsStream("/icon.png"))
                if (icon != null) window.iconImage = icon
            }
            App(
                app = app,
                window = window,
                windowState = windowState,
                uiScale = uiScale,
                onExit = {
                    app.party.leave()
                    app.player.release()
                    app.flushConfig()
                    exitApplication()
                },
            )
        }
        // 播放时最小化主窗口 → 屏幕顶部出现灵动岛（可在设置里关闭）
        mainWindow.value?.let { host ->
            DynamicIslandWindow(
                app = app,
                mainWindow = host,
                uiScale = uiScale,
                minimized = windowState.isMinimized,
            )
        }
    }
}





