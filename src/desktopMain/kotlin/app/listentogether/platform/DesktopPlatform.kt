package app.listentogether.core.platform

import app.listentogether.platform.JvmPlatformSupport
import java.awt.Desktop
import java.net.URI

actual object Platform {
    actual fun openUrl(url: String) {
        runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
                return
            }
        }
        runCatching {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            when {
                os.contains("win") -> ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start()
                os.contains("mac") -> ProcessBuilder("open", url).start()
                else -> ProcessBuilder("xdg-open", url).start()
            }
        }
    }

    actual fun localIpAddress(): String? = JvmPlatformSupport.localIpAddress()

    actual suspend fun publicIpAddress(): String? = JvmPlatformSupport.publicIpAddress()

    actual fun nowEpochMs(): Long = JvmPlatformSupport.nowEpochMs()
}
