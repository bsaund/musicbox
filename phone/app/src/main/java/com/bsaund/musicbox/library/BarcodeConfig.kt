package com.bsaund.musicbox.library

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Parses /Music/.barcode_config: {"570": "Kevin's Favorites/Raffi/Bananaphone", ...}. Bad input gives an empty map. */
object BarcodeConfig {
    fun parse(text: String): Map<Int, String> = try {
        (Json.parseToJsonElement(text) as JsonObject).mapNotNull { (k, v) ->
            val id = k.toIntOrNull() ?: return@mapNotNull null
            id to v.jsonPrimitive.content
        }.toMap()
    } catch (e: Exception) {
        emptyMap()
    }
}
