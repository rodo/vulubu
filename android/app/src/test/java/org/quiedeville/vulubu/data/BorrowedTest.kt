package org.quiedeville.vulubu.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.quiedeville.vulubu.core.api.AuthorDto
import org.quiedeville.vulubu.core.api.BorrowedLoanDto
import org.quiedeville.vulubu.data.local.EntryEntity
import org.quiedeville.vulubu.sync.Syncer
import org.quiedeville.vulubu.testing.TestEnv
import org.robolectric.annotation.Config

/** Issue #170: the books my friends lent me, pulled at each sync and kept for offline. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BorrowedTest {
    private val env = TestEnv()
    private val api = env.api
    private val db = env.db
    private val syncer = Syncer(api, db)
    private val repo = env.container.entries

    private val dune = "01940000-0000-7000-8000-000000000001"
    private val solaris = "01940000-0000-7000-8000-000000000002"

    @After
    fun tearDown() = env.close()

    private fun lent(
        id: String,
        workId: String,
        title: String,
        lender: String?,
        lentOn: String,
        returnedOn: String? = null
    ) = BorrowedLoanDto(
        id = id,
        lender = lender?.let { AuthorDto(it) },
        work = api.addWork(workId, title = title),
        lentOn = lentOn,
        returnedOn = returnedOn
    )

    @Test
    fun theSyncBringsTheBooksLentToMeWithTheirWorks() = runTest {
        api.borrowedLoans += lent("l1", dune, "Dune", "ana", "2026-12-01")
        api.borrowedLoans += lent("l0", solaris, "Solaris", null, "2026-10-01", "2026-10-20")
        syncer.sync()
        val list = repo.observeBorrowedBooks().first()
        assertEquals(listOf("l1", "l0"), list.map { it.loan.id })
        assertEquals("Dune" to "ana", list.first().title to list.first().loan.lenderPseudo)
        assertNull(list.last().loan.lenderPseudo) // a deleted account
        assertEquals("l1", repo.observeBorrowed(dune).first()?.id)
        // Back: no more note on the entry.
        assertNull(repo.observeBorrowed(solaris).first())
    }

    @Test
    fun theNextSyncReplacesTheList() = runTest {
        api.borrowedLoans += lent("l1", dune, "Dune", "ana", "2026-12-01")
        syncer.sync()
        api.borrowedLoans.clear()
        api.borrowedLoans += lent("l1", dune, "Dune", "ana", "2026-12-01", "2026-12-20")
        syncer.sync()
        assertNull(repo.observeBorrowed(dune).first())
        assertEquals(listOf("l1"), db.borrowed().all().map { it.id })
    }

    @Test
    fun aBookWithoutEntryIsAddedToReadThenOpensMyEntry() = runTest {
        api.borrowedLoans += lent("l1", dune, "Dune", "ana", "2026-12-01")
        syncer.sync()
        assertNull(repo.observeBorrowedBooks().first().single().myEntryId)
        val id = repo.addBorrowed(dune, "friends")
        assertNotNull(id)
        val entry = db.entries().get(id!!)!!
        assertEquals(
            Triple("planned", "friends", "pending"),
            Triple(entry.status, entry.visibility, entry.syncState)
        )
        assertEquals(id, repo.observeBorrowedBooks().first().single().myEntryId)
    }

    @Test
    fun myEntryOfTheBookIsFound() = runTest {
        api.borrowedLoans += lent("l1", dune, "Dune", "ana", "2026-12-01")
        syncer.sync()
        repo.save(EntryEntity(id = "e1", workId = dune, workType = "book"), emptyList())
        assertEquals("e1", repo.observeBorrowedBooks().first().single().myEntryId)
        repo.delete("e1")
        assertNull(repo.observeBorrowedBooks().first().single().myEntryId)
    }
}
