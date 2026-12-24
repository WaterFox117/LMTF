package app.listentogether.server

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
private const val TOTP_PERIOD_SECONDS = 30L

/** 生成 20 字节随机密钥（160 bit，RFC 4226 推荐）并转成 Base32，适配所有手机验证器。 */
fun generateTotpSecret(): String {
    val bytes = ByteArray(20)
    SecureRandom().nextBytes(bytes)
    return bytes.toBase32()
}

/** 计算当前时间步的 6 位 TOTP。 */
fun totpCode(secretBase32: String, epochSeconds: Long = System.currentTimeMillis() / 1000): String {
    val key = runCatching { secretBase32.decodeBase32() }.getOrNull() ?: return ""
    return hotp(key, epochSeconds / TOTP_PERIOD_SECONDS)
}

/** 校验 6 位 TOTP；默认允许前后各 1 个时间步（±30 秒）容忍手机时钟偏差。 */
fun verifyTotp(
    secretBase32: String,
    code: String,
    nowSeconds: Long = System.currentTimeMillis() / 1000,
    window: Int = 1,
): Boolean {
    if (!code.matches(Regex("\\d{6}"))) return false
    val key = runCatching { secretBase32.decodeBase32() }.getOrNull() ?: return false
    val step = nowSeconds / TOTP_PERIOD_SECONDS
    for (offset in -window..window) {
        if (constantTimeEquals(hotp(key, step + offset), code)) return true
    }
    return false
}

private fun hotp(key: ByteArray, counter: Long): String {
    val message = ByteArray(8)
    for (i in 0 until 8) {
        message[7 - i] = (counter ushr (i * 8)).toByte()
    }
    val mac = Mac.getInstance("HmacSHA1")
    mac.init(SecretKeySpec(key, "HmacSHA1"))
    val digest = mac.doFinal(message)
    val offset = digest[digest.size - 1].toInt() and 0x0F
    val binary = ((digest[offset].toInt() and 0x7F) shl 24) or
        ((digest[offset + 1].toInt() and 0xFF) shl 16) or
        ((digest[offset + 2].toInt() and 0xFF) shl 8) or
        (digest[offset + 3].toInt() and 0xFF)
    return (binary % 1_000_000).toString().padStart(6, '0')
}

private fun constantTimeEquals(a: String, b: String): Boolean {
    if (a.length != b.length) return false
    var diff = 0
    for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
    return diff == 0
}

private fun ByteArray.toBase32(): String {
    val out = StringBuilder((size * 8 + 4) / 5)
    var buffer = 0
    var bits = 0
    for (byte in this) {
        buffer = (buffer shl 8) or (byte.toInt() and 0xFF)
        bits += 8
        while (bits >= 5) {
            bits -= 5
            out.append(BASE32_ALPHABET[(buffer shr bits) and 0x1F])
        }
    }
    if (bits > 0) out.append(BASE32_ALPHABET[(buffer shl (5 - bits)) and 0x1F])
    return out.toString()
}

private fun String.decodeBase32(): ByteArray {
    val clean = trim().replace(" ", "").replace("-", "").replace("=", "").uppercase()
    if (clean.isEmpty()) return ByteArray(0)
    val out = ArrayList<Byte>(clean.length * 5 / 8)
    var buffer = 0
    var bits = 0
    for (ch in clean) {
        val value = BASE32_ALPHABET.indexOf(ch)
        require(value >= 0) { "无效的 Base32 字符：$ch" }
        buffer = (buffer shl 5) or value
        bits += 5
        if (bits >= 8) {
            bits -= 8
            out.add(((buffer shr bits) and 0xFF).toByte())
        }
    }
    return out.toByteArray()
}
