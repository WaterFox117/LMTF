package app.listentogether.core.platform

/** 网易云 EAPI 的 AES/MD5 加密（JVM/Android 都能实现，放在平台层避免 commonMain 引用 javax.crypto）。 */
expect fun neteaseEapiEncode(path: String, json: String): String

/** 网易云网页端 weapi 加密（二维码登录用）。 */
expect fun neteaseWeapiEncode(json: String): String
