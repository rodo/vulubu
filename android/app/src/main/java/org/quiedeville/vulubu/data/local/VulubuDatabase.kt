package org.quiedeville.vulubu.data.local

import android.content.Context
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
    version = 1,
    exportSchema = true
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
