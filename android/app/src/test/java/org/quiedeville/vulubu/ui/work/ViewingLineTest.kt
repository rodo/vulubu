package org.quiedeville.vulubu.ui.work

import org.junit.Assert.assertEquals
import org.junit.Test
import org.quiedeville.vulubu.core.api.AuthorDto
import org.quiedeville.vulubu.core.api.ViewingDto
import org.quiedeville.vulubu.core.model.StreamingPlatform
import org.quiedeville.vulubu.data.local.ViewingEntity

/** Issue #139: the server's latest viewings merged with mine waiting on the phone. */
class ViewingLineTest {
    private val mine =
        ViewingDto("m", AuthorDto("me"), "netflix", "2026-11-01T10:00:00Z", isMine = true)
    private val ana =
        ViewingDto("a", AuthorDto("Ana"), "max", "2026-11-05T10:00:00Z", isFriend = true)

    @Test
    fun theServersListAsItIs() {
        val lines = ViewingLine.merge(listOf(mine, ana), emptyList())
        assertEquals(listOf("m" to null, "a" to "Ana"), lines.map { it.id to it.pseudo })
        assertEquals(StreamingPlatform.MAX, lines[1].platform)
    }

    @Test
    fun myPendingViewingTakesMyPlace() {
        val pending = listOf(
            ViewingEntity("p1", "w", "arte", "2026-12-01T10:00:00Z"),
            ViewingEntity("p2", "w", "mubi", "2026-12-02T10:00:00Z")
        )
        val lines = ViewingLine.merge(listOf(mine, ana), pending)
        assertEquals(listOf("p2", "a"), lines.map { it.id })
        assertEquals(true, lines[0].pending)
        assertEquals(StreamingPlatform.MUBI, lines[0].platform)
    }

    @Test
    fun aViewingWaitingForDeletionIsHidden() {
        val deleting =
            listOf(ViewingEntity("m", "w", "netflix", "2026-11-01T10:00:00Z", "deleting"))
        assertEquals(listOf("a"), ViewingLine.merge(listOf(mine, ana), deleting).map { it.id })
    }
}
