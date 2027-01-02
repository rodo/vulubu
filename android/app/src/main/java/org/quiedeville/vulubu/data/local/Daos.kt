package org.quiedeville.vulubu.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkDao {
    @Upsert
    suspend fun upsert(work: WorkEntity)

    @Query("SELECT * FROM work WHERE id = :id")
    suspend fun get(id: String): WorkEntity?

    @Query("SELECT * FROM work WHERE id = :id")
    fun observe(id: String): Flow<WorkEntity?>

    @Query("SELECT * FROM work WHERE sync_state = 'pending'")
    suspend fun pending(): List<WorkEntity>

    @Query(
        "SELECT * FROM work WHERE artwork_url IS NOT NULL AND local_artwork IS NULL AND id IN (SELECT work_id FROM entry)"
    )
    suspend fun missingLocalArtwork(): List<WorkEntity>

    @Query("UPDATE work SET local_artwork = :path WHERE id = :id")
    suspend fun setLocalArtwork(id: String, path: String)

    @Query("DELETE FROM work WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface EntryDao {
    @Transaction
    @Query("SELECT * FROM entry WHERE sync_state != 'deleting' ORDER BY finished_on DESC, id DESC")
    fun observeAll(): Flow<List<EntryWithWork>>

    @Transaction
    @Query("SELECT * FROM entry WHERE id = :id")
    fun observe(id: String): Flow<EntryWithWork?>

    @Query("SELECT * FROM entry WHERE id = :id")
    suspend fun get(id: String): EntryEntity?

    @Upsert
    suspend fun upsert(entry: EntryEntity)

    @Query("SELECT * FROM entry WHERE sync_state = :state")
    suspend fun withState(state: String): List<EntryEntity>

    @Query("UPDATE entry SET work_id = :newId WHERE work_id = :oldId")
    suspend fun moveToWork(oldId: String, newId: String)

    /** Issue #78: the server already had this performance under another id. */
    @Query("UPDATE entry SET performance_id = :newId WHERE performance_id = :oldId")
    suspend fun moveToPerformance(oldId: String, newId: String)

    @Query("DELETE FROM entry WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT count(*) FROM entry WHERE sync_state != 'synced'")
    fun observeUnsynced(): Flow<Int>

    /** Oldest first: the last row of a work is my latest entry for it (ids are UUIDv7). */
    @Query("SELECT id, work_id, status FROM entry WHERE sync_state != 'deleting' ORDER BY id")
    fun observeMine(): Flow<List<MyEntry>>
}

@Dao
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTags(tags: List<TagEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLinks(links: List<EntryTagEntity>)

    @Query("DELETE FROM entry_tag WHERE entry_id = :entryId")
    suspend fun clearLinks(entryId: String)

    @Query(
        "SELECT tag.label FROM tag JOIN entry_tag ON tag.key = entry_tag.tag_key WHERE entry_tag.entry_id = :entryId ORDER BY tag.key"
    )
    suspend fun labelsOf(entryId: String): List<String>

    @Query("SELECT label FROM tag WHERE key IN (SELECT tag_key FROM entry_tag) ORDER BY key")
    fun observeUsedLabels(): Flow<List<String>>

    @Transaction
    suspend fun setTags(entryId: String, labels: List<String>) {
        clearLinks(entryId)
        val tags = labels.map { TagEntity(it.lowercase(), it) }
        insertTags(tags)
        insertLinks(tags.map { EntryTagEntity(entryId, it.key) })
    }
}

@Dao
interface VenueDao {
    @Upsert
    suspend fun upsert(venue: VenueEntity)

    @Upsert
    suspend fun upsertAll(venues: List<VenueEntity>)

    @Query("SELECT * FROM venue WHERE id = :id")
    suspend fun get(id: String): VenueEntity?

    @Query("SELECT * FROM venue WHERE sync_state = 'pending'")
    suspend fun pending(): List<VenueEntity>

    @Query("DELETE FROM venue WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface PerformanceDao {
    @Upsert
    suspend fun upsertAll(performances: List<PerformanceEntity>)

    @Query("SELECT * FROM performance WHERE id = :id")
    suspend fun get(id: String): PerformanceEntity?

    /** A show's performances, the dated ones first, soonest first. */
    @Query(
        "SELECT * FROM performance WHERE work_id = :workId " +
            "ORDER BY starts_on IS NULL, starts_on, starts_at IS NULL, starts_at, id"
    )
    suspend fun ofWork(workId: String): List<PerformanceEntity>

    /** A show's performances with their venues, the dated ones first, soonest first. */
    @Transaction
    @Query(
        "SELECT * FROM performance WHERE work_id = :workId " +
            "ORDER BY starts_on IS NULL, starts_on, starts_at IS NULL, starts_at, id"
    )
    fun observeOfWork(workId: String): Flow<List<PerformanceWithVenue>>

    @Query("SELECT * FROM performance WHERE sync_state = 'pending'")
    suspend fun pending(): List<PerformanceEntity>

    @Query("UPDATE performance SET venue_id = :newId WHERE venue_id = :oldId")
    suspend fun moveToVenue(oldId: String, newId: String)

    /** The performances the server no longer lists for a show; the pending ones stay. */
    @Query(
        "DELETE FROM performance WHERE work_id = :workId AND sync_state = 'synced' " +
            "AND id NOT IN (:keep)"
    )
    suspend fun deleteSyncedExcept(workId: String, keep: List<String>)

    @Query("DELETE FROM performance WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface SyncMetaDao {
    @Query("SELECT value FROM sync_meta WHERE key = :key")
    suspend fun get(key: String): String?

    @Query("SELECT value FROM sync_meta WHERE key = :key")
    fun observe(key: String): Flow<String?>

    @Upsert
    suspend fun put(meta: SyncMetaEntity)
}

@Dao
interface LoanDao {
    @Upsert
    suspend fun upsert(loan: LoanEntity)

    @Query("DELETE FROM loan WHERE entry_id = :entryId")
    suspend fun clear(entryId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(loans: List<LoanEntity>)

    /** The server's loans of an entry, in place of the local ones. */
    @Transaction
    suspend fun replace(entryId: String, loans: List<LoanEntity>) {
        clear(entryId)
        insertAll(loans)
    }

    @Query("SELECT * FROM loan WHERE entry_id = :entryId ORDER BY lent_on DESC, id DESC")
    suspend fun ofEntry(entryId: String): List<LoanEntity>

    @Query("SELECT * FROM loan WHERE entry_id = :entryId ORDER BY lent_on DESC, id DESC")
    fun observeOfEntry(entryId: String): Flow<List<LoanEntity>>

    @Query(
        "SELECT loan.*, work.id AS work_id, work.title, work.people, work.thumbnail_url, " +
            "work.local_artwork FROM loan JOIN entry ON entry.id = loan.entry_id " +
            "JOIN work ON work.id = entry.work_id WHERE entry.sync_state != 'deleting' " +
            "ORDER BY loan.returned_on IS NOT NULL, loan.returned_on DESC, loan.lent_on DESC"
    )
    fun observeLentBooks(): Flow<List<LentBook>>
}

/** Issue #170: the books my friends lent me, as the last sync found them. */
@Dao
interface BorrowedLoanDao {
    @Query("DELETE FROM borrowed_loan")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(loans: List<BorrowedLoanEntity>)

    /** The server's list, in place of the one stored. */
    @Transaction
    suspend fun replaceAll(loans: List<BorrowedLoanEntity>) {
        clear()
        insertAll(loans)
    }

    @Query("SELECT * FROM borrowed_loan ORDER BY id")
    suspend fun all(): List<BorrowedLoanEntity>

    /** The book lent to me now, for the detail of my entry of it. */
    @Query(
        "SELECT * FROM borrowed_loan WHERE work_id = :workId AND returned_on IS NULL " +
            "ORDER BY lent_on DESC LIMIT 1"
    )
    fun observeOpenOfWork(workId: String): Flow<BorrowedLoanEntity?>

    @Query(
        "SELECT borrowed_loan.*, work.title, work.people, work.thumbnail_url, " +
            "work.local_artwork, (SELECT entry.id FROM entry WHERE entry.work_id = " +
            "borrowed_loan.work_id AND entry.sync_state != 'deleting' ORDER BY entry.id DESC " +
            "LIMIT 1) AS my_entry_id FROM borrowed_loan " +
            "JOIN work ON work.id = borrowed_loan.work_id " +
            "ORDER BY borrowed_loan.returned_on IS NOT NULL, borrowed_loan.returned_on DESC, " +
            "borrowed_loan.lent_on DESC"
    )
    fun observeBorrowedBooks(): Flow<List<BorrowedBook>>
}

/** Issue #139: my viewings waiting for the server. */
@Dao
interface ViewingDao {
    @Upsert
    suspend fun upsert(viewing: ViewingEntity)

    @Query("SELECT * FROM viewing WHERE sync_state = :state ORDER BY created_at, id")
    suspend fun withState(state: String): List<ViewingEntity>

    @Query("SELECT * FROM viewing WHERE id = :id")
    suspend fun get(id: String): ViewingEntity?

    @Query("SELECT * FROM viewing WHERE work_id = :workId ORDER BY created_at DESC, id DESC")
    fun observeOfWork(workId: String): Flow<List<ViewingEntity>>

    @Query("DELETE FROM viewing WHERE id = :id")
    suspend fun delete(id: String)

    /** A manual work the server replaced with its own (pushWorks). */
    @Query("UPDATE viewing SET work_id = :newId WHERE work_id = :oldId")
    suspend fun moveToWork(oldId: String, newId: String)
}
