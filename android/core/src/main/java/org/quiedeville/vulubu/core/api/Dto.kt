package org.quiedeville.vulubu.core.api

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/* JSON shapes of the vulubu API (/api/v1/, docs/specifications.md § 5). */

@Serializable
data class LoginRequest(val email: String, val password: String)

/** CPT-5: POST auth/google/; `pseudo` only to create the account, after `pseudo_required`. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class GoogleSignInRequest(
    @SerialName("id_token") val idToken: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val pseudo: String? = null,
    val language: String = "fr"
)

@Serializable
data class GoogleTokens(val access: String, val refresh: String, val created: Boolean = false)

@Serializable
data class RegisterRequest(
    val email: String,
    val password: String,
    val pseudo: String,
    val language: String
)

@Serializable
data class EmailRequest(val email: String)

@Serializable
data class RefreshRequest(val refresh: String)

@Serializable
data class TokenPair(val access: String, val refresh: String)

@Serializable
data class Me(
    val email: String,
    @SerialName("email_verified") val emailVerified: Boolean = false,
    val pseudo: String,
    val bio: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("default_visibility") val defaultVisibility: String = "private",
    val language: String = "fr",
    /** Issue #146: the kinds of works of my vulubu (API values); null until I choose. */
    @SerialName("work_types") val workTypes: List<String>? = null,
    /** Issue #166: my order of the kinds of works (API values); null for the catalogue's. */
    @SerialName("work_types_order") val workTypesOrder: List<String>? = null,
    @SerialName("is_staff") val isStaff: Boolean = false,
    /** False for an account created with Google: deleting it asks the pseudo (CPT-6). */
    @SerialName("has_password") val hasPassword: Boolean = true
)

/** Error body: `{"detail": "...", "code": "...", "errors": {...}}`. */
@Serializable
data class ApiError(
    val detail: String = "",
    val code: String = "",
    val errors: JsonObject? = null
) {
    /** The useful message: a validation error's first field message, else [detail]. */
    val message: String get() {
        val field = errors?.values?.firstOrNull()
        val first = ((field as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.contentOrNull
        return first ?: detail
    }
}

@Serializable
data class ArtworkDto(
    val status: String = "none",
    val url: String? = null,
    @SerialName("thumbnail_url") val thumbnailUrl: String? = null,
    val width: Int? = null,
    val height: Int? = null
)

@Serializable
data class WorkStatsDto(
    @SerialName("entry_count") val entryCount: Int = 0,
    @SerialName("rating_objective_avg") val ratingObjectiveAvg: Double? = null,
    @SerialName("rating_personal_avg") val ratingPersonalAvg: Double? = null
)

@Serializable
data class WorkDto(
    val id: String,
    val type: String,
    val title: String,
    @SerialName("original_title") val originalTitle: String? = null,
    val year: Int? = null,
    @SerialName("original_language") val originalLanguage: String? = null,
    val genres: List<String> = emptyList(),
    val synopsis: String = "",
    val source: String = "manual",
    val people: List<String> = emptyList(),
    val details: JsonObject = JsonObject(emptyMap()),
    val artwork: ArtworkDto = ArtworkDto(),
    @SerialName("updated_at") val updatedAt: String? = null,
    val stats: WorkStatsDto? = null,
    /** Issue #78: a show's performances, each with its venue; empty for the other types. */
    val performances: List<PerformanceDto> = emptyList(),
    /** A show from DATAtourisme: the credit its licence asks for. */
    val attribution: AttributionDto? = null
)

@Serializable
data class AttributionDto(val source: String, val license: String, val producer: String? = null)

/** A venue (OEU-17): a theatre, a concert hall… only the name is sure. */
@Serializable
data class VenueDto(
    val id: String,
    val name: String,
    @SerialName("street_address") val streetAddress: String? = null,
    @SerialName("postal_code") val postalCode: String? = null,
    val city: String? = null,
    val insee: String? = null,
    val country: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val website: String? = null,
    @SerialName("datatourisme_uuid") val datatourismeUuid: String? = null
)

/** POST venues/: the id comes from the phone (offline creation); sent again, the same venue. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class VenueWrite(
    val id: String,
    val name: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("street_address")
    val streetAddress: String? = null,
    @EncodeDefault(
        EncodeDefault.Mode.NEVER
    ) @SerialName("postal_code") val postalCode: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val city: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val insee: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val country: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val latitude: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val longitude: Double? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val website: String? = null
)

/** OEU-16: a name already typed in the catalogue for a role, with the number of shows citing it. */
@Serializable
data class NameSuggestionDto(val name: String, val uses: Int = 0)

/** A performance of a show (decision 33): the venue is sure, the date and times may not be. */
@Serializable
data class PerformanceDto(
    val id: String,
    val venue: VenueDto,
    val hall: String? = null,
    /** ISO date (yyyy-mm-dd). */
    @SerialName("starts_on") val startsOn: String? = null,
    /** Local time (hh:mm:ss) in [timezone]. */
    @SerialName("starts_at") val startsAt: String? = null,
    @SerialName("ends_at") val endsAt: String? = null,
    val timezone: String = "Europe/Paris",
    val canceled: Boolean = false,
    /** `already_exists`: the show already had this performance, under another id. */
    val code: String? = null
)

/** A performance sent by the phone, with a show or alone (POST works/{id}/performances/). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class PerformanceWrite(
    val id: String,
    @SerialName("venue_id") val venueId: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val hall: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("starts_on") val startsOn: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("starts_at") val startsAt: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("ends_at") val endsAt: String? = null,
    val timezone: String = "Europe/Paris"
)

@Serializable
data class CandidateDto(
    val type: String,
    val provider: String,
    @SerialName("external_id") val externalId: String,
    val title: String,
    @SerialName("original_title") val originalTitle: String? = null,
    val year: Int? = null,
    val people: List<String> = emptyList(),
    val details: JsonObject = JsonObject(emptyMap()),
    @SerialName("artwork_url") val artworkUrl: String? = null,
    @SerialName("work_id") val workId: String? = null,
    /** A show (OEU-14): what prefills its form (screen 15). */
    val synopsis: String = "",
    val performances: List<CandidatePerformanceDto> = emptyList(),
    /** The contact of the DATAtourisme record: often the venue's name (OEU-17). */
    @SerialName("contact_name") val contactName: String? = null,
    val attribution: AttributionDto? = null
)

/** Where a DATAtourisme performance takes place: an address, never a name (OEU-17). */
@Serializable
data class PlaceDto(
    @SerialName("street_address") val streetAddress: String? = null,
    @SerialName("postal_code") val postalCode: String? = null,
    val city: String? = null,
    val insee: String? = null,
    val country: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

/** A performance of a DATAtourisme result, with the known venue at its place (100 m at most). */
@Serializable
data class CandidatePerformanceDto(
    @SerialName("starts_on") val startsOn: String? = null,
    @SerialName("starts_at") val startsAt: String? = null,
    @SerialName("ends_at") val endsAt: String? = null,
    val timezone: String = "Europe/Paris",
    val place: PlaceDto? = null,
    @SerialName("venue_id") val venueId: String? = null
)

@Serializable
data class LookupResult(
    val local: List<WorkDto> = emptyList(),
    val external: List<CandidateDto> = emptyList(),
    val provider: String? = null,
    @SerialName("providers_failed") val providersFailed: Boolean = false
)

/** A work picked in the lookup results: the server fetches it again itself. */
@Serializable
data class ExternalWorkRequest(
    val type: String,
    val provider: String,
    @SerialName("external_id") val externalId: String,
    val isbn: String? = null
)

/** A work typed by hand (OEU-4); the id comes from the phone (offline creation). */
/** Issue #39: PATCH works/{id}/ — a missing field left out is not sent. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class BookDetailsFill(val details: Values) {
    @Serializable
    data class Values(
        @EncodeDefault(EncodeDefault.Mode.NEVER) val publisher: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val collection: String? = null,
        /** Issue #24: the form, as [org.quiedeville.vulubu.core.model.BookKind.apiValue]. */
        @EncodeDefault(EncodeDefault.Mode.NEVER) val kind: String? = null
    )
}

@OptIn(ExperimentalSerializationApi::class)
/**
 * OEU-18: PATCH works/{id}/ for a show in my list — only its empty fields: names of a role,
 * `company`, `url`. A field left out is not sent.
 */
@Serializable
data class ShowDetailsFill(val details: JsonObject)

@Serializable
data class ManualWorkRequest(
    val id: String,
    val type: String,
    val title: String,
    @SerialName("original_title") val originalTitle: String? = null,
    val year: Int? = null,
    val details: JsonObject = JsonObject(emptyMap()),
    /** Issue #79: a show's synopsis (2 000 characters at most); left out when empty. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val synopsis: String? = null,
    /** Issue #79: the DATAtourisme record a show was filled from; the server checks it. */
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    @SerialName("datatourisme_uuid")
    val datatourismeUuid: String? = null,
    /** A show only, and at least one (issue #78); left out for the other types. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val performances: List<PerformanceWrite>? = null
)

@Serializable
data class EntryDto(
    val id: String,
    val work: WorkDto,
    @SerialName("work_type") val workType: String,
    @SerialName("finished_on") val finishedOn: String? = null,
    val status: String = "planned",
    @SerialName("rating_objective") val ratingObjective: Int? = null,
    @SerialName("rating_personal") val ratingPersonal: Int? = null,
    /** Mine only: never shown to others (decision 20). */
    val review: String = "",
    /** What others see of this entry when it is shared. */
    @SerialName("shared_note") val sharedNote: String = "",
    val quote: String = "",
    val visibility: String = "private",
    @SerialName("book_format") val bookFormat: String? = null,
    val medium: String? = null,
    @SerialName("language_version") val languageVersion: String? = null,
    @SerialName("seasons_watched") val seasonsWatched: List<Int>? = null,
    @SerialName("top_rank") val topRank: Int? = null,
    /** Issue #78: the performance of the show I saw. */
    @SerialName("performance_id") val performanceId: String? = null,
    /** Issue #139: the platform of my latest viewing of the work; read only. */
    @SerialName("latest_viewing") val latestViewing: String? = null,
    val tags: List<String> = emptyList(),
    /** FIC-8: my loans of this book, the latest first; mine only. */
    val loans: List<LoanDto> = emptyList(),
    @SerialName("updated_at") val updatedAt: String,
    val deleted: Boolean = false
)

@Serializable
data class EntryWrite(
    @SerialName("work_id") val workId: String,
    /** null: no end date; ratings null: not rated (not 0). Sent as null, accepted by the server. */
    @SerialName("finished_on") val finishedOn: String?,
    val status: String,
    @SerialName("rating_objective") val ratingObjective: Int?,
    @SerialName("rating_personal") val ratingPersonal: Int?,
    val review: String,
    @SerialName("shared_note") val sharedNote: String = "",
    val quote: String,
    val visibility: String,
    @SerialName("book_format") val bookFormat: String? = null,
    val medium: String? = null,
    @SerialName("language_version") val languageVersion: String? = null,
    @SerialName("seasons_watched") val seasonsWatched: List<Int>? = null,
    /** My order between works of equal rating in my top (CLA-3); private. */
    @SerialName("top_rank") val topRank: Int? = null,
    /** Issue #78: a performance of the entry's show; null for the other types. */
    @SerialName("performance_id") val performanceId: String? = null,
    val tags: List<String> = emptyList(),
    /** FIC-8: a book's loans, all of them; left out for the other types (kept by the server). */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val loans: List<LoanWrite>? = null
)

/** FIC-8: one of my books lent to a friend; [borrower] is null once their account is deleted. */
@Serializable
data class LoanDto(
    val id: String,
    val borrower: AuthorDto? = null,
    @SerialName("lent_on") val lentOn: String,
    @SerialName("returned_on") val returnedOn: String? = null
)

/**
 * Issue #170: a book a friend lent me (`me/borrowed/`); [lender] is null once their account is
 * deleted, [entryId] is my entry of the book, if I have one.
 */
@Serializable
data class BorrowedLoanDto(
    val id: String,
    val lender: AuthorDto? = null,
    val work: WorkDto,
    @SerialName("entry_id") val entryId: String? = null,
    @SerialName("lent_on") val lentOn: String,
    @SerialName("returned_on") val returnedOn: String? = null
)

/** A loan sent with its entry: created, or returned, by its id (the borrower by pseudo). */
@Serializable
data class LoanWrite(
    val id: String,
    val borrower: String?,
    @SerialName("lent_on") val lentOn: String,
    @SerialName("returned_on") val returnedOn: String?
)

@Serializable
data class SyncPage(
    val results: List<EntryDto> = emptyList(),
    val cursor: String? = null,
    val next: String? = null
)

@Serializable
data class AppVersion(
    @SerialName("latest_build") val latestBuild: Int,
    @SerialName("latest_version") val latestVersion: String
)
