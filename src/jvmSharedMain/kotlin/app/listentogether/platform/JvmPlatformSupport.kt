package app.listentogether.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

/**
 * 桌面 / Android 共用的平台小工具：局域网地址、公网地址、当前时间。
 *
 * 两端的差别只在 `openUrl`（AWT Desktop / Android Intent），其余用同一套 JDK API，
 * 所以放在 jvmShared 里，避免 Android 再抄一遍网卡枚举逻辑。
 */
object JvmPlatformSupport {

    fun localIpAddress(): String? = runCatching {
        val candidates = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .filter {
                val n = it.name.lowercase()
                !n.contains("wsl") && !n.contains("vethernet") && !n.contains("vmware") &&
                    !n.contains("vmnet") && !n.contains("virtualbox") && !n.contains("hyper-v") &&
                    !n.contains("tailscale") && !n.contains("radmin") && !n.contains("docker") &&
                    !n.contains("br-") && !n.startsWith("本地连接*")
            }
            .flatMap { iface -> iface.inetAddresses.toList().filterIsInstance<Inet4Address>().map { iface to it } }
            .filter { (_, addr) -> addr.isSiteLocalAddress }
        val preferred = candidates.firstOrNull { (iface, _) ->
            val n = iface.name.lowercase()
            n.contains("wlan") || n.contains("wi-fi") || n.contains("wifi") ||
                n.contains("ethernet") || n.contains("以太网") || n.startsWith("eth") || n.startsWith("en")
        }
        (preferred ?: candidates.firstOrNull())?.second?.hostAddress
    }.getOrNull()

    suspend fun publicIpAddress(): String? = withContext(Dispatchers.IO) {
        val endpoints = listOf(
            "https://ifconfig.me/ip",
            "https://api.ipify.org",
            "https://myip.ipip.net",
        )
        for (endpoint in endpoints) {
            val result = runCatching {
                val conn = URL(endpoint).openConnection()
                conn.connectTimeout = 4000
                conn.readTimeout = 4000
                conn.setRequestProperty("User-Agent", "curl/8.0")
                val text = conn.getInputStream().bufferedReader().use { it.readText().trim() }
                Regex("""\d{1,3}(?:\.\d{1,3}){3}""").find(text)?.value
            }.getOrNull()
            if (!result.isNullOrBlank()) return@withContext result
        }
        null
    }

    fun nowEpochMs(): Long = System.currentTimeMillis()
}
