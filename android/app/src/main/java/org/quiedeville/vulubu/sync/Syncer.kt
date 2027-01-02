package org.quiedeville.vulubu.sync

import androidx.room.withTransaction
import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.quiedeville.vulubu.core.api.ApiClient
import org.quiedeville.vulubu.core.api.ManualWorkRequest
import org.quiedeville.vulubu.core.api.ViewingWrite
import org.quiedeville.vulubu.core.api.VulubuApi
import org.quiedeville.vulubu.core.api.VulubuJson
import org.quiedeville.vulubu.core.api.apiError
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.SyncMetaEntity
import org.quiedeville.vulubu.data.local.VulubuDatabase
import org.quiedeville.vulubu.data.repo.ShowRepository
import org.quiedeville.vulubu.data.repo.storeWork
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.data.repo.toWrite
import retrofit2.HttpException

/**
 * One synchronisation (specifications.md § 6.3): push the venues created offline, the manual
 * works (a show with its performances), the performances added offline to a show already on
 * the server, pending entries and deletions, my viewings (issue #139), then pull `entries/?since=` and merge (last write
 * wins). Each step needs what the one before sent: a performance cites a venue, an entry a
 * performance.
 */
class Syncer(
    private val api: VulubuApi,
    private val db: VulubuDatabase,
    private val artwork: ArtworkStore? = null
) {
    suspend fun sync() {
        pushVenues()
        pushWorks()
        pushPerformances()
        pushEntries()
        pushDeletions()
        pushViewings()
        pull()
        pullBorrowed()
        db.syncMeta().put(SyncMetaEntity(LAST_SYNC, Instant.now().toString()))
        artwork?.copyMissing()
    }

    private suspend fun pushVenues() {
        for (venue in db.venues().pending()) {
            // Idempotent on the id: sent again after a lost answer, the same venue comes back.
            val saved = api.createVenue(venue.toWrite())
            db.withTransaction {
                db.venues().upsert(saved.toEntity())
                if (saved.id != venue.id) {
                    // A venue the server already knew replaces mine.
                    db.performances().moveToVenue(venue.id, saved.id)
                    db.venues().delete(venue.id)
                }
            }
        }
    }

    private suspend fun pushWorks() {
        for (work in db.works().pending()) {
            val stored = VulubuJson.decodeFromString(JsonObject.serializer(), work.detailsJson)
            // Issue #79: the DATAtourisme record goes apart, the server checks it and fills
            // these two itself; they are read-only in `details`.
            val claim = (stored[ShowRepository.DATATOURISME_UUID] as? JsonPrimitive)?.contentOrNull
            val details = JsonObject(
                stored - ShowRepository.DATATOURISME_UUID - ShowRepository.DATATOURISME_PRODUCER
            )
            // A show goes with its performances: the server wants one at least.
            val performances = if (work.type == WorkType.SHOW.apiValue) {
                db.performances().ofWork(work.id).map { it.toWrite() }
            } else {
                null
            }
            val created = api.createManualWork(
                ManualWorkRequest(
                    work.id,
                    work.type,
                    work.title,
                    work.originalTitle,
                    work.year,
                    details,
                    work.synopsis.takeIf { it.isNotEmpty() },
                    claim,
                    performances
                )
            )
            db.withTransaction {
                // The server may answer with a work already in the catalogue (same ISBN).
                db.storeWork(created)
                if (created.id != work.id) {
                    // Its performances go with it; the entries that cited one lose it.
                    db.entries().moveToWork(work.id, created.id)
                    db.viewings().moveToWork(work.id, created.id)
                    db.works().delete(work.id)
                }
            }
        }
    }

    private suspend fun pushPerformances() {
        for (performance in db.performances().pending()) {
            // A show not on the server yet sends its performances itself (pushWorks).
            if (db.works().get(performance.workId)?.syncState != SyncState.SYNCED.value) continue
            try {
                val saved = api.addPerformance(performance.workId, performance.toWrite())
                db.withTransaction {
                    db.venues().upsert(saved.venue.toEntity())
                    db.performances().upsertAll(listOf(saved.toEntity(performance.workId)))
                    if (saved.id != performance.id) {
                        // The show already had it (same venue, date and time): the entries
                        // that cite mine move to the server's.
                        db.entries().moveToPerformance(performance.id, saved.id)
                        db.performances().delete(performance.id)
                    }
                }
            } catch (e: HttpException) {
                if (!refusedForGood(e)) throw e
                // Refused for good (its id taken by another show, the show gone): dropped; the
                // entries that cite it lose it (ON DELETE SET NULL).
                db.performances().delete(performance.id)
            }
        }
    }

    /**
     * Issue #170: the books my friends lent me, the whole list each time (it is short and read
     * only), with their works, so that the entry detail and the list work offline.
     */
    private suspend fun pullBorrowed() {
        val borrowed = api.borrowed()
        db.withTransaction {
            for (loan in borrowed) {
                // A work of mine waiting to be sent stays as I typed it.
                if (db.works().get(loan.work.id)?.syncState != SyncState.PENDING.value) {
                    db.storeWork(loan.work)
                }
            }
            db.borrowed().replaceAll(borrowed.map { it.toEntity() })
        }
    }

    private suspend fun pushEntries() {
        for (entry in db.entries().withState(SyncState.PENDING.value)) {
            val tags = db.tags().labelsOf(entry.id)
            // FIC-8: a book's loans travel with it.
            val book = entry.workType == WorkType.BOOK.apiValue
            val loans = if (book) db.loans().ofEntry(entry.id) else null
            try {
                val saved = api.putEntry(entry.id, entry.toWrite(tags, loans))
                db.withTransaction {
                    db.storeWork(saved.work)
                    // Written again meanwhile? Keep the newer local version pending.
                    val loansNow = if (loans == null) null else db.loans().ofEntry(entry.id)
                    if (db.entries().get(entry.id) == entry && loansNow == loans) {
                        db.entries().upsert(withKnownPerformance(saved.toEntity()))
                        db.tags().setTags(saved.id, saved.tags)
                        db.loans().replace(saved.id, saved.loans.map { it.toEntity(saved.id) })
                    }
                }
            } catch (e: HttpException) {
                if (refusedForGood(e)) {
                    // Refused for good (validation, not mine): keep it local, say why.
                    // The field message says what to fix ("Invalid input." alone does not).
                    val reason = e.apiError()?.message ?: "HTTP ${e.code()}"
                    db.entries().upsert(entry.copy(syncError = reason))
                } else {
                    throw e
                }
            }
        }
    }

    private suspend fun pushDeletions() {
        for (entry in db.entries().withState(SyncState.DELETING.value)) {
            val response = api.deleteEntry(entry.id)
            if (response.isSuccessful || response.code() == 404) {
                db.entries().delete(entry.id)
            } else {
                throw HttpException(response)
            }
        }
    }

    /**
     * Issue #139: my viewings added or deleted offline. After its works (a manual film goes
     * first); once on the server, a viewing leaves Room. One refused for good (its work gone)
     * is dropped.
     */
    private suspend fun pushViewings() {
        for (viewing in db.viewings().withState(SyncState.PENDING.value)) {
            if (db.works().get(viewing.workId)?.syncState == SyncState.PENDING.value) continue
            try {
                api.putViewing(viewing.id, ViewingWrite(viewing.workId, viewing.platform))
                // Deleted on the phone while it was on its way: delete it there too.
                if (db.viewings().get(viewing.id) == null) api.deleteViewing(viewing.id)
            } catch (e: HttpException) {
                if (!refusedForGood(e)) throw e
            }
            db.viewings().delete(viewing.id)
        }
        for (viewing in db.viewings().withState(SyncState.DELETING.value)) {
            val response = api.deleteViewing(viewing.id)
            if (!response.isSuccessful && response.code() != 404) throw HttpException(response)
            db.viewings().delete(viewing.id)
        }
    }

    private suspend fun pull() {
        // Issue #17: the server leaves out the types an app does not know. When this app knows
        // more types than at the last sync (an update), the next sync starts from scratch, so
        // that the entries it never received arrive.
        val knownTypes = ApiClient.TypesInterceptor.TYPES
        val since = db.syncMeta().get(CURSOR).takeIf { db.syncMeta().get(TYPES) == knownTypes }
        var page = api.syncEntries(since = since)
        while (true) {
            db.withTransaction {
                for (remote in page.results) {
                    val local = db.entries().get(remote.id)
                    if (!SyncState.remoteWins(local?.let { SyncState.from(it.syncState) })) continue
                    if (remote.deleted) {
                        if (local != null) db.entries().delete(remote.id)
                        continue
                    }
                    db.storeWork(remote.work)
                    db.entries().upsert(withKnownPerformance(remote.toEntity()))
                    db.tags().setTags(remote.id, remote.tags)
                    db.loans().replace(remote.id, remote.loans.map { it.toEntity(remote.id) })
                }
                page.cursor?.let {
                    db.syncMeta().put(SyncMetaEntity(CURSOR, it))
                    db.syncMeta().put(SyncMetaEntity(TYPES, knownTypes))
                }
            }
            val next = page.next ?: break
            page = api.syncEntries(after = next)
        }
    }

    /** An entry whose performance is not stored (never expected) is kept without it. */
    private suspend fun withKnownPerformance(entry: EntryEntity): EntryEntity {
        val id = entry.performanceId ?: return entry
        return if (db.performances().get(id) == null) entry.copy(performanceId = null) else entry
    }

    /** A 4xx that sending again will not change; 401 (session) and 429 (quota) will. */
    private fun refusedForGood(e: HttpException) =
        e.code() in 400..499 && e.code() != 401 && e.code() != 429

    companion object {
        const val CURSOR = "cursor"
        const val LAST_SYNC = "last_sync"

        /** The work types this app knew at the last sync (issue #17). */
        const val TYPES = "types"
    }
}
