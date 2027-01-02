package org.quiedeville.vulubu.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    /** 1 → 2: end date and ratings become optional; the entries of version 1 are kept. */
    @Test
    fun version1MigratesTo2KeepingTheEntries() {
        helper.createDatabase("migration-test", 1).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state) VALUES ('w', 'film', 'Alien', '[]', '{}', 'none', 'synced')"
            )
            db.execSQL(
                "INSERT INTO entry (id, work_id, work_type, finished_on, status, " +
                    "rating_objective, " +
                    "rating_personal, review, quote, visibility, sync_state) " +
                    "VALUES ('e', 'w', 'film', '2026-12-01', 'finished', 4, 3, 'Top', '', " +
                    "'private', 'synced')"
            )
        }
        helper.runMigrationsAndValidate("migration-test", 2, true).use { db ->
            db.query(
                "SELECT finished_on, rating_objective, review FROM entry WHERE id = 'e'"
            ).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("2026-12-01", c.getString(0))
                assertEquals(4, c.getInt(1))
                assertEquals("Top", c.getString(2))
            }
            // Now allowed: no end date, not rated.
            db.execSQL(
                "INSERT INTO entry (id, work_id, work_type, finished_on, status, " +
                    "rating_objective, " +
                    "rating_personal, review, quote, visibility, sync_state) " +
                    "VALUES ('p', 'w', 'film', NULL, 'planned', NULL, NULL, '', '', " +
                    "'private', 'pending')"
            )
        }
    }

    /** 2 → 3: top_rank added, empty for the entries already there. */
    @Test
    fun version2MigratesTo3WithoutRanks() {
        helper.createDatabase("migration-3", 2).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state) VALUES ('w', 'book', 'Dune', '[]', '{}', 'none', 'synced')"
            )
            db.execSQL(
                "INSERT INTO entry (id, work_id, work_type, status, review, quote, visibility, " +
                    "sync_state) VALUES ('e', 'w', 'book', 'planned', '', '', 'private', 'synced')"
            )
        }
        helper.runMigrationsAndValidate("migration-3", 3, true).use { db ->
            db.query("SELECT top_rank FROM entry WHERE id = 'e'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.isNull(0))
            }
        }
    }

    @Test
    fun version3MigratesTo4KeepingTheReviewPrivate() {
        helper.createDatabase("migration-4", 3).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state) VALUES ('w', 'book', 'Dune', '[]', '{}', 'none', 'synced')"
            )
            db.execSQL(
                "INSERT INTO entry (id, work_id, work_type, status, review, quote, visibility, " +
                    "sync_state) VALUES ('e', 'w', 'book', 'planned', 'Mine', '', 'public', 'synced')"
            )
        }
        helper.runMigrationsAndValidate("migration-4", 4, true).use { db ->
            db.query("SELECT review, shared_note FROM entry WHERE id = 'e'").use { c ->
                assertTrue(c.moveToFirst())
                // Decision 20: the review is not copied into the shared note.
                assertEquals("Mine", c.getString(0))
                assertEquals("", c.getString(1))
            }
        }
    }

    /** 4 → 5: shows (issue #78); the entries are kept, without performance. */
    @Test
    fun version4MigratesTo5WithShows() {
        helper.createDatabase("migration-5", 4).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state) VALUES ('w', 'book', 'Dune', '[]', '{}', 'none', 'synced')"
            )
            db.execSQL(
                "INSERT INTO entry (id, work_id, work_type, status, review, shared_note, quote, " +
                    "visibility, sync_state) " +
                    "VALUES ('e', 'w', 'book', 'planned', '', '', '', 'private', 'synced')"
            )
        }
        helper.runMigrationsAndValidate("migration-5", 5, true).use { db ->
            db.query("SELECT performance_id FROM entry WHERE id = 'e'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.isNull(0))
            }
            db.execSQL("PRAGMA foreign_keys = ON")
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state) VALUES ('s', 'show', 'Feu !', '[]', '{}', 'none', 'pending')"
            )
            db.execSQL(
                "INSERT INTO venue (id, name, sync_state) VALUES ('v', 'Le Quartz', 'pending')"
            )
            db.execSQL(
                "INSERT INTO performance (id, work_id, venue_id, timezone, canceled, sync_state) " +
                    "VALUES ('p', 's', 'v', 'Europe/Paris', 0, 'pending')"
            )
            db.execSQL(
                "INSERT INTO entry (id, work_id, work_type, status, review, shared_note, quote, " +
                    "visibility, sync_state, performance_id) " +
                    "VALUES ('f', 's', 'show', 'finished', '', '', '', 'private', 'pending', 'p')"
            )
            // A performance that goes leaves its entries without performance.
            db.execSQL("DELETE FROM performance WHERE id = 'p'")
            db.query("SELECT performance_id FROM entry WHERE id = 'f'").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.isNull(0))
            }
        }
    }

    /** 5 → 6: work.synopsis, empty for the works already there. */
    @Test
    fun version5MigratesTo6WithEmptySynopses() {
        helper.createDatabase("migration-6", 5).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state) VALUES ('w', 'book', 'Dune', '[]', '{}', 'none', 'synced')"
            )
        }
        helper.runMigrationsAndValidate("migration-6", 6, true).use { db ->
            db.query("SELECT synopsis FROM work WHERE id = 'w'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("", c.getString(0))
            }
        }
    }

    /** 6 → 7 (decision 34): "followers" becomes "friends", so a waiting entry can sync. */
    @Test
    fun version6MigratesTo7WithFriendsInsteadOfFollowers() {
        helper.createDatabase("migration-7", 6).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state, synopsis) " +
                    "VALUES ('w', 'show', 'Le bourgeois gentilhomme', '[]', '{}', 'none', " +
                    "'synced', '')"
            )
            for ((id, visibility) in listOf("a" to "followers", "b" to "public")) {
                db.execSQL(
                    "INSERT INTO entry (id, work_id, work_type, status, review, shared_note, " +
                        "quote, visibility, sync_state) " +
                        "VALUES ('$id', 'w', 'show', 'planned', '', '', '', '$visibility', " +
                        "'pending')"
                )
            }
        }
        helper.runMigrationsAndValidate(
            "migration-7",
            7,
            true,
            VulubuDatabase.MIGRATION_6_7
        ).use { db ->
            db.query("SELECT id, visibility FROM entry ORDER BY id").use { c ->
                val rows = buildList {
                    while (c.moveToNext()) add(c.getString(0) to c.getString(1))
                }
                assertEquals(listOf("a" to "friends", "b" to "public"), rows)
            }
        }
    }

    /** 7 → 8: loans of my books (FIC-8, issue #160); the entries are kept, with no loan. */
    @Test
    fun version7MigratesTo8WithoutLoans() {
        helper.createDatabase("migration-8", 7).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state, synopsis) VALUES ('w', 'book', 'Dune', '[]', '{}', 'none', " +
                    "'synced', '')"
            )
            db.execSQL(
                "INSERT INTO entry (id, work_id, work_type, status, review, shared_note, quote, " +
                    "visibility, sync_state) VALUES ('e', 'w', 'book', 'planned', '', '', '', " +
                    "'private', 'synced')"
            )
        }
        helper.runMigrationsAndValidate("migration-8", 8, true).use { db ->
            db.query("SELECT COUNT(*) FROM loan").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
            db.query("SELECT id FROM entry").use { c -> assertTrue(c.moveToFirst()) }
        }
    }

    /** 8 → 9: books my friends lent me (issue #170); empty until the next sync. */
    @Test
    fun version8MigratesTo9WithoutBorrowedBooks() {
        helper.createDatabase("migration-9", 8).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state, synopsis) VALUES ('w', 'book', 'Dune', '[]', '{}', 'none', " +
                    "'synced', '')"
            )
        }
        helper.runMigrationsAndValidate("migration-9", 9, true).use { db ->
            db.query("SELECT COUNT(*) FROM borrowed_loan").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
            db.query("SELECT id FROM work").use { c -> assertTrue(c.moveToFirst()) }
        }
    }

    /** 9 → 10: my viewings waiting for the server (issue #139); none yet. */
    @Test
    fun version9MigratesTo10WithoutViewings() {
        helper.createDatabase("migration-10", 9).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state, synopsis) VALUES ('w', 'film', 'Alien', '[]', '{}', 'none', " +
                    "'synced', '')"
            )
        }
        helper.runMigrationsAndValidate("migration-10", 10, true).use { db ->
            db.query("SELECT COUNT(*) FROM viewing").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
            db.query("SELECT id FROM work").use { c -> assertTrue(c.moveToFirst()) }
        }
    }

    /** 10 → 11: entry.latest_viewing (issue #139); empty until the next sync. */
    @Test
    fun version10MigratesTo11WithoutLatestViewings() {
        helper.createDatabase("migration-11", 10).use { db ->
            db.execSQL(
                "INSERT INTO work (id, type, title, people, details_json, artwork_status, " +
                    "sync_state, synopsis) VALUES ('w', 'film', 'Alien', '[]', '{}', 'none', " +
                    "'synced', '')"
            )
            db.execSQL(
                "INSERT INTO entry (id, work_id, work_type, status, review, shared_note, quote, " +
                    "visibility, sync_state) VALUES ('e', 'w', 'film', 'planned', '', '', '', " +
                    "'private', 'synced')"
            )
        }
        helper.runMigrationsAndValidate("migration-11", 11, true).use { db ->
            db.query("SELECT latest_viewing FROM entry").use { c ->
                assertTrue(c.moveToFirst())
                assertTrue(c.isNull(0))
            }
        }
    }
}
