package org.json

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser

// Substituto do org.json do Android, só para os testes no computador (o Android já traz o
// org.json; a JVM não). Implementa apenas os métodos que o app usa, com o Gson por baixo.

class JSONObject(private val o: JsonObject) {
    constructor(text: String) : this(JsonParser.parseString(text).asJsonObject)

    private fun el(k: String): JsonElement? = o.get(k)?.takeIf { it !is JsonNull }
    fun isNull(k: String) = el(k) == null
    fun optBoolean(k: String) = el(k)?.let { runCatching { it.asBoolean }.getOrNull() } ?: false
    fun optLong(k: String) = el(k)?.let { runCatching { it.asLong }.getOrNull() } ?: 0L
    fun optDouble(k: String, def: Double) = el(k)?.let { runCatching { it.asDouble }.getOrNull() } ?: def
    fun optString(k: String) = el(k)?.let { if (it.isJsonPrimitive) it.asString else it.toString() } ?: ""
    fun optJSONObject(k: String) = el(k)?.takeIf { it.isJsonObject }?.let { JSONObject(it.asJsonObject) }
    fun optJSONArray(k: String) = el(k)?.takeIf { it.isJsonArray }?.let { JSONArray(it.asJsonArray) }
}

class JSONArray(private val a: JsonArray) {
    constructor(text: String) : this(JsonParser.parseString(text).asJsonArray)

    fun length() = a.size()
    fun optJSONObject(i: Int) = a.get(i).takeIf { it.isJsonObject }?.let { JSONObject(it.asJsonObject) }
}
