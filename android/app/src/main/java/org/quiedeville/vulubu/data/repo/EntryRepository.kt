package org.quiedeville.vulubu.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.Uuid7
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.data.local.MyEntry
import org.quiedeville.vulubu.data.local.PerformanceWithVenue
import org.quiedeville.vulubu.data.local.VulubuDatabase
import org.quiedeville.vulubu.data.local.WorkEntity

/** My entries (FIC-1, FIC-2, FIC-6): every write goes to Room first, then the sync pushes it. */
class EntryRepository(private val db: VulubuDatabase, private val requestSync: () -> Unit) {
    fun observeAll(): Flow<List<EntryWithWork>> = db.entries().observeAll()

    fun observe(id: String): Flow<EntryWithWork?> = db.entries().observe(id)

    fun observeWork(id: String): Flow<WorkEntity?> = db.works().observe(id)

    fun observeTags(): Flow<List<String>> = db.tags().observeUsedLabels()

    fun observeUnsynced(): Flow<Int> = db.entries().observeUnsynced()

    /** My latest entry for each work, by work id (SOC-9). */
    fun observeMine(): Flow<Map<String, MyEntry>> =
        db.entries().observeMine().map { mine -> mine.associateBy(MyEntry::workId) }

    suspend fun get(id: String): EntryEntity? = db.entries().get(id)

    suspend fun getWork(id: String): WorkEntity? = db.works().get(id)

    /** Issue #79: a show's performances with their venues, for the entry form. */
    suspend fun performancesOf(workId: String): List<PerformanceWithVenue> =
        db.performances().observeOfWork(workId).first()

    fun newId(): String = Uuid7.next().toString()

    suspend fun save(entry: EntryEntity, tags: List<String>) {
        db.withTransaction {
            db.entries().upsert(entry.copy(syncState = SyncState.PENDING.value, syncError = null))
            db.tags().setTags(entry.id, tags)
        }
        requestSync()
    }

    /** Copies a work seen on the server into Room, so that an entry form can open on it (SOC-10). */
    suspend fun ensureWork(work: WorkDto) {
        db.withTransaction { if (db.works().get(work.id) == null) db.storeWork(work) }
    }

    /**
     * SOC-9: add a work seen on someone else's page to my list in one tap, with no form.
     * Only the status is set: no end date (decision 16), the visibility is my default one.
     */
    suspend fun quickAdd(work: WorkDto, status: EntryStatus, visibility: String): String {
        val entry = EntryEntity(
            id = newId(),
            workId = work.id,
            workType = work.type,
            status = status.apiValue,
            visibility = visibility
        )
        db.withTransaction {
            // The work comes from the server: keep the local copy when there is one.
            if (db.works().get(work.id) == null) db.storeWork(work)
            db.entries().upsert(entry)
        }
        requestSync()
        return entry.id
    }

    /** CLA-3: my new order for works of equal rating; synced like any other change. */
    suspend fun setTopRanks(ids: List<String>) {
        db.withTransaction {
            ids.forEachIndexed { rank, id ->
                val entry = db.entries().get(id) ?: return@forEachIndexed
                if (entry.topRank != rank) {
                    db.entries().upsert(
                        entry.copy(
                            topRank = rank,
                            syncState = SyncState.PENDING.value,
                            syncError = null
                        )
                    )
                }
            }
        }
        requestSync()
    }

    /** Soft delete locally; an entry never sent to the server is simply removed. */
    suspend fun delete(id: String) {
        val entry = db.entries().get(id) ?: return
        if (entry.updatedAt == null) {
            db.entries().delete(id)
        } else {
            db.entries().upsert(entry.copy(syncState = SyncState.DELETING.value))
            requestSync()
        }
    }
}
