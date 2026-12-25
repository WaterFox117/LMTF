package app.listentogether.core.source.qq

import app.listentogether.core.net.long
import app.listentogether.core.net.str
import app.listentogether.core.platform.Platform
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * QQ 音乐 App 扫码登录的续期凭证。
 *
 * 扫码换到的 musickey 大约三天有效；换票（LoginServer.Login）的回包里还带着 refresh_key /
 * refresh_token，可以再换一把新的 musickey，不必重新扫码。这里只保存续期需要的几项。
 */
internal object QqRenewal {
    private const val RENEW_BEFORE_MS = 36L * 60 * 60 * 1000
    private const val UNKNOWN_AGE_MS = 24L * 60 * 60 * 1000
    private val kept = listOf("refresh_key", "refresh_token", "openid", "unionid", "str_musicid")

    /** 从换票回包里挑出续期字段；没有 refresh_key 时返回 null（这种登录续不了）。 */
    fun fields(data: JsonObject): JsonObject? {
        if (data.str("refresh_key").isBlank()) return null
        val now = Platform.nowEpochMs()
        val created = data.long("musickeyCreateTime")
        val lifetime = data.long("keyExpiresIn")
        val expires = if (created > 0 && lifetime > 0) (created + lifetime) * 1000 else 0L
        val validExpires = if (expires in now..now + 7L * 24 * 60 * 60 * 1000) expires else 0L
        return JsonObject(
            buildMap {
                for (name in kept) {
                    val value = data.str(name)
                    if (value.isNotBlank()) put(name, JsonPrimitive(value))
                }
                put("expiresAt", JsonPrimitive(validExpires))
                put("issuedAt", JsonPrimitive(now))
            },
        )
    }

    fun due(fields: JsonObject?): Boolean {
        if (fields == null || fields.str("refresh_key").isBlank()) return false
        val now = Platform.nowEpochMs()
        val expires = fields.long("expiresAt")
        return if (expires > 0) now > expires - RENEW_BEFORE_MS else now > fields.long("issuedAt") + UNKNOWN_AGE_MS
    }

    /** 续期回包可能少带几项 refresh 字段，缺的从旧凭证补上。 */
    fun merge(fresh: JsonObject?, old: JsonObject?): JsonObject? {
        if (fresh == null) return null
        if (old == null) return fresh
        return JsonObject(buildMap {
            for ((key, value) in old) put(key, value)
            for ((key, value) in fresh) put(key, value)
        })
    }
}
