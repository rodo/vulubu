package org.quiedeville.vulubu.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncStateTest {
    @Test
    fun localChangesNotPushedWinOverPulledRows() {
        assertTrue(SyncState.remoteWins(null))
        assertTrue(SyncState.remoteWins(SyncState.SYNCED))
        assertFalse(SyncState.remoteWins(SyncState.PENDING))
        assertFalse(SyncState.remoteWins(SyncState.DELETING))
    }

    @Test
    fun parsesStoredValues() {
        assertEquals(SyncState.DELETING, SyncState.from("deleting"))
        assertEquals(SyncState.SYNCED, SyncState.from("garbage"))
    }
}
