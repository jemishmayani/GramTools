package com.insula.gramtools.core.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkTrackerTest {
    @Test
    fun countsMoveForwardAndStopAtTheTotal() = runTest {
        val t = WorkTracker()
        t.run("Adding photos", total = 3) {
            assertEquals(Work("Adding photos", 0, 3), t.current.value)
            step()
            step()
            step()
            step() // one too many
            assertEquals(3, t.current.value?.done)
            progress(1, 3) // never backwards
            assertEquals(3, t.current.value?.done)
            assertEquals(1f, t.current.value?.fraction)
        }
        assertNull(t.current.value)
    }

    @Test
    fun unknownAmountKeepsTheLabelOnly() = runTest {
        val t = WorkTracker()
        t.run("Reading the song") {
            step()
            val w = t.current.value!!
            assertEquals(false, w.known)
            assertEquals(0f, w.fraction)
            assertEquals("Reading the song", w.text)
        }
    }

    @Test
    fun textNamesTheOneBeingWorkedOn() {
        assertEquals("Adding photos · 1 of 8", Work("Adding photos", 0, 8).text)
        assertEquals("Adding photos · 8 of 8", Work("Adding photos", 8, 8).text)
    }

    @Test
    fun aFailedJobStillEnds() = runTest {
        val t = WorkTracker()
        assertFailsWith<IllegalStateException> { t.run<Unit>("Joining") { error("boom") } }
        assertNull(t.current.value)
    }

    @Test
    fun theNewestRunningJobShowsAndTheOlderComesBack() = runTest {
        val t = WorkTracker()
        val release = CompletableDeferred<Unit>()
        val first = async { t.run("First") { release.await() } }
        testScheduler.runCurrent()
        assertEquals("First", t.current.value?.label)
        t.run("Second", total = 2) {
            assertEquals("Second", t.current.value?.label)
            relabel("Second, nearly")
            assertEquals("Second, nearly", t.current.value?.label)
        }
        assertEquals("First", t.current.value?.label)
        release.complete(Unit)
        first.await()
        assertNull(t.current.value)
    }

    @Test
    fun aNewTotalIsAllowed() = runTest {
        val t = WorkTracker()
        t.run("Fonts") {
            progress(2, 5)
            val w = t.current.value!!
            assertTrue(w.known)
            assertEquals(0.4f, w.fraction)
        }
    }
}
