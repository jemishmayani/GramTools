package com.insula.gramtools.core.storage

import java.io.File

data class MetricSummary(val metric: String, val samples: Int, val median: Double, val max: Double)

/**
 * Keeps recent performance measurements on the device so the Phase 0 targets can be
 * checked without a computer. Blocking: call off the main thread.
 */
class PerfLog(root: File) {
    private val file = File(root, "perf.log")
    private val framesFlag = File(root, "perf.frames")

    /** Cold start is measured once per process. */
    @Volatile var coldStartRecorded = false

    val isFrameMonitoringEnabled: Boolean get() = framesFlag.exists()

    fun setFrameMonitoring(enabled: Boolean) {
        if (enabled) framesFlag.writeText("1") else framesFlag.delete()
    }

    @Synchronized
    fun record(metric: String, value: Double) {
        require(metric.none { it == ',' || it == '\n' }) { "Invalid metric name" }
        val lines = (readLines() + "$metric,$value").takeLast(MAX_LINES)
        AtomicFiles.write(file, lines.joinToString("\n"))
    }

    /** Median and max of the last [window] samples of each metric. */
    @Synchronized
    fun summary(window: Int = 10): List<MetricSummary> =
        readLines()
            .mapNotNull { line -> line.split(',').takeIf { it.size == 2 }?.let { it[0] to it[1].toDoubleOrNull() } }
            .filter { it.second != null }
            .groupBy({ it.first }, { it.second!! })
            .map { (metric, values) ->
                val recent = values.takeLast(window)
                MetricSummary(metric, recent.size, median(recent), recent.max())
            }

    @Synchronized
    fun clear() {
        file.delete()
    }

    private fun readLines(): List<String> =
        if (file.isFile) file.readLines().filter { it.isNotBlank() } else emptyList()

    companion object {
        const val COLD_START_MS = "cold_start_ms"
        const val OPEN_PROJECT_MS = "open_project_ms"
        const val SLOW_FRAME_PCT = "slow_frame_pct"
        private const val MAX_LINES = 300

        fun median(values: List<Double>): Double {
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
        }
    }
}
