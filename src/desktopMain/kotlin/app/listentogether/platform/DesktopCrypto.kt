package app.listentogether.core.platform

import app.listentogether.platform.JvmNeteaseCrypto

actual fun neteaseEapiEncode(path: String, json: String): String = JvmNeteaseCrypto.eapiEncode(path, json)

actual fun neteaseWeapiEncode(json: String): String = JvmNeteaseCrypto.weapiEncode(json)
