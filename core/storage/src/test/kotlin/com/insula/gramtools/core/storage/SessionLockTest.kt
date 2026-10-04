package com.insula.gramtools.core.storage

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SessionLockTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun detectsAbnormalEnd() {
        assertNull(SessionLock(tmp.root).previousSessionProjectId())

        SessionLock(tmp.root).markOpen("p1")
        // App killed here; next launch:
        assertEquals("p1", SessionLock(tmp.root).previousSessionProjectId())

        SessionLock(tmp.root).markClosed()
        assertNull(SessionLock(tmp.root).previousSessionProjectId())
    }
}
