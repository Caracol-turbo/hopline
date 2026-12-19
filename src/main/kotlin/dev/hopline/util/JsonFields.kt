package dev.hopline.util

import com.google.gson.JsonArray
import com.google.gson.JsonObject

// Field readers for Gson objects, same semantics as PermaLAN's JsonFields.

/** Field [name] as a string if it is a JSON primitive, else null. */
fun JsonObject.str(name: String): String? = get(name)?.takeIf { it.isJsonPrimitive }?.asString

/** Field [name] if it is a JSON object, else null. */
fun JsonObject.obj(name: String): JsonObject? = get(name)?.takeIf { it.isJsonObject }?.asJsonObject

/** Field [name] if it is a JSON array, else null. */
fun JsonObject.arr(name: String): JsonArray? = get(name)?.takeIf { it.isJsonArray }?.asJsonArray
