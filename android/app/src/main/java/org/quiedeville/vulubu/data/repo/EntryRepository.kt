package org.quiedeville.vulubu.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.Uuid7
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.data.local.VulubuDatabase
import org.quiedeville.vulubu.data.local.WorkEntity

/** My entries (FIC-1, FIC-2, FIC-6): every write goes to Room first, then the sync pushes it. */
class EntryRepository(private val db: VulubuDatabase, private val requestSync: () -> Unit) {
    fun observeAll(): Flow<List<EntryWithWork>> = db.entries().observeAll()

    fun observe(id: String): Flow<EntryWithWork?> = db.entries().observe(id)

    fun observeWork(id: String): Flow<WorkEntity?> = db.works().observe(id)

    fun observeTags(): Flow<List<String>> = db.tags().observeUsedLabels()

    fun observeUnsynced(): Flow<Int> = db.entries().observeUnsynced()

    suspend fun get(id: String): EntryEntity? = db.entries().get(id)

    suspend fun getWork(id: String): WorkEntity? = db.works().get(id)

    fun newId(): String = Uuid7.next().toString()

    suspend fun save(entry: EntryEntity, tags: List<String>) {
        db.withTransaction {
            db.entries().upsert(entry.copy(syncState = SyncState.PENDING.value, syncError = null))
            db.tags().setTags(entry.id, tags)
        }
        requestSync()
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
