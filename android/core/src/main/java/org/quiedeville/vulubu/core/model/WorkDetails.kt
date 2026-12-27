package org.quiedeville.vulubu.core.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The type-specific characteristics of a work (specifications.md § 3.2).
 * Common screens only use the trunk; the "characteristics" block has one
 * variant per type.
 */
sealed interface WorkDetails {
    data class Book(
        val isbn13: String? = null,
        val isbn10: String? = null,
        val authors: List<String> = emptyList(),
        val publisher: String? = null,
        /** The publisher's collection (issue #39); from Open Library's series it may be a story series. */
        val collection: String? = null,
        val pageCount: Int? = null
    ) : WorkDetails {
        /** Where to buy it from an independent bookshop (issue #42). */
        val bookshopLinks: List<BookshopLink> get() = Bookshops.links(isbn13, isbn10)
    }

    data class Film(
        val directors: List<String> = emptyList(),
        val cast: List<String> = emptyList(),
        val countries: List<String> = emptyList(),
        val runtimeMinutes: Int? = null
    ) : WorkDetails

    data class Series(
        val creators: List<String> = emptyList(),
        val cast: List<String> = emptyList(),
        val network: String? = null,
        val firstYear: Int? = null,
        val lastYear: Int? = null,
        val seasonCount: Int? = null,
        val episodeCount: Int? = null,
        val episodeRuntimeMinutes: Int? = null,
        val status: String? = null
    ) : WorkDetails

    companion object {
        fun parse(type: WorkType, json: JsonObject): WorkDetails = when (type) {
            WorkType.BOOK -> Book(
                isbn13 = json.string("isbn13"),
                isbn10 = json.string("isbn10"),
                authors = json.strings("authors"),
                publisher = json.string("publisher"),
                collection = json.string("collection"),
                pageCount = json.int("page_count")
            )
            WorkType.FILM -> Film(
                directors = json.strings("directors"),
                cast = json.strings("cast_members"),
                countries = json.strings("countries"),
                runtimeMinutes = json.int("runtime_minutes")
            )
            WorkType.SERIES -> Series(
                creators = json.strings("creators"),
                cast = json.strings("cast_members"),
                network = json.string("network"),
                firstYear = json.int("first_year"),
                lastYear = json.int("last_year"),
                seasonCount = json.int("season_count"),
                episodeCount = json.int("episode_count"),
                episodeRuntimeMinutes = json.int("episode_runtime_minutes"),
                status = json.string("source_status")
            )
        }

        private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull

        private fun JsonObject.strings(key: String) =
            (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?: emptyList()
    }
}
