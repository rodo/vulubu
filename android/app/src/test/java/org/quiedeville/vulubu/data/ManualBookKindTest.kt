package org.quiedeville.vulubu.data

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.quiedeville.vulubu.core.model.BookKind
import org.quiedeville.vulubu.core.model.WorkDetails
import org.quiedeville.vulubu.core.model.WorkType
import org.quiedeville.vulubu.data.repo.CatalogRepository
import org.quiedeville.vulubu.data.repo.ManualWork

/** Issue #24: a book typed by hand carries its form; the details read it back. */
class ManualBookKindTest {
    @Test
    fun theFormIsSentAndReadBack() {
        val details = CatalogRepository.manualDetails(
            ManualWork(WorkType.BOOK, "Mon carnet", bookKind = BookKind.DIARY_LETTERS)
        )
        assertEquals(JsonPrimitive("diary_letters"), details["kind"])
        val book = WorkDetails.parse(WorkType.BOOK, details) as WorkDetails.Book
        assertEquals(BookKind.DIARY_LETTERS, BookKind.fromApiValue(book.kind))
    }

    @Test
    fun noFormIsNotSent() {
        assertNull(CatalogRepository.manualDetails(ManualWork(WorkType.BOOK, "Mon carnet"))["kind"])
    }
}
