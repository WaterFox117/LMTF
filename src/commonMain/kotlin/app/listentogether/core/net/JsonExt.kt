package app.listentogether.core.net

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

fun JsonElement?.objOrNull(): JsonObject? = (this as? JsonObject)
fun JsonElement?.arrOrNull(): JsonArray? = (this as? JsonArray)
fun JsonElement?.primitiveOrNull(): JsonPrimitive? = (this as? JsonPrimitive)

fun JsonObject.str(key: String): String =
    (this[key] as? JsonPrimitive)?.contentOrNull ?: ""

fun JsonObject.long(key: String, default: Long = 0L): Long =
    (this[key] as? JsonPrimitive)?.longOrNull ?: default

fun JsonObject.int(key: String, default: Int = 0): Int = long(key, default.toLong()).toInt()

fun JsonObject.bool(key: String, default: Boolean = false): Boolean =
    (this[key] as? JsonPrimitive)?.booleanOrNull ?: default

fun JsonObject.obj(key: String): JsonObject? = (this[key] as? JsonObject)

fun JsonObject.arr(key: String): JsonArray? = (this[key] as? JsonArray)

fun JsonArray.objects(): List<JsonObject> = mapNotNull { it as? JsonObject }

fun JsonArray.strings(): List<String> = mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
