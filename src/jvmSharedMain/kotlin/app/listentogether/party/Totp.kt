package app.listentogether.party

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
private const val TOTP_PERIOD_SECONDS = 30L

/** 客户端侧 TOTP：拿到服务端下发的密钥后，本地按时间步算 6 位码，不再需要手机验证器参与。 */
fun totpCode(secretBase32: String, epochSeconds: Long = System.currentTimeMillis() / 1000): String {
    val key = runCatching { secretBase32.decodeBase32() }.getOrNull() ?: return ""
    return hotp(key, epochSeconds / TOTP_PERIOD_SECONDS)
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
