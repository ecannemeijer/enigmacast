package com.enigmacast.domain.trailer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** `results` of TMDB `/movie/{id}/videos` and `/tv/{id}/videos`. */
object TrailerJson {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(body: String?): List<TrailerClip> {
        val root = body?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return emptyList()
        return (root["results"] as? JsonArray).orEmpty().mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val id = row.s("key") ?: return@mapNotNull null
            TrailerClip(
                videoId = id,
                name = row.s("name").orEmpty(),
                site = row.s("site").orEmpty(),
                type = row.s("type").orEmpty(),
                language = row.s("iso_639_1").orEmpty(),
                country = row.s("iso_3166_1").orEmpty(),
                official = row.b("official") == true,
                publishedAt = row.s("published_at").orEmpty(),
                size = row.i("size") ?: 0,
            )
        }
    }

    private fun JsonObject.s(key: String) =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }

    private fun JsonObject.i(key: String) = (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.b(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
        ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
}
