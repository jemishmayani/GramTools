package com.insula.gramtools.core.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CrashNotesTest {
    @Test
    fun aNoteIsReadOnceThenGone() {
        val dir = kotlin.io.path.createTempDirectory("crash").toFile()
        val notes = CrashNotes(dir)
        assertNull(notes.take(), "nothing before a crash")
        notes.record("1.0 on Android 16 (Test phone)", "main", IllegalStateException("boom"))
        val text = notes.take()
        assertTrue(text != null && "IllegalStateException: boom" in text && text.startsWith("GramTools 1.0"), "$text")
        assertNull(notes.take(), "shown once")
        dir.deleteRecursively()
    }

    @Test
    fun aHugeTraceIsCut() {
        val deep = RuntimeException("x".repeat(50_000))
        assertEquals(16_000, CrashNotes.format("1.0", "main", deep).length)
    }
}
