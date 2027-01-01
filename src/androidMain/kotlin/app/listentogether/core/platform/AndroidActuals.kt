package app.listentogether.core.platform

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.text.font.FontFamily
import app.listentogether.platform.AndroidApp
import app.listentogether.platform.JvmHttpClient
import app.listentogether.platform.JvmNeteaseCrypto
import app.listentogether.platform.JvmPlatformSupport
import io.ktor.client.HttpClient

actual fun createHttpClient(): HttpClient = JvmHttpClient.create()

actual fun neteaseEapiEncode(path: String, json: String): String = JvmNeteaseCrypto.eapiEncode(path, json)

actual fun neteaseWeapiEncode(json: String): String = JvmNeteaseCrypto.weapiEncode(json)

actual object Platform {
    actual fun openUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            AndroidApp.context.startActivity(intent)
        }
    }

    actual fun localIpAddress(): String? = JvmPlatformSupport.localIpAddress()

    actual suspend fun publicIpAddress(): String? = JvmPlatformSupport.publicIpAddress()

    actual fun nowEpochMs(): Long = JvmPlatformSupport.nowEpochMs()

    actual fun availableFontFamilies(): List<String> = emptyList()

    actual fun fontFamily(name: String): FontFamily? = null

    actual fun chooseDirectory(title: String, initialPath: String): String? = null
}
