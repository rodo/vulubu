package org.quiedeville.vulubu.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.local.PerformanceEntity
import org.quiedeville.vulubu.data.local.VenueEntity
import org.quiedeville.vulubu.data.local.WorkEntity
import org.quiedeville.vulubu.data.repo.ManualWork
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.testing.TestEnv
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SyncerTest {
    private val env = TestEnv()
    private val api = env.api
    private val db = env.db
    private val syncer = Syncer(api, db)
    private val repo = env.container.entries

    private val workId = "01940000-0000-7000-8000-000000000001"

    @After
    fun tearDown() = env.close()

    private suspend fun localWork() {
        db.works().upsert(api.addWork(workId).toEntity())
    }

    private fun entry(id: String, rating: Int = 4) = EntryEntity(
        id = id,
        workId = workId,
        workType = "book",
        finishedOn = "2026-12-01",
        ratingObjective = rating,
        ratingPersonal = 2
    )

    @Test
    fun pushesPendingEntriesWithTheirTags() = runTest {
        localWork()
        repo.save(entry("e1"), listOf("Polar", "SF"))
        assertEquals(1, env.scheduler.now) // a local write asks for a sync
        syncer.sync()
        val remote = api.entries.getValue("e1")
        assertEquals(listOf("Polar", "SF"), remote.tags)
        val local = db.entries().get("e1")!!
        assertEquals("synced", local.syncState)
        assertEquals(remote.updatedAt, local.updatedAt)
    }

    @Test
    fun pullsEntriesFromOtherDevicesAndKeepsTheCursor() = runTest {
        api.addWork(workId)
        api.remoteEntry("r1", workId)
        api.remoteEntry("r2", workId)
        syncer.sync()
        assertEquals(listOf("r2", "r1"), repo.observeAll().first().map { it.entry.id })
        assertEquals(listOf("polar"), repo.observeAll().first().first().tags.map { it.label })
        val cursor = db.syncMeta().get(Syncer.CURSOR)
        assertEquals(api.entries.getValue("r2").updatedAt, cursor)
        syncer.sync()
        assertTrue(api.calls.contains("sync:$cursor:"))
    }

    @Test
    fun anUpdateThatKnowsMoreTypesSyncsFromScratchOnce() = runTest {
        api.addWork(workId)
        api.remoteEntry("r1", workId)
        // The cursor left by a version that did not know videos (no types recorded).
        db.syncMeta().put(
            org.quiedeville.vulubu.data.local.SyncMetaEntity(Syncer.CURSOR, "2026-12-01T00:00:00Z")
        )
        syncer.sync()
        assertTrue(api.calls.contains("sync::"))
        assertEquals("book,film,series,video,show", db.syncMeta().get(Syncer.TYPES))
        val cursor = db.syncMeta().get(Syncer.CURSOR)
        syncer.sync()
        assertTrue(api.calls.contains("sync:$cursor:"))
    }

    @Test
    fun pagesAreFollowed() = runTest {
        api.addWork(workId)
        repeat(5) { api.remoteEntry("r$it", workId) }
        api.pageSize = 2
        syncer.sync()
        assertEquals(5, repo.observeAll().first().size)
        assertEquals(3, api.calls.count { it.startsWith("sync:") })
    }

    @Test
    fun aLocalChangeNotPushedWinsOverThePulledVersion() = runTest {
        api.addWork(workId)
        api.remoteEntry("e1", workId, rating = 1)
        syncer.sync()
        // Edited offline, then the server changes it too (another device).
        repo.save(db.entries().get("e1")!!.copy(ratingObjective = 5), listOf("mine"))
        api.remoteEntry("e1", workId, rating = 0)
        syncer.sync()
        // The push happens first: last write wins, and it is ours.
        assertEquals(5, api.entries.getValue("e1").ratingObjective)
        assertEquals(5, db.entries().get("e1")!!.ratingObjective)
    }

    @Test
    fun deletionsGoBothWays() = runTest {
        api.addWork(workId)
        api.remoteEntry("mine", workId)
        api.remoteEntry("other", workId)
        syncer.sync()
        repo.delete("mine")
        // Hidden at once.
        assertEquals(listOf("other"), repo.observeAll().first().map { it.entry.id })
        api.deleteEntry("other")
        syncer.sync()
        assertTrue(api.entries.getValue("mine").deleted)
        assertNull(db.entries().get("mine"))
        assertNull(db.entries().get("other"))
    }

    @Test
    fun anEntryNeverPushedIsSimplyRemoved() = runTest {
        localWork()
        repo.save(entry("draft"), emptyList())
        repo.delete("draft")
        syncer.sync()
        assertNull(db.entries().get("draft"))
        assertTrue(api.calls.none { it.startsWith("delete:") || it.startsWith("put:") })
    }

    @Test
    fun aManualWorkIsCreatedOnTheServerFirst() = runTest {
        val id = env.container.catalog.createManual(
            ManualWork(WorkType.SERIES, "Ma série", seasonCount = 3)
        )
        db.entries().upsert(
            entry("e1").copy(workId = id, workType = "series", seasonsWatched = listOf(1, 2))
        )
        syncer.sync()
        assertEquals(
            listOf("createManual:$id", "put:e1"),
            api.calls.filter { !it.startsWith("sync") && it != "borrowed" }
        )
        assertEquals("synced", db.works().get(id)!!.syncState)
        assertEquals(listOf(1, 2), api.entries.getValue("e1").seasonsWatched)
    }

    @Test
    fun aManualWorkAlreadyCataloguedMovesItsEntries() = runTest {
        api.addWork(workId)
        api.manualWorkAnswer = workId // same ISBN: the server returns the existing work
        val id = env.container.catalog.createManual(
            ManualWork(WorkType.BOOK, "Dune", isbn13 = "9782266320481")
        )
        db.entries().upsert(entry("e1").copy(workId = id))
        syncer.sync()
        assertNull(db.works().get(id))
        assertEquals(workId, db.entries().get("e1")!!.workId)
        assertEquals(workId, api.entries.getValue("e1").work.id)
    }

    @Test
    fun anEntryRefusedByTheServerStaysLocalWithTheReason() = runTest {
        localWork()
        repo.save(entry("bad"), emptyList())
        repo.save(entry("good"), emptyList())
        api.refusedEntries += "bad"
        syncer.sync()
        val bad = db.entries().get("bad")!!
        assertEquals("pending", bad.syncState)
        assertEquals("The rating must be 0 to 5.", bad.syncError)
        assertEquals("synced", db.entries().get("good")!!.syncState)
        assertNotNull(db.syncMeta().get(Syncer.LAST_SYNC))
    }

    /* Issue #78: shows, their venues and performances. */

    private val showId = "01940000-0000-7000-8000-0000000000s1"

    private suspend fun offlineShow(venueState: String = "pending") {
        db.works().upsert(WorkEntity(showId, "show", "Feu !", syncState = "pending"))
        db.venues().upsert(VenueEntity("v1", "Le Quartz", city = "Brest", syncState = venueState))
        db.performances().upsertAll(
            listOf(
                PerformanceEntity(
                    "p1",
                    showId,
                    "v1",
                    startsOn = "2027-01-15",
                    syncState = "pending"
                )
            )
        )
    }

    private fun showEntry(id: String, performanceId: String?) = EntryEntity(
        id = id,
        workId = showId,
        workType = "show",
        status = "finished",
        finishedOn = "2026-12-01",
        performanceId = performanceId
    )

    @Test
    fun aShowCreatedOfflineGoesVenueFirstThenShowThenEntry() = runTest {
        offlineShow()
        db.entries().upsert(showEntry("e1", "p1"))
        syncer.sync()
        assertEquals(
            listOf("createVenue:v1", "createManual:$showId", "put:e1"),
            api.calls.filter { !it.startsWith("sync") && it != "borrowed" }
        )
        // The show went with its performance: nothing more to send.
        assertEquals("p1", api.works.getValue(showId).performances.single().id)
        assertEquals("p1", api.entries.getValue("e1").performanceId)
        assertEquals("synced", db.venues().get("v1")!!.syncState)
        assertEquals("synced", db.performances().get("p1")!!.syncState)
        assertEquals("p1", db.entries().get("e1")!!.performanceId)
        // Sent again, nothing happens twice.
        api.calls.clear()
        syncer.sync()
        assertTrue(api.calls.all { it.startsWith("sync") || it == "borrowed" })
    }

    @Test
    fun aKnownVenueReplacesTheOneCreatedOffline() = runTest {
        api.addVenue("v0")
        api.venueAnswer = "v0"
        offlineShow()
        syncer.sync()
        assertNull(db.venues().get("v1"))
        assertEquals("v0", db.performances().get("p1")!!.venueId)
        assertEquals("v0", api.works.getValue(showId).performances.single().venue.id)
    }

    @Test
    fun aPerformanceAddedOfflineToAShowOnTheServer() = runTest {
        api.addVenue("v1")
        api.addShow(showId, venueId = "v1", performanceIds = arrayOf("p0"))
        api.remoteEntry("r1", showId)
        syncer.sync()
        db.performances().upsertAll(
            listOf(
                PerformanceEntity(
                    "p2",
                    showId,
                    "v1",
                    startsOn = "2027-02-01",
                    syncState = "pending"
                )
            )
        )
        repo.save(showEntry("e1", "p2"), emptyList())
        api.calls.clear()
        syncer.sync()
        assertEquals(
            listOf("addPerformance:p2", "put:e1"),
            api.calls.filter { !it.startsWith("sync") && it != "borrowed" }
        )
        assertEquals("synced", db.performances().get("p2")!!.syncState)
        assertEquals("p2", api.entries.getValue("e1").performanceId)
    }

    @Test
    fun aPerformanceTheShowAlreadyHadMovesItsEntries() = runTest {
        api.addVenue("v1")
        api.addShow(showId, venueId = "v1", performanceIds = arrayOf("p0"))
        api.remoteEntry("r1", showId)
        syncer.sync()
        api.performanceAnswer = "p0"
        db.performances().upsertAll(
            listOf(
                PerformanceEntity(
                    "p2",
                    showId,
                    "v1",
                    startsOn = "2027-01-15",
                    syncState = "pending"
                )
            )
        )
        repo.save(showEntry("e1", "p2"), emptyList())
        syncer.sync()
        assertNull(db.performances().get("p2"))
        assertEquals("p0", db.entries().get("e1")!!.performanceId)
        assertEquals("p0", api.entries.getValue("e1").performanceId)
    }

    @Test
    fun aPerformanceRefusedForGoodIsDroppedAndTheEntryStillGoes() = runTest {
        api.addVenue("v1")
        api.addShow(showId, venueId = "v1", performanceIds = arrayOf("p0"))
        api.remoteEntry("r1", showId)
        syncer.sync()
        api.refusedPerformances += "p2"
        db.performances().upsertAll(
            listOf(PerformanceEntity("p2", showId, "v1", syncState = "pending"))
        )
        repo.save(showEntry("e1", "p2"), emptyList())
        syncer.sync()
        assertNull(db.performances().get("p2"))
        assertNull(db.entries().get("e1")!!.performanceId)
        assertEquals("synced", db.entries().get("e1")!!.syncState)
        assertNull(api.entries.getValue("e1").performanceId)
    }

    @Test
    fun pulledShowsBringTheirPerformancesAndDropTheRemovedOnes() = runTest {
        api.addVenue("v1")
        api.addShow(showId, venueId = "v1", performanceIds = arrayOf("p0", "p1"))
        api.remoteEntry("r1", showId, performanceId = "p1")
        syncer.sync()
        assertEquals(listOf("p0", "p1"), db.performances().ofWork(showId).map { it.id }.sorted())
        assertEquals("Le Quartz", db.venues().get("v1")!!.name)
        assertEquals("p1", db.entries().get("r1")!!.performanceId)
        // Removed on the server: it goes here too, and the entry loses it.
        api.works[showId] = api.works.getValue(showId).let { w ->
            w.copy(performances = w.performances.filter { it.id == "p0" })
        }
        api.remoteEntry("r1", showId)
        syncer.sync()
        assertNull(db.performances().get("p1"))
        assertNull(db.entries().get("r1")!!.performanceId)
        assertEquals("p0", db.performances().get("p0")!!.id)
    }

    @Test
    fun aPerformanceStillToSendSurvivesThePull() = runTest {
        api.addVenue("v1")
        api.addShow(showId, venueId = "v1", performanceIds = arrayOf("p0"))
        api.remoteEntry("r1", showId)
        syncer.sync()
        db.performances().upsertAll(
            listOf(PerformanceEntity("mine", showId, "v1", syncState = "pending"))
        )
        db.performances().deleteSyncedExcept(showId, emptyList())
        assertNull(db.performances().get("p0"))
        assertEquals("pending", db.performances().get("mine")!!.syncState)
    }

    /** Issue #139: a viewing added offline is sent, then leaves Room; a deletion follows it. */
    @Test
    fun pushesViewingsThenForgetsThem() = runTest {
        db.works().upsert(api.addWork(workId, type = "film", title = "Alien").toEntity())
        repo.addViewing(workId, StreamingPlatform.MUBI)
        val id = db.viewings().withState("pending").single().id
        syncer.sync()
        assertEquals("mubi", api.viewings.getValue(id).platform)
        assertNull(db.viewings().get(id))
        repo.deleteViewing(id, workId)
        assertEquals("deleting", db.viewings().get(id)!!.syncState)
        syncer.sync()
        assertTrue(api.viewings.isEmpty())
        assertNull(db.viewings().get(id))
    }

    /** Issue #139: one deleted before it was sent never reaches the server. */
    @Test
    fun aViewingDeletedBeforeTheSyncIsNeverSent() = runTest {
        repo.addViewing(workId, StreamingPlatform.NETFLIX)
        val id = db.viewings().withState("pending").single().id
        repo.deleteViewing(id, workId)
        syncer.sync()
        assertTrue(api.calls.none { it.startsWith("putViewing") || it.startsWith("deleteViewing") })
    }

    /** Issue #139: refused for good (a book), it is dropped rather than sent again and again. */
    @Test
    fun aRefusedViewingIsDropped() = runTest {
        localWork()
        repo.addViewing(workId, StreamingPlatform.NETFLIX)
        syncer.sync()
        assertTrue(api.viewings.isEmpty())
        assertTrue(db.viewings().withState("pending").isEmpty())
    }
}
