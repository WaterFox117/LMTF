package app.listentogether.core.platform

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import app.listentogether.platform.JvmPlatformSupport
import java.awt.Desktop
import java.awt.GraphicsEnvironment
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

    actual fun availableFontFamilies(): List<String> = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment()
            .availableFontFamilyNames
            .asSequence()
            .filter { it.isNotBlank() && !it.startsWith("@") }
            .distinct()
            .sortedBy { it.lowercase() }
            .toList()
    }.getOrDefault(emptyList())

    @OptIn(ExperimentalTextApi::class)
    actual fun fontFamily(name: String): FontFamily? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        return runCatching { FontFamily(clean) }.getOrNull()
    }

    actual fun chooseDirectory(title: String, initialPath: String): String? = runCatching {
        var chosen: String? = null
        val openDialog = Runnable {
            runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
            val start = initialPath.trim().takeIf { it.isNotBlank() }?.let { java.io.File(it) }?.takeIf { it.isDirectory }
            val chooser = javax.swing.JFileChooser(start).apply {
                dialogTitle = title
                fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
                isAcceptAllFileFilterUsed = false
            }
            if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                chosen = chooser.selectedFile?.absolutePath
            }
        }
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            openDialog.run()
        } else {
            javax.swing.SwingUtilities.invokeAndWait(openDialog)
        }
        chosen
    }.getOrNull()
}
