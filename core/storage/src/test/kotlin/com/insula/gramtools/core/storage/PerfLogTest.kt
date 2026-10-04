package com.insula.gramtools.core.storage

import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PerfLogTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun summarizesLastTenSamplesPerMetric() {
        val log = PerfLog(tmp.root)
        (1..15).forEach { log.record("a", it.toDouble()) }
        log.record("b", 7.0)

        val byMetric = PerfLog(tmp.root).summary().associateBy { it.metric }
        assertEquals(MetricSummary("a", 10, 10.5, 15.0), byMetric["a"]) // samples 6..15
        assertEquals(MetricSummary("b", 1, 7.0, 7.0), byMetric["b"])
    }

    @Test
    fun medianOfOddAndEvenCounts() {
        assertEquals(2.0, PerfLog.median(listOf(3.0, 1.0, 2.0)))
        assertEquals(2.5, PerfLog.median(listOf(4.0, 1.0, 2.0, 3.0)))
    }

    @Test
    fun clearAndFrameFlag() {
        val log = PerfLog(tmp.root)
        log.record("a", 1.0)
        log.clear()
        assertTrue(log.summary().isEmpty())

        assertFalse(log.isFrameMonitoringEnabled)
        log.setFrameMonitoring(true)
        assertTrue(PerfLog(tmp.root).isFrameMonitoringEnabled)
    }
}
