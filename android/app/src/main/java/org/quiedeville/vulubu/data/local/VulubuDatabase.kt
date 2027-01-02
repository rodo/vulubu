package org.quiedeville.vulubu.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WorkEntity::class,
        EntryEntity::class,
        TagEntity::class,
        EntryTagEntity::class,
        SyncMetaEntity::class,
        VenueEntity::class,
        PerformanceEntity::class,
        LoanEntity::class,
        BorrowedLoanEntity::class,
        ViewingEntity::class
    ],
    version = 11,
    exportSchema = true,
    // 2: end date and ratings optional, status "planned" (decisions 15 to 17).
    // 3: top_rank, my order in my top (CLA-3).
    // 4: shared_note, the text others see of a shared entry (decision 20).
    // 5: shows (issue #78): venue and performance tables, entry.performance_id.
    // 6: work.synopsis, for a show typed offline (issue #79).
    // 7: visibility "followers" renamed "friends" (decision 34), see MIGRATION_6_7.
    // 8: loans of my books (FIC-8, issue #160).
    // 9: books my friends lent me (issue #170).
    // 10: my viewings waiting for the server (issue #139).
    // 11: entry.latest_viewing, my latest viewing of its work (issue #139).
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
        AutoMigration(from = 10, to = 11)
    ]
)
@TypeConverters(Converters::class)
abstract class VulubuDatabase : RoomDatabase() {
    abstract fun works(): WorkDao

    abstract fun entries(): EntryDao

    abstract fun tags(): TagDao

    abstract fun syncMeta(): SyncMetaDao

    abstract fun venues(): VenueDao

    abstract fun performances(): PerformanceDao

    abstract fun loans(): LoanDao

    abstract fun borrowed(): BorrowedLoanDao

    abstract fun viewings(): ViewingDao

    companion object {
        const val NAME = "vulubu.db"

        fun build(context: Context): VulubuDatabase =
            Room.databaseBuilder(context, VulubuDatabase::class.java, NAME)
                .addMigrations(MIGRATION_6_7)
                .build()

        /**
         * Decision 34: the server renamed "followers" to "friends" and refuses the old value, so
         * an entry still waiting with it would never sync. Same level, same meaning.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE entry SET visibility = 'friends' WHERE visibility = 'followers'")
            }
        }
    }
}
