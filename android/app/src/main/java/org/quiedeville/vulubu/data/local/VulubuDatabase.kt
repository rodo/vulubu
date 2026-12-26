package org.quiedeville.vulubu.data.local

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        WorkEntity::class,
        EntryEntity::class,
        TagEntity::class,
        EntryTagEntity::class,
        SyncMetaEntity::class
    ],
    version = 2,
    exportSchema = true,
    // 2: end date and ratings optional, status "planned" (decisions 15 to 17).
    autoMigrations = [AutoMigration(from = 1, to = 2)]
)
@TypeConverters(Converters::class)
abstract class VulubuDatabase : RoomDatabase() {
    abstract fun works(): WorkDao

    abstract fun entries(): EntryDao

    abstract fun tags(): TagDao

    abstract fun syncMeta(): SyncMetaDao

    companion object {
        const val NAME = "vulubu.db"

        fun build(context: Context): VulubuDatabase =
            Room.databaseBuilder(context, VulubuDatabase::class.java, NAME).build()
    }
}
