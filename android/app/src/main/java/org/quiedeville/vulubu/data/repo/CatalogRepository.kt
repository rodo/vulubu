package org.quiedeville.vulubu.data.repo

import androidx.room.withTransaction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.quiedeville.vulubu.core.api.BookDetailsFill
import org.quiedeville.vulubu.core.api.CandidateDto
import org.quiedeville.vulubu.core.api.ExternalWorkRequest
import org.quiedeville.vulubu.core.api.LookupResult
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.BookKind
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.Uuid7
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.VulubuDatabase
import org.quiedeville.vulubu.data.local.WorkEntity

/** Typed fields of a work entered by hand (OEU-4). */
data class ManualWork(
    val type: WorkType,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val people: List<String> = emptyList(),
    val isbn13: String? = null,
    /** Issue #39: a book's publisher and collection. */
    val publisher: String? = null,
    val collection: String? = null,
    /** Issue #24: a book's form. */
    val bookKind: BookKind? = null,
    val pageCount: Int? = null,
    val runtimeMinutes: Int? = null,
    val seasonCount: Int? = null
)

/** OEU-1 to OEU-6: search (network only), pick or type a work, keep it locally. */
class CatalogRepository(private val api: VulubuApi, private val db: VulubuDatabase) {
    private val works get() = db.works()

    suspend fun work(id: String): WorkDto = api.work(id)

    /**
     * Issue #39: fill the missing publisher, collection or form (issue #24) of a book in my
     * list (network only). The copy kept in Room, if any, takes the new values.
     */
    suspend fun fillBookDetails(
        id: String,
        publisher: String?,
        collection: String?,
        kind: BookKind? = null
    ): WorkDto {
        val work = api.fillBookDetails(
            id,
            BookDetailsFill(
                BookDetailsFill.Values(
                    publisher?.trim()?.takeIf { it.isNotEmpty() },
                    collection?.trim()?.takeIf { it.isNotEmpty() },
                    kind?.apiValue
                )
            )
        )
        if (works.get(id) != null) db.withTransaction { db.storeWork(work) }
        return work
    }

    suspend fun lookup(
        type: WorkType,
        query: String?,
        author: String?,
        isbn13: String?
    ): LookupResult = api.lookup(
        type = type.apiValue,
        query = query?.trim()?.takeIf { isbn13 == null && it.isNotEmpty() },
        author = author?.trim()?.takeIf { it.isNotEmpty() && type == WorkType.BOOK },
        isbn = isbn13
    )

    /** OEU-14: a show by a part of its title and a town, both required; network only. */
    suspend fun lookupShow(title: String, city: String): LookupResult =
        api.lookup(type = WorkType.SHOW.apiValue, query = title.trim(), city = city.trim())

    /** Issue #17: a video from its URL (or a shared text that contains it); network only. */
    suspend fun lookupVideo(url: String): LookupResult =
        api.lookup(type = WorkType.VIDEO.apiValue, url = url.trim())

    /** A catalogued work picked in the results: saved locally, returns its id. */
    /**
     * Refreshes the local copy of a work from the server: the server completes works after they
     * were saved on the phone (a video's duration, a book's publisher), and the sync only brings
     * a work again when one of my entries changes. A work written offline, not yet sent, is left.
     */
    suspend fun refresh(id: String) {
        val local = works.get(id) ?: return
        if (local.syncState != SyncState.SYNCED.value) return
        keep(api.work(id))
    }

    suspend fun keep(work: WorkDto): String {
        db.withTransaction { db.storeWork(work) }
        return work.id
    }

    /** A result picked in the list: already catalogued, or created by the server (OEU-5). */
    suspend fun pick(candidate: CandidateDto, isbn13: String?): String {
        val existing = candidate.workId
        return if (existing != null) keep(api.work(existing)) else create(candidate, isbn13)
    }

    /** An external result: the server creates (or finds) the work. */
    suspend fun create(candidate: CandidateDto, isbn13: String?): String {
        val work = api.createExternalWork(
            ExternalWorkRequest(candidate.type, candidate.provider, candidate.externalId, isbn13)
        )
        return keep(work)
    }

    /**
     * A work typed by hand is created locally first, with an id chosen here, so
     * that it works offline; the sync sends it to the server (specifications.md § 6.3).
     */
    suspend fun createManual(work: ManualWork): String {
        val id = Uuid7.next().toString()
        works.upsert(
            WorkEntity(
                id = id,
                type = work.type.apiValue,
                title = work.title.trim(),
                originalTitle = work.originalTitle?.trim()?.takeIf { it.isNotEmpty() },
                year = work.year,
                people = work.people,
                detailsJson = VulubuJson.encodeToString(
                    JsonObject.serializer(),
                    manualDetails(work)
                ),
                syncState = SyncState.PENDING.value
            )
        )
        return id
    }

    companion object {
        fun manualDetails(work: ManualWork): JsonObject {
            val fields = mutableMapOf<String, kotlinx.serialization.json.JsonElement>()
            val people = JsonArray(work.people.map(::JsonPrimitive))
            when (work.type) {
                WorkType.BOOK -> {
                    fields["authors"] = people
                    work.isbn13?.let { fields["isbn13"] = JsonPrimitive(it) }
                    work.publisher?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        fields["publisher"] =
                            JsonPrimitive(it)
                    }
                    work.collection?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        fields["collection"] =
                            JsonPrimitive(it)
                    }
                    work.pageCount?.let { fields["page_count"] = JsonPrimitive(it) }
                    work.bookKind?.let { fields["kind"] = JsonPrimitive(it.apiValue) }
                }
                WorkType.FILM -> {
                    fields["directors"] = people
                    work.runtimeMinutes?.let { fields["runtime_minutes"] = JsonPrimitive(it) }
                }
                WorkType.SERIES -> {
                    fields["creators"] = people
                    work.seasonCount?.let { fields["season_count"] = JsonPrimitive(it) }
                }
                // Never typed by hand: a video is added from its URL (issue #17); a show
                // has its own form (issue #79).
                WorkType.VIDEO, WorkType.SHOW -> Unit
            }
            return JsonObject(fields)
        }
    }
}
