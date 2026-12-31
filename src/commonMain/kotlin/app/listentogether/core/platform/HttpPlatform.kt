package app.listentogether.core.platform

import androidx.compose.ui.text.font.FontFamily
import io.ktor.client.HttpClient

expect fun createHttpClient(): HttpClient

expect object Platform {
    fun openUrl(url: String)
    fun localIpAddress(): String?
    suspend fun publicIpAddress(): String?
    fun nowEpochMs(): Long

    /** 当前系统里可选的字体家族名；空列表表示平台暂不支持列出。 */
    fun availableFontFamilies(): List<String>

    /** 按字体家族名创建字体；找不到或名字为空返回 null。 */
    fun fontFamily(name: String): FontFamily?

    /** 弹出系统目录选择器；取消或平台不支持返回 null。 */
    fun chooseDirectory(title: String, initialPath: String = ""): String?
}
