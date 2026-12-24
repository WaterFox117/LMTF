package app.listentogether.party

import app.listentogether.core.Storage
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 房主 TOTP 密钥的本地加密缓存。
 *
 * 首次通过手机验证器验证后，服务端会把密钥下发给成功绑定房主身份的这台客户端；
 * 这里用本地随机 AES-256 密钥做 AES-GCM 加密后写进 `totp_vault.json`，
 * 之后加入同一房间直接本地算 6 位码，不再要求用户输入。
 */
class TotpVault(private val storage: Storage) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())

    fun get(scope: String): String? = runCatching {
        val payload = loadEntries()[scope] ?: return null
        val parts = payload.split(':')
        if (parts.size != 2) return null
        val iv = Base64.getDecoder().decode(parts[0])
        val cipher = Base64.getDecoder().decode(parts[1])
        val key = loadKey() ?: return null
        val decoder = Cipher.getInstance("AES/GCM/NoPadding")
        decoder.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        String(decoder.doFinal(cipher), Charsets.UTF_8)
    }.getOrNull()

    fun put(scope: String, secret: String) {
        runCatching {
            val key = ensureKey() ?: return
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val encoder = Cipher.getInstance("AES/GCM/NoPadding")
            encoder.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val encrypted = encoder.doFinal(secret.toByteArray(Charsets.UTF_8))
            val entries = loadEntries()
            entries[scope] = Base64.getEncoder().encodeToString(iv) + ":" +
                Base64.getEncoder().encodeToString(encrypted)
            saveEntries(entries)
        }
    }

    fun remove(scope: String) {
        runCatching {
            val entries = loadEntries()
            if (entries.remove(scope) != null) saveEntries(entries)
        }
    }

    private fun loadEntries(): MutableMap<String, String> {
        val raw = storage.readText(VAULT_FILE) ?: return mutableMapOf()
        return runCatching {
            json.decodeFromString(mapSerializer, raw).toMutableMap()
        }.getOrDefault(mutableMapOf())
    }

    private fun saveEntries(entries: Map<String, String>) {
        runCatching { storage.writeText(VAULT_FILE, json.encodeToString(mapSerializer, entries)) }
    }

    private fun loadKey(): SecretKey? {
        val raw = storage.readText(KEY_FILE)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val bytes = runCatching { Base64.getDecoder().decode(raw) }.getOrNull() ?: return null
        if (bytes.size != 32) return null
        return SecretKeySpec(bytes, "AES")
    }

    private fun ensureKey(): SecretKey? {
        loadKey()?.let { return it }
        val generated = runCatching {
            val generator = KeyGenerator.getInstance("AES")
            generator.init(256)
            generator.generateKey()
        }.getOrNull() ?: return null
        val encoded = Base64.getEncoder().encodeToString(generated.encoded)
        runCatching { storage.writeText(KEY_FILE, encoded) }
        return generated
    }

    private companion object {
        const val KEY_FILE = "totp_key.txt"
        const val VAULT_FILE = "totp_vault.json"
    }
}
