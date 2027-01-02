package org.quiedeville.vulubu.data.local

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation

/* Local model (docs/data-model.md § 9): my entries, their works and my tags. */

@Entity(tableName = "work")
data class WorkEntity(
    @PrimaryKey val id: String,
    val type: String,
    val title: String,
    @ColumnInfo(name = "original_title") val originalTitle: String? = null,
    val year: Int? = null,
    /** Issue #79: kept for a show typed offline, sent with it; the server's otherwise. */
    @ColumnInfo(defaultValue = "") val synopsis: String = "",
    val people: List<String> = emptyList(),
    /** `details` of the API, as JSON: its content depends on [type]. */
    @ColumnInfo(name = "details_json") val detailsJson: String = "{}",
    @ColumnInfo(name = "artwork_status") val artworkStatus: String = "none",
    @ColumnInfo(name = "artwork_url") val artworkUrl: String? = null,
    @ColumnInfo(name = "thumbnail_url") val thumbnailUrl: String? = null,
    /** Copy of the artwork in the app's internal storage, for offline use. */
    @ColumnInfo(name = "local_artwork") val localArtwork: String? = null,
    /** `pending` for a work typed by hand offline, not on the server yet. */
    @ColumnInfo(name = "sync_state") val syncState: String = "synced"
)

/** A venue of my shows' performances (issue #78), or one created offline (`pending`). */
@Entity(tableName = "venue", indices = [Index("sync_state")])
data class VenueEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "street_address") val streetAddress: String? = null,
    @ColumnInfo(name = "postal_code") val postalCode: String? = null,
    val city: String? = null,
    val insee: String? = null,
    val country: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val website: String? = null,
    @ColumnInfo(name = "datatourisme_uuid") val datatourismeUuid: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = "synced"
)

/**
 * A performance of a show of my entries (issue #78), or one added offline (`pending`).
 * Removed with its show; a venue cannot go while a performance holds it.
 */
@Entity(
    tableName = "performance",
    foreignKeys = [
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["work_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = VenueEntity::class,
            parentColumns = ["id"],
            childColumns = ["venue_id"]
        )
    ],
    indices = [Index("work_id"), Index("venue_id"), Index("sync_state")]
)
data class PerformanceEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "work_id") val workId: String,
    @ColumnInfo(name = "venue_id") val venueId: String,
    val hall: String? = null,
    /** ISO date (yyyy-mm-dd); null when unknown. */
    @ColumnInfo(name = "starts_on") val startsOn: String? = null,
    /** Local time (hh:mm:ss) in [timezone]. */
    @ColumnInfo(name = "starts_at") val startsAt: String? = null,
    @ColumnInfo(name = "ends_at") val endsAt: String? = null,
    val timezone: String = "Europe/Paris",
    val canceled: Boolean = false,
    @ColumnInfo(name = "sync_state") val syncState: String = "synced"
)

@Entity(
    tableName = "entry",
    foreignKeys = [
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["work_id"]
        ),
        // A performance that goes (refused by the server, removed from the show) leaves the
        // entry without performance.
        ForeignKey(
            entity = PerformanceEntity::class,
            parentColumns = ["id"],
            childColumns = ["performance_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index("work_id"),
        Index("work_type", "finished_on"),
        Index("sync_state"),
        Index("performance_id")
    ]
)
data class EntryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "work_id") val workId: String,
    @ColumnInfo(name = "work_type") val workType: String,
    /** ISO date (yyyy-mm-dd): sorts as text; null = no end date. */
    @ColumnInfo(name = "finished_on") val finishedOn: String? = null,
    val status: String = "planned",
    /** null = not rated, which is not 0. */
    @ColumnInfo(name = "rating_objective") val ratingObjective: Int? = null,
    @ColumnInfo(name = "rating_personal") val ratingPersonal: Int? = null,
    /** Mine only, never shown to others (decision 20). */
    val review: String = "",
    /** What others see of this entry when it is shared. */
    @ColumnInfo(name = "shared_note", defaultValue = "") val sharedNote: String = "",
    val quote: String = "",
    val visibility: String = "private",
    @ColumnInfo(name = "book_format") val bookFormat: String? = null,
    val medium: String? = null,
    @ColumnInfo(name = "language_version") val languageVersion: String? = null,
    @ColumnInfo(name = "seasons_watched") val seasonsWatched: List<Int>? = null,
    /** My order between works of equal rating in my top (CLA-3), smallest first. */
    @ColumnInfo(name = "top_rank") val topRank: Int? = null,
    /** Issue #78: the performance of the show I saw; null for the other types. */
    @ColumnInfo(name = "performance_id") val performanceId: String? = null,
    /** Issue #139: the platform of my latest viewing of the work, from the server; never sent. */
    @ColumnInfo(name = "latest_viewing") val latestViewing: String? = null,
    /** Server `updated_at` of the last version known; null until first pushed. */
    @ColumnInfo(name = "updated_at") val updatedAt: String? = null,
    @ColumnInfo(name = "sync_state") val syncState: String = "pending",
    /** Last refusal of the server for this entry (400), shown to the user. */
    @ColumnInfo(name = "sync_error") val syncError: String? = null
)

/** A tag of mine; [key] is the lower-case label (tags are unique whatever the case). */
@Entity(tableName = "tag")
data class TagEntity(@PrimaryKey val key: String, val label: String)

@Entity(
    tableName = "entry_tag",
    primaryKeys = ["entry_id", "tag_key"],
    foreignKeys = [
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["key"],
            childColumns = ["tag_key"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tag_key")]
)
data class EntryTagEntity(
    @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "tag_key") val tagKey: String
)

/** Sync cursor (`since`) and time of the last sync. */
@Entity(tableName = "sync_meta")
data class SyncMetaEntity(@PrimaryKey val key: String, val value: String)

/** One of my entries, reduced to what tells whether a work is already in my list. */
data class MyEntry(
    val id: String,
    @ColumnInfo(name = "work_id") val workId: String,
    val status: String
)

/** A performance with its venue, as the entry form lists them (issue #79). */
data class PerformanceWithVenue(
    @Embedded val performance: PerformanceEntity,
    @Relation(parentColumn = "venue_id", entityColumn = "id") val venue: VenueEntity
)

/** An entry with its work and tags, as the screens show it. */
data class EntryWithWork(
    @Embedded val entry: EntryEntity,
    @Relation(parentColumn = "work_id", entityColumn = "id") val work: WorkEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "key",
        associateBy = Junction(
            EntryTagEntity::class,
            parentColumn = "entry_id",
            entityColumn = "tag_key"
        )
    )
    val tags: List<TagEntity>
)

/**
 * FIC-8: a loan of one of my books (issue #160), sent and received with its entry: changing it
 * makes the entry `pending`. [borrowerPseudo] is null once the borrower's account is deleted.
 */
@Entity(
    tableName = "loan",
    foreignKeys = [
        ForeignKey(
            entity = EntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("entry_id")]
)
data class LoanEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "entry_id") val entryId: String,
    @ColumnInfo(name = "borrower_pseudo") val borrowerPseudo: String?,
    @ColumnInfo(name = "borrower_avatar_url") val borrowerAvatarUrl: String? = null,
    /** ISO dates. */
    @ColumnInfo(name = "lent_on") val lentOn: String,
    @ColumnInfo(name = "returned_on") val returnedOn: String? = null
)

/** A loan with its book, for the "Lent books" list (screen 18). */
data class LentBook(
    @Embedded val loan: LoanEntity,
    @ColumnInfo(name = "work_id") val workId: String,
    val title: String,
    val people: List<String>,
    @ColumnInfo(name = "thumbnail_url") val thumbnailUrl: String?,
    @ColumnInfo(name = "local_artwork") val localArtwork: String?
)

/**
 * Issue #170: a book a friend lent me, read only (`me/borrowed/`), refreshed whole at each sync.
 * [lenderPseudo] is null once the lender's account is deleted.
 */
@Entity(
    tableName = "borrowed_loan",
    foreignKeys = [
        ForeignKey(
            entity = WorkEntity::class,
            parentColumns = ["id"],
            childColumns = ["work_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("work_id")]
)
data class BorrowedLoanEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "work_id") val workId: String,
    @ColumnInfo(name = "lender_pseudo") val lenderPseudo: String?,
    @ColumnInfo(name = "lender_avatar_url") val lenderAvatarUrl: String? = null,
    /** ISO dates. */
    @ColumnInfo(name = "lent_on") val lentOn: String,
    @ColumnInfo(name = "returned_on") val returnedOn: String? = null
)

/** A book lent to me with its work and my entry of it, if any (the "Borrowed books" list). */
data class BorrowedBook(
    @Embedded val loan: BorrowedLoanEntity,
    val title: String,
    val people: List<String>,
    @ColumnInfo(name = "thumbnail_url") val thumbnailUrl: String?,
    @ColumnInfo(name = "local_artwork") val localArtwork: String?,
    @ColumnInfo(name = "my_entry_id") val myEntryId: String?
)

/**
 * Issue #139: one of my viewings waiting for the server: `pending` to send, `deleting` to delete.
 * Once sent it leaves the table; the viewings are read online, on the work page. No foreign key:
 * the work of a viewing added from its page is not always stored.
 */
@Entity(tableName = "viewing", indices = [Index("work_id")])
data class ViewingEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "work_id") val workId: String,
    val platform: String,
    /** ISO instant, when it was added on this phone. */
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "sync_state") val syncState: String = "pending"
)
