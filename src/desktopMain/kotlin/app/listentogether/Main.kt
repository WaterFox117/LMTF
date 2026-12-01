package app.listentogether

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
import app.listentogether.core.net.Http
import app.listentogether.core.party.FirebasePartyService
import app.listentogether.core.platform.createHttpClient
import app.listentogether.party.DesktopPartyService
import app.listentogether.platform.DesktopAudioEngine
import app.listentogether.platform.DesktopImageLoader
import app.listentogether.platform.DesktopQrRenderer
import app.listentogether.platform.DesktopStorage
import app.listentogether.platform.DpiAwareness
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme
import java.awt.Dimension
import java.awt.Toolkit
import kotlin.math.min
import javax.imageio.ImageIO

fun main() {
    // 必须在任何 AWT / Swing / Compose 窗口之前：显式 Per-Monitor V2。
    // 否则在 125%/150%/175% 缩放或混合 DPI 多屏的电脑上，窗口会被系统放大，
    // 但 Skia 仍按 100% 创建绘制表面，表现为界面只画在左上角一块、其余透明。
    val dpiMode = DpiAwareness.apply()
    val storage = DesktopStorage()
    val http = Http(createHttpClient())
    val images = DesktopImageLoader(http)
    val audio = DesktopAudioEngine()
    val localParty = DesktopPartyService()
    val cloudParty = FirebasePartyService(http, storage)
    val config = ConfigManager(storage).load()
    Log.i("dpi apply=$dpiMode")
    AppColors.apply(AppTheme.fromKey(config.theme))
    val app = AppState(
        storage = storage,
        http = http,
        images = images,
        qrRenderer = DesktopQrRenderer(),
        audio = audio,
        localParty = localParty,
        cloudParty = cloudParty,
        initialConfig = config,
    )

    // 任务栏 / 标题栏图标要在窗口创建时给，事后设置 iconImage 已经晚了。
    val appIcon: BitmapPainter? = runCatching {
        val bytes = object {}.javaClass.getResourceAsStream("/icon.png")?.readBytes() ?: return@runCatching null
        BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap())
    }.getOrNull()

    application {
        // Toolkit.getScreenSize() 已经是逻辑尺寸（Windows 缩放后），不要再除一次 scale。
        val screen = Toolkit.getDefaultToolkit().screenSize
        val windowWidth = min(1200, (screen.width * 0.92).toInt()).coerceAtLeast(760)
        val windowHeight = min(800, (screen.height * 0.90).toInt()).coerceAtLeast(440)
        val windowState = rememberWindowState(
            size = DpSize(windowWidth.dp, windowHeight.dp),
            position = WindowPosition(androidx.compose.ui.Alignment.Center),
        )
        Window(
            onCloseRequest = {
                app.party.leave()
                app.player.release()
                app.flushConfig()
                exitApplication()
            },
            title = "一起听 · Listen Together",
            icon = appIcon,
            state = windowState,
            undecorated = true,
            transparent = true,
            resizable = true,
        ) {
            window.minimumSize = Dimension(820, 520)
            runCatching {
                val icon = ImageIO.read(javaClass.getResourceAsStream("/icon.png"))
                if (icon != null) window.iconImage = icon
            }
            App(
                app = app,
                window = window,
                windowState = windowState,
                onExit = {
                    app.party.leave()
                    app.player.release()
                    app.flushConfig()
                    exitApplication()
                },
            )
        }
    }
}
