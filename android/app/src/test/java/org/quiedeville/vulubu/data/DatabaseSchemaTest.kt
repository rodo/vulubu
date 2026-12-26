package org.quiedeville.vulubu.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.data.local.VulubuDatabase
import org.robolectric.annotation.Config

/**
 * The exported schema of each version is committed (app/schemas). Every new
 * version adds a migration test here, starting from the previous schema.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DatabaseSchemaTest {
    @get:Rule
    val helper =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            VulubuDatabase::class.java
        )

    @Test
    fun version1MatchesTheExportedSchema() {
        helper.createDatabase("schema-test", 1).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state) " +
                    "VALUES ('w', 'book', 'Dune', '[]', '{}', 'none', 'synced')"
            )
            db.execSQL(
                "INSERT INTO entry (id, work_id, work_type, finished_on, status, " +
                    "rating_objective, " +
                    "rating_personal, review, quote, visibility, sync_state) " +
                    "VALUES ('e', 'w', 'book', '2026-12-01', 'finished', 4, 3, '', '', " +
                    "'private', 'pending')"
            )
        }
        helper.runMigrationsAndValidate("schema-test", 1, true)
    }
}
