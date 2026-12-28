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
        /** The publisher's collection (issue #39): from Open Library, maybe a story series. */
        val collection: String? = null,
        val pageCount: Int? = null,
        /** Issue #24: the form (`novel`, `essay`…), as [BookKind.apiValue]. */
        val kind: String? = null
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

    /** Issue #17: an online video; its thumbnail is the platform's link. */
    data class Video(
        val platform: String? = null,
        val videoId: String? = null,
        val url: String? = null,
        val channel: String? = null,
        val durationSeconds: Int? = null,
        val publishedOn: String? = null,
        val thumbnailUrl: String? = null,
        /** Set when the platform no longer shows the video (deleted or private). */
        val unavailableAt: String? = null
    ) : WorkDetails {
        val platformName: String?
            get() = when (platform) {
                "youtube" -> "YouTube"
                "vimeo" -> "Vimeo"
                "dailymotion" -> "Dailymotion"
                else -> null
            }

        /** "1:02:03" or "3:33". */
        val durationText: String?
            get() = durationSeconds?.takeIf { it > 0 }?.let { total ->
                val (h, m, s) = Triple(total / 3600, total / 60 % 60, total % 60)
                if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
            }
    }

    /** Issue #78: a show; its performances and their venues are stored apart (Room). */
    data class Show(
        /** `theatre`, `concert`, `dance`, `opera`, `musical`, `comedy`, `circus`, `puppetry`, `other`. */
        val kind: String? = null,
        val playwrights: List<String> = emptyList(),
        val directors: List<String> = emptyList(),
        val cast: List<String> = emptyList(),
        val performers: List<String> = emptyList(),
        val openingActs: List<String> = emptyList(),
        val company: String? = null,
        val durationMinutes: Int? = null,
        /** The URL of the show's page: organiser, agenda, ticketing. */
        val url: String? = null,
        val datatourismeUuid: String? = null,
        /** Who published the DATAtourisme record, to credit (Etalab licence). */
        val datatourismeProducer: String? = null
    ) : WorkDetails

    companion object {
        fun parse(type: WorkType, json: JsonObject): WorkDetails = when (type) {
            WorkType.BOOK -> Book(
                isbn13 = json.string("isbn13"),
                isbn10 = json.string("isbn10"),
                authors = json.strings("authors"),
                publisher = json.string("publisher"),
                collection = json.string("collection"),
                pageCount = json.int("page_count"),
                kind = json.string("kind")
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
            WorkType.VIDEO -> Video(
                platform = json.string("platform"),
                videoId = json.string("video_id"),
                url = json.string("url"),
                channel = json.string("channel"),
                durationSeconds = json.int("duration_seconds"),
                publishedOn = json.string("published_on"),
                thumbnailUrl = json.string("thumbnail_url"),
                unavailableAt = json.string("unavailable_at")
            )
            WorkType.SHOW -> Show(
                kind = json.string("kind"),
                playwrights = json.strings("playwrights"),
                directors = json.strings("directors"),
                cast = json.strings("cast_members"),
                performers = json.strings("performers"),
                openingActs = json.strings("opening_acts"),
                company = json.string("company"),
                durationMinutes = json.int("duration_minutes"),
                url = json.string("url"),
                datatourismeUuid = json.string("datatourisme_uuid"),
                datatourismeProducer = json.string("datatourisme_producer")
            )
        }

        private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull

        private fun JsonObject.strings(key: String) =
            (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?: emptyList()
    }
}
