package org.quiedeville.vulubu.data.repo

import androidx.room.withTransaction
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.quiedeville.vulubu.core.api.WorkDto
import org.quiedeville.vulubu.core.model.EntryStatus
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.core.model.SyncState
import org.quiedeville.vulubu.core.model.Uuid7
import org.quiedeville.vulubu.data.local.BorrowedBook
import org.quiedeville.vulubu.data.local.BorrowedLoanEntity
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.EntryWithWork
import org.quiedeville.vulubu.data.local.LentBook
import org.quiedeville.vulubu.data.local.LoanEntity
import org.quiedeville.vulubu.data.local.MyEntry
import org.quiedeville.vulubu.data.local.PerformanceWithVenue
import org.quiedeville.vulubu.data.local.ViewingEntity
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

    /** [viewing]: issue #139, the platform chosen in the form adds a viewing of the work. */
    suspend fun save(entry: EntryEntity, tags: List<String>, viewing: StreamingPlatform? = null) {
        db.withTransaction {
            db.entries().upsert(entry.copy(syncState = SyncState.PENDING.value, syncError = null))
            db.tags().setTags(entry.id, tags)
            if (viewing != null) db.viewings().upsert(newViewing(entry.workId, viewing))
        }
        requestSync()
    }

    /** Issue #139: I watched this film or series on [platform]; sent by the next sync. */
    suspend fun addViewing(workId: String, platform: StreamingPlatform) {
        db.viewings().upsert(newViewing(workId, platform))
        requestSync()
    }

    /** Issue #139: one not sent yet just goes; one on the server waits for the sync to delete it. */
    suspend fun deleteViewing(id: String, workId: String) {
        db.withTransaction {
            val local = db.viewings().get(id)
            if (local?.syncState == SyncState.PENDING.value) {
                db.viewings().delete(id)
            } else {
                val createdAt = local?.createdAt ?: Instant.now().toString()
                db.viewings().upsert(
                    ViewingEntity(
                        id,
                        workId,
                        local?.platform.orEmpty(),
                        createdAt,
                        SyncState.DELETING.value
                    )
                )
            }
        }
        requestSync()
    }

    /** Issue #139: my viewings of a work waiting for the server, the latest first. */
    fun observeViewings(workId: String): Flow<List<ViewingEntity>> =
        db.viewings().observeOfWork(workId)

    private fun newViewing(workId: String, platform: StreamingPlatform) =
        ViewingEntity(newId(), workId, platform.apiValue, Instant.now().toString())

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

    /** FIC-8: the loans of one of my books, the latest first. */
    fun observeLoans(entryId: String): Flow<List<LoanEntity>> = db.loans().observeOfEntry(entryId)

    /** FIC-8, screen 18: my loans with their book, those still lent first. */
    fun observeLentBooks(): Flow<List<LentBook>> = db.loans().observeLentBooks()

    /** Issue #170: the book a friend lent me now, if any (as the last sync found it). */
    fun observeBorrowed(workId: String): Flow<BorrowedLoanEntity?> =
        db.borrowed().observeOpenOfWork(workId)

    /** Issue #170: the books my friends lent me, the current ones first. */
    fun observeBorrowedBooks(): Flow<List<BorrowedBook>> = db.borrowed().observeBorrowedBooks()

    /**
     * Issue #170: a book lent to me, added to my vulubu "to read" from the "Borrowed books" list
     * (its work is in Room since the sync). Returns the new entry's id, or null without the work.
     */
    suspend fun addBorrowed(workId: String, visibility: String): String? {
        val work = db.works().get(workId) ?: return null
        val entry = EntryEntity(
            id = newId(),
            workId = work.id,
            workType = work.type,
            status = EntryStatus.PLANNED.apiValue,
            visibility = visibility
        )
        db.entries().upsert(entry)
        requestSync()
        return entry.id
    }

    /**
     * FIC-8: lends the book of one of my entries to a friend, today. Offline like any change of
     * the entry: the loan travels with it. Nothing while the book is already lent.
     */
    suspend fun lend(
        entryId: String,
        borrower: String,
        avatarUrl: String?,
        today: LocalDate = LocalDate.now()
    ) {
        db.withTransaction {
            val entry = db.entries().get(entryId) ?: return@withTransaction
            if (db.loans().ofEntry(entryId).any { it.returnedOn == null }) return@withTransaction
            db.loans().upsert(
                LoanEntity(
                    id = newId(),
                    entryId = entryId,
                    borrowerPseudo = borrower,
                    borrowerAvatarUrl = avatarUrl,
                    lentOn = today.toString()
                )
            )
            markPending(entry)
        }
        requestSync()
    }

    /** FIC-8: "I got it back": ends the open loan today. */
    suspend fun getBack(entryId: String, today: LocalDate = LocalDate.now()) {
        db.withTransaction {
            val entry = db.entries().get(entryId) ?: return@withTransaction
            val open = db.loans().ofEntry(entryId).firstOrNull { it.returnedOn == null }
                ?: return@withTransaction
            // The phone's date went back since the loan: never before it.
            val returned = maxOf(today, LocalDate.parse(open.lentOn))
            db.loans().upsert(open.copy(returnedOn = returned.toString()))
            markPending(entry)
        }
        requestSync()
    }

    private suspend fun markPending(entry: EntryEntity) {
        db.entries().upsert(entry.copy(syncState = SyncState.PENDING.value, syncError = null))
    }
}
