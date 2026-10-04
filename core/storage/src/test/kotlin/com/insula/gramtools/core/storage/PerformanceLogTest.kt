package com.insula.gramtools.core.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PerformanceLogTest {
    @Test
    fun medianOfOddEvenAndEmpty() {
        assertNull(PerformanceLog.median(emptyList()))
        assertEquals(300, PerformanceLog.median(listOf(900, 100, 300)))
        assertEquals(250, PerformanceLog.median(listOf(100, 200, 300, 400)))
    }

    @Test
    fun slowFramePercent() {
        assertEquals(0.0, PerformanceLog.Data().slowFramePercent)
        assertEquals(4.0, PerformanceLog.Data(editorFrames = 200, editorSlowFrames = 8).slowFramePercent)
    }
}
