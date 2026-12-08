package app.listentogether.platform

import java.math.BigInteger
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 网易云 EAPI / weapi 加密。桌面和 Android 都是 JVM，共用这一份；
 * 各自的 `actual` 函数只做一行转发。
 *
 * EAPI 和 DangoMusic 的 NeteasePlayerRequest 使用同一套协议，只加密请求参数，不处理音频文件。
 */
object JvmNeteaseCrypto {

    fun eapiEncode(path: String, json: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest(("nobody$path" + "use" + json + "md5forencrypt").toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        val plain = "$path-36cd479b6b5-$json-36cd479b6b5-$digest"
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec("e82ckenh8dichen8".toByteArray(StandardCharsets.US_ASCII), "AES"),
        )
        return cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02X".format(it.toInt() and 255) }
    }

    /** 网易云二维码登录使用的 weapi（AES-CBC 双重加密 + RSA）。 */
    fun weapiEncode(json: String): String {
        val presetKey = "0CoJUm6Qyw8W8jud"
        val iv = "0102030405060708"
        val modulus = "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e41762" +
            "9ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b42" +
            "4d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7"
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val random = SecureRandom()
        val secKey = (1..16).map { chars[random.nextInt(chars.length)] }.joinToString("")

        fun aes(text: String, key: String): String {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "AES"),
                IvParameterSpec(iv.toByteArray(StandardCharsets.UTF_8)),
            )
            return Base64.getEncoder().encodeToString(cipher.doFinal(text.toByteArray(StandardCharsets.UTF_8)))
        }

        val params = aes(aes(json, presetKey), secKey)
        val reversed = BigInteger(1, secKey.reversed().toByteArray(StandardCharsets.UTF_8))
        val encSecKey = reversed.modPow(BigInteger("010001", 16), BigInteger(modulus, 16))
            .toString(16).padStart(256, '0')
        return "params=${URLEncoder.encode(params, "UTF-8")}&encSecKey=${URLEncoder.encode(encSecKey, "UTF-8")}"
    }
}
