package org.quiedeville.vulubu.core.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/* Social, profile and admin shapes of the API (specifications.md § 5). */

@Serializable
data class AuthorDto(val pseudo: String, @SerialName("avatar_url") val avatarUrl: String? = null)

/** Issue #139: someone's latest viewing of a work (the work page), mine first. */
@Serializable
data class ViewingDto(
    val id: String,
    val author: AuthorDto,
    val platform: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("is_mine") val isMine: Boolean = false,
    @SerialName("is_friend") val isFriend: Boolean = false
)

/** Issue #139: body of PUT viewings/{id}/. */
@Serializable
data class ViewingWrite(@SerialName("work_id") val workId: String, val platform: String)

/** Issue #139: one of my viewings, as PUT viewings/{id}/ answers it. */
@Serializable
data class MyViewingDto(
    val id: String,
    @SerialName("work_id") val workId: String,
    val platform: String,
    @SerialName("created_at") val createdAt: String
)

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
    /** Someone's shared note: their review is never sent to others (decision 20). */
    @SerialName("shared_note") val sharedNote: String = "",
    val quote: String = "",
    val visibility: String = "public",
    @SerialName("book_format") val bookFormat: String? = null,
    val medium: String? = null,
    @SerialName("language_version") val languageVersion: String? = null,
    @SerialName("seasons_watched") val seasonsWatched: List<Int>? = null,
    /** Issue #80: the performance seen, one of `work.performances`. */
    @SerialName("performance_id") val performanceId: String? = null,
    /** Issue #139: the author's latest viewing of the work, if I may see their viewings. */
    @SerialName("latest_viewing") val latestViewing: String? = null,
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
data class EntryCounts(
    val book: Int = 0,
    val film: Int = 0,
    val series: Int = 0,
    val video: Int = 0,
    val show: Int = 0
)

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
    @SerialName("entry_counts") val entryCounts: EntryCounts = EntryCounts(),
    /** I blocked this account (SOC-8). */
    @SerialName("is_blocked") val isBlocked: Boolean = false,
    @SerialName("friends_count") val friendsCount: Int = 0,
    /** SOC-11: we are friends. */
    @SerialName("is_friend") val isFriend: Boolean = false,
    /** SOC-11: a pending request between us: mine ([FRIEND_SENT]), theirs ([FRIEND_RECEIVED]). */
    @SerialName("friend_request") val friendRequest: String = FRIEND_NONE
)

const val FRIEND_NONE = "none"
const val FRIEND_SENT = "sent"
const val FRIEND_RECEIVED = "received"

/** SOC-11: answer of POST users/{pseudo}/friend/: `sent`, or `friends` when they had asked. */
@Serializable
data class FriendState(val state: String)

/** SOC-11: a friend request I received (screen 16). */
@Serializable
data class FriendRequestDto(
    val id: Long,
    val sender: AuthorDto,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class FriendRequestCount(val pending: Int)

/** SOC-8: POST reports/, a user (`pseudo`) or an entry (`entryId`); unset fields are not sent. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class ReportRequest(
    val reason: String,
    val comment: String = "",
    @EncodeDefault(EncodeDefault.Mode.NEVER) val pseudo: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("entry_id")
    val entryId: String? = null,
    /** SOC-10: a recommendation I received (its message). */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("recommendation_id")
    val recommendationId: Long? = null,
    /** Issue #39: a wrong publisher or collection of a work. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("work_id")
    val workId: String? = null
)

/** SOC-10: a mutual follow, the only people I can recommend a work to. */
@Serializable
data class FriendDto(
    val pseudo: String,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    /** A recommendation of this work from me is still pending for them. */
    @SerialName("already_recommended") val alreadyRecommended: Boolean = false
)

/** SOC-10: POST recommendations/ */
@Serializable
data class RecommendRequest(
    @SerialName("work_id") val workId: String,
    val recipients: List<String>,
    val message: String = ""
)

@Serializable
data class RecommendResult(val sent: Int = 0)

/** SOC-12: POST entries/{id}/share/ — a public link to the work, valid 30 days. */
@Serializable
data class ShareLinkDto(val url: String, @SerialName("expires_at") val expiresAt: String)

/** SOC-10: a recommendation in my inbox; the sender never learns my answer. */
@Serializable
data class RecommendationDto(
    val id: Long,
    val sender: AuthorDto,
    val work: WorkDto,
    val message: String = "",
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class RecommendationCount(val pending: Int = 0)

/** ADM-3: a work whose artwork is missing or failed. */
@Serializable
data class MissingArtwork(
    @SerialName("work_id") val workId: String,
    val type: String,
    val title: String,
    val year: Int? = null,
    val source: String = "",
    val status: String,
    val attempts: Int = 0,
    @SerialName("last_error") val lastError: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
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
    @EncodeDefault(EncodeDefault.Mode.NEVER) val language: String? = null,
    /** Issue #146: at least one type, as API values. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("work_types")
    val workTypes: List<String>? = null,
    /** Issue #166: my whole order of the kinds of works, as API values. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("work_types_order")
    val workTypesOrder: List<String>? = null
)

/** DELETE me/: the password, or the pseudo for an account without password. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class DeleteAccountRequest(
    @EncodeDefault(EncodeDefault.Mode.NEVER) val password: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val pseudo: String? = null
)

/** GET admin/stats/: counts only (ADM-1 to 6). */
@Serializable
data class AdminStats(
    val period: String,
    val start: String,
    val end: String,
    val users: UserFigures,
    val entries: EntryFigures,
    val works: Map<String, Int> = emptyMap(),
    val artwork: ArtworkFigures,
    /** ADM-4: per type. */
    @SerialName("top_works") val topWorks: Map<String, TopWorks> = emptyMap(),
    /** ADM-5: per queue, jobs todo / doing / failed. */
    val queues: Map<String, Map<String, Int>> = emptyMap(),
    /** #37: logins of the release app in the period, by Android API level and by app version. */
    val versions: VersionFigures = VersionFigures()
) {
    /** A `null` value was not sent, or sent malformed. */
    @Serializable
    data class VersionFigures(
        val logins: Int = 0,
        @SerialName("android_sdk") val androidSdk: List<SdkCount> = emptyList(),
        @SerialName("app_version") val appVersion: List<AppVersionCount> = emptyList()
    )

    @Serializable
    data class SdkCount(val value: Int? = null, val count: Int = 0)

    @Serializable
    data class AppVersionCount(val value: String? = null, val count: Int = 0)

    @Serializable
    data class TopWorks(
        @SerialName("most_finished") val mostFinished: List<TopWork> = emptyList(),
        @SerialName("best_rated") val bestRated: List<TopWork> = emptyList()
    )

    @Serializable
    data class TopWork(
        @SerialName("work_id") val workId: String,
        val title: String,
        val count: Int,
        @SerialName("rating_objective_avg") val ratingObjectiveAvg: Double? = null
    )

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
