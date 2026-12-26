package org.quiedeville.vulubu.core.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/* Social, profile and admin shapes of the API (specifications.md § 5). */

@Serializable
data class AuthorDto(val pseudo: String, @SerialName("avatar_url") val avatarUrl: String? = null)

/** Someone's entry as others see it (no tags). */
@Serializable
data class SharedEntryDto(
    val id: String,
    val author: AuthorDto,
    val work: WorkDto,
    @SerialName("work_type") val workType: String,
    @SerialName("finished_on") val finishedOn: String? = null,
    val status: String = "planned",
    @SerialName("rating_objective") val ratingObjective: Int? = null,
    @SerialName("rating_personal") val ratingPersonal: Int? = null,
    val review: String = "",
    val quote: String = "",
    val visibility: String = "public",
    @SerialName("book_format") val bookFormat: String? = null,
    val medium: String? = null,
    @SerialName("language_version") val languageVersion: String? = null,
    @SerialName("seasons_watched") val seasonsWatched: List<Int>? = null,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class SharedEntryPage(
    val results: List<SharedEntryDto> = emptyList(),
    val next: String? = null
)

@Serializable
data class UserSummary(
    val pseudo: String,
    val bio: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("is_following") val isFollowing: Boolean = false
)

@Serializable
data class EntryCounts(val book: Int = 0, val film: Int = 0, val series: Int = 0)

@Serializable
data class PublicProfile(
    val pseudo: String,
    val bio: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("is_following") val isFollowing: Boolean = false,
    @SerialName("is_me") val isMe: Boolean = false,
    @SerialName("date_joined") val dateJoined: String? = null,
    @SerialName("followers_count") val followersCount: Int = 0,
    @SerialName("following_count") val followingCount: Int = 0,
    @SerialName("entry_counts") val entryCounts: EntryCounts = EntryCounts()
)

/** PATCH me/: only the fields set are sent (never `null`, which the server refuses). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class MePatch(
    @EncodeDefault(EncodeDefault.Mode.NEVER) val pseudo: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val bio: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("default_visibility")
    val defaultVisibility: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val language: String? = null
)

@Serializable
data class PasswordRequest(val password: String)

/** GET admin/stats/: counts only (ADM-1, ADM-2). */
@Serializable
data class AdminStats(
    val period: String,
    val start: String,
    val end: String,
    val users: UserFigures,
    val entries: EntryFigures,
    val works: Map<String, Int> = emptyMap(),
    val artwork: ArtworkFigures
) {
    @Serializable
    data class UserFigures(val total: Int = 0, val new: Int = 0, val active: Int = 0)

    @Serializable
    data class EntryFigures(
        val total: Map<String, Int> = emptyMap(),
        val created: Map<String, Int> = emptyMap(),
        val bucket: String = "day",
        val series: List<JsonObject> = emptyList(),
        @SerialName("by_visibility") val byVisibility: Map<String, Int> = emptyMap()
    )

    @Serializable
    data class ArtworkFigures(
        @SerialName("by_type") val byType: Map<String, Map<String, Int>> = emptyMap(),
        @SerialName("by_source") val bySource: Map<String, JsonObject> = emptyMap(),
        @SerialName("served_by") val servedBy: Map<String, Int> = emptyMap()
    )
}

/** A work of a community ranking (SOC-5): finished shared entries in the period and their averages. */
@Serializable
data class RankingRow(
    val work: WorkDto,
    val count: Int,
    @SerialName("rating_objective_avg") val ratingObjectiveAvg: Double? = null,
    @SerialName("rating_personal_avg") val ratingPersonalAvg: Double? = null
)
