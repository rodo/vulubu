package org.quiedeville.vulubu.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.api.AuthorDto
import org.quiedeville.vulubu.core.api.LoanDto
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.data.repo.toEntity
import org.quiedeville.vulubu.sync.Syncer
import org.quiedeville.vulubu.testing.TestEnv
import org.robolectric.annotation.Config

/** FIC-8 (issue #160): a book lent to a friend travels with its entry, offline first. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LoanTest {
    private val env = TestEnv()
    private val api = env.api
    private val db = env.db
    private val syncer = Syncer(api, db)
    private val repo = env.container.entries

    private val workId = "01940000-0000-7000-8000-000000000001"
    private val day = LocalDate.of(2027, 1, 1)

    @After
    fun tearDown() = env.close()

    private suspend fun syncedBook(id: String = "e1") {
        db.works().upsert(api.addWork(workId).toEntity())
        repo.save(EntryEntity(id = id, workId = workId, workType = "book"), emptyList())
        syncer.sync()
    }

    @Test
    fun lendingMakesTheEntryPendingAndTheSyncSendsTheLoan() = runTest {
        syncedBook()
        repo.lend("e1", "ana", null, day)
        assertEquals("pending", db.entries().get("e1")!!.syncState)
        syncer.sync()
        val sent = api.putBodies.getValue("e1").loans!!.single()
        assertEquals("ana" to "2027-01-01", sent.borrower to sent.lentOn)
        assertNull(sent.returnedOn)
        assertEquals("synced", db.entries().get("e1")!!.syncState)
        assertEquals("ana", repo.observeLoans("e1").first().single().borrowerPseudo)
    }

    @Test
    fun aBookIsLentOnceAtATimeThenComesBackNeverBeforeItsLoan() = runTest {
        syncedBook()
        repo.lend("e1", "ana", null, day)
        repo.lend("e1", "max", null, day)
        assertEquals(listOf("ana"), repo.observeLoans("e1").first().map { it.borrowerPseudo })
        // The phone's date went back meanwhile.
        repo.getBack("e1", day.minusDays(2))
        assertEquals("2027-01-01", repo.observeLoans("e1").first().single().returnedOn)
        repo.lend("e1", "max", null, day.plusDays(1))
        syncer.sync()
        val sent = api.putBodies.getValue("e1").loans!!
        assertEquals(listOf("max", "ana"), sent.map { it.borrower })
    }

    @Test
    fun theLentBooksListShowsCurrentLoansFirst() = runTest {
        syncedBook("e1")
        repo.save(EntryEntity(id = "e2", workId = workId, workType = "book"), emptyList())
        repo.lend("e1", "ana", null, day.minusDays(10))
        repo.getBack("e1", day.minusDays(5))
        repo.lend("e2", "max", null, day.minusDays(1))
        val list = repo.observeLentBooks().first()
        assertEquals(listOf("max", "ana"), list.map { it.loan.borrowerPseudo })
        assertEquals("Dune", list.first().title)
    }

    @Test
    fun thePullBringsTheLoansOfMyOtherDevices() = runTest {
        api.addWork(workId)
        val remote = api.remoteEntry("r1", workId)
        api.entries["r1"] = remote.copy(
            loans = listOf(
                LoanDto("l1", null, "2026-12-20"),
                LoanDto("l0", AuthorDto("ana"), "2026-11-01", "2026-11-20")
            )
        )
        syncer.sync()
        val loans = repo.observeLoans("r1").first()
        assertEquals(listOf("l1", "l0"), loans.map { it.id })
        assertNull(loans.first().borrowerPseudo) // a deleted account
    }

    @Test
    fun anotherTypeSendsNoLoansSoTheServerKeepsThem() = runTest {
        val film = "01940000-0000-7000-8000-000000000002"
        db.works().upsert(api.addWork(film, type = "film", title = "Alien").toEntity())
        repo.save(EntryEntity(id = "f1", workId = film, workType = "film"), emptyList())
        syncer.sync()
        assertNull(api.putBodies.getValue("f1").loans)
    }
}
