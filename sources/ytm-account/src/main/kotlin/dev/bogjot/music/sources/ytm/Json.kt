package dev.bogjot.music.sources.ytm

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Небольшие помощники для разбора ответов YouTube Music (дерево JSON без жёстких моделей). */
internal fun JsonElement.path(vararg keys: String): JsonElement? {
    var current: JsonElement? = this
    for (k in keys) current = (current as? JsonObject)?.get(k) ?: return null
    return current
}

internal fun JsonElement.obj(vararg keys: String): JsonObject? = path(*keys) as? JsonObject

internal fun JsonElement.arr(vararg keys: String): List<JsonElement> = (path(*keys) as? JsonArray)?.toList() ?: emptyList()

internal fun JsonElement.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun JsonElement.str(vararg keys: String): String? = path(*keys)?.string()

/** Текст из {"runs":[{"text":…}]} или {"simpleText":…}. */
internal fun JsonElement?.text(): String? {
    if (this == null) return null
    str("simpleText")?.let { return it }
    val runs = arr("runs")
    if (runs.isEmpty()) return null
    return runs.joinToString("") { it.str("text").orEmpty() }
}

/** Самая большая картинка из {"thumbnails":[…]}. */
internal fun JsonElement?.bestThumbnail(): String? =
    this?.arr("thumbnails")?.lastOrNull()?.str("url")

/** Первый объект с ключом [key] при обходе в глубину. */
internal fun findFirst(element: JsonElement, key: String): JsonObject? = when (element) {
    is JsonObject -> (element[key] as? JsonObject) ?: element.values.firstNotNullOfOrNull { findFirst(it, key) }
    is JsonArray -> element.firstNotNullOfOrNull { findFirst(it, key) }
    else -> null
}

/** Все объекты с ключом [key] (внутрь найденных не заходим). */
internal fun findAll(element: JsonElement, key: String, out: MutableList<JsonObject> = mutableListOf()): List<JsonObject> {
    when (element) {
        is JsonObject -> {
            val found = element[key] as? JsonObject
            if (found != null) out += found else element.values.forEach { findAll(it, key, out) }
        }
        is JsonArray -> element.forEach { findAll(it, key, out) }
        else -> Unit
    }
    return out
}
