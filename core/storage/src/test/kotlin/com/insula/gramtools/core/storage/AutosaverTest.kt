package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Project
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AutosaverTest {
    private val saved = mutableListOf<Project>()
    private val errors = mutableListOf<Throwable>()
    private var failNext = false

    private fun TestScope.saver() = Autosaver(
        scope = backgroundScope,
        ioDispatcher = StandardTestDispatcher(testScheduler),
        onError = { errors += it },
    ) { project ->
        if (failNext) { failNext = false; throw IOException("disk full") }
        saved += project
    }

    @Test
    fun savesOnceAfterChangesStop() = runTest {
        val a = saver()
        val p1 = testProject(color = 1); val p2 = testProject(color = 2); val p3 = testProject(color = 3)
        a.onChanged(p1); advanceTimeBy(1_000)
        a.onChanged(p2); advanceTimeBy(1_000)
        a.onChanged(p3)
        advanceTimeBy(1_499); runCurrent()
        assertTrue(saved.isEmpty())
        advanceTimeBy(2); runCurrent()
        assertEquals(1, saved.size)
        assertSame(p3, saved.single())
        assertFalse(a.isDirty)
    }

    @Test
    fun flushSavesImmediatelyAndOnlyWhenDirty() = runTest {
        val a = saver()
        a.flush()
        assertTrue(saved.isEmpty())

        val p = testProject()
        a.onChanged(p)
        a.flush()
        assertEquals(listOf(p), saved)

        advanceTimeBy(5_000); runCurrent()
        assertEquals(1, saved.size) // timer was cancelled by flush
    }

    @Test
    fun unchangedDocumentIsNotSavedAgain() = runTest {
        val a = saver()
        val p = testProject()
        a.onChanged(p); a.flush()
        a.onChanged(p); a.flush()
        assertEquals(1, saved.size)
    }

    @Test
    fun failedSaveIsRetried() = runTest {
        val a = saver()
        val p = testProject()
        failNext = true
        a.onChanged(p); a.flush()
        assertTrue(saved.isEmpty())
        assertEquals(1, errors.size)
        assertTrue(a.isDirty)

        a.flush()
        assertEquals(listOf(p), saved)
        assertFalse(a.isDirty)
    }

    @Test
    fun editDuringSaveIsNotReportedAsAFailure() = runTest {
        val p1 = testProject(color = 1)
        val p2 = testProject(color = 2)
        lateinit var a: Autosaver
        // While p1 is being written, the user edits again: that cancels the timer mid-save.
        a = Autosaver(scope = backgroundScope, ioDispatcher = StandardTestDispatcher(testScheduler), onError = { errors += it }) { project ->
            saved += project
            if (project === p1) a.onChanged(p2)
        }
        a.onChanged(p1)
        advanceTimeBy(1_501) // p1's timer fires and saves; the edit inside restarts the timer for p2
        runCurrent()
        advanceTimeBy(1_501) // p2's timer fires
        runCurrent()
        assertTrue(errors.isEmpty(), "no false 'couldn't save': $errors")
        assertEquals(listOf(p1, p2), saved) // both versions written, newest last
    }

    @Test
    fun aFailedSaveIsTriedAgainByItselfAndReportedOnce() = runTest {
        var failures = 2
        val a = Autosaver(scope = backgroundScope, ioDispatcher = StandardTestDispatcher(testScheduler), onError = { errors += it }) { project ->
            if (failures > 0) { failures--; throw IOException("disk full") }
            saved += project
        }
        val p = testProject()
        a.onChanged(p); a.flush()
        assertEquals(1, errors.size)
        advanceTimeBy(Autosaver.RETRY_MS + 1); runCurrent()
        // Failed again: still one message, and still waiting to be saved.
        assertEquals(1, errors.size)
        assertTrue(saved.isEmpty())
        advanceTimeBy(Autosaver.RETRY_MS + 1); runCurrent()
        assertEquals(listOf(p), saved)
        assertFalse(a.isDirty)
    }
}
