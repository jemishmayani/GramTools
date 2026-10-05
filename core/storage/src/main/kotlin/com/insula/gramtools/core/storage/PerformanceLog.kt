package com.insula.gramtools.core.storage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * On-device performance measurements for the Phase 0 acceptance check.
 * Keeps the last [KEEP] samples of each timing in a small private file.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PerformanceLog(private val file: File, private val scope: CoroutineScope) {

    @Serializable
    data class Data(
        val coldStartsMs: List<Long> = emptyList(),
        val projectOpensMs: List<Long> = emptyList(),
        val editorFrames: Long = 0,
        val editorSlowFrames: Long = 0,
        /** For slow frames: which stage took longest, counted per stage. */
        val slowCauses: Map<String, Long> = emptyMap(),
        /** Frames while a finger is dragging, zooming or panning the canvas: the spec's target. */
        val gestureFrames: Long = 0,
        val gestureSlowFrames: Long = 0,
        val gestureSlowCauses: Map<String, Long> = emptyMap(),
        /** Editor work counted (and timed, in ns) during gestures, by name. */
        val probeCounts: Map<String, Long> = emptyMap(),
        val probeNanos: Map<String, Long> = emptyMap(),
    ) {
        val slowFramePercent: Double
            get() = if (editorFrames == 0L) 0.0 else editorSlowFrames * 100.0 / editorFrames

        val gestureSlowPercent: Double
            get() = if (gestureFrames == 0L) 0.0 else gestureSlowFrames * 100.0 / gestureFrames
    }

    /** Frame counts from one editor session. */
    data class FrameCounts(
        val total: Long = 0,
        val slow: Long = 0,
        val causes: Map<String, Long> = emptyMap(),
        val gestureTotal: Long = 0,
        val gestureSlow: Long = 0,
        val gestureCauses: Map<String, Long> = emptyMap(),
        val probeCounts: Map<String, Long> = emptyMap(),
        val probeNanos: Map<String, Long> = emptyMap(),
    )

    private val io = Dispatchers.IO.limitedParallelism(1)
    private val json = Json { ignoreUnknownKeys = true }
    private val _data = MutableStateFlow(Data())
    val data: StateFlow<Data> = _data.asStateFlow()

    init {
        scope.launch(io) {
            val saved = runCatching { json.decodeFromString(Data.serializer(), file.readText()) }.getOrNull()
            if (saved != null) _data.update { current -> merge(saved, current) }
        }
    }

    fun recordColdStart(ms: Long) = change { it.copy(coldStartsMs = (it.coldStartsMs + ms).takeLast(KEEP)) }

    fun recordProjectOpen(ms: Long) = change { it.copy(projectOpensMs = (it.projectOpensMs + ms).takeLast(KEEP)) }

    fun recordFrames(c: FrameCounts) = change {
        it.copy(
            editorFrames = it.editorFrames + c.total,
            editorSlowFrames = it.editorSlowFrames + c.slow,
            slowCauses = addCounts(it.slowCauses, c.causes),
            gestureFrames = it.gestureFrames + c.gestureTotal,
            gestureSlowFrames = it.gestureSlowFrames + c.gestureSlow,
            gestureSlowCauses = addCounts(it.gestureSlowCauses, c.gestureCauses),
            probeCounts = addCounts(it.probeCounts, c.probeCounts),
            probeNanos = addCounts(it.probeNanos, c.probeNanos),
        )
    }

    fun reset() = change { Data() }

    private fun change(transform: (Data) -> Data) {
        _data.update(transform)
        scope.launch(io) {
            runCatching { file.writeText(json.encodeToString(Data.serializer(), _data.value)) }
        }
    }

    /** Samples recorded before the file finished loading are appended to the saved ones. */
    private fun merge(saved: Data, fresh: Data) = Data(
        coldStartsMs = (saved.coldStartsMs + fresh.coldStartsMs).takeLast(KEEP),
        projectOpensMs = (saved.projectOpensMs + fresh.projectOpensMs).takeLast(KEEP),
        editorFrames = saved.editorFrames + fresh.editorFrames,
        editorSlowFrames = saved.editorSlowFrames + fresh.editorSlowFrames,
        slowCauses = addCounts(saved.slowCauses, fresh.slowCauses),
        gestureFrames = saved.gestureFrames + fresh.gestureFrames,
        gestureSlowFrames = saved.gestureSlowFrames + fresh.gestureSlowFrames,
        gestureSlowCauses = addCounts(saved.gestureSlowCauses, fresh.gestureSlowCauses),
        probeCounts = addCounts(saved.probeCounts, fresh.probeCounts),
        probeNanos = addCounts(saved.probeNanos, fresh.probeNanos),
    )

    private fun addCounts(a: Map<String, Long>, b: Map<String, Long>): Map<String, Long> =
        (a.keys + b.keys).associateWith { (a[it] ?: 0L) + (b[it] ?: 0L) }

    companion object {
        const val KEEP = 10
        /** One frame at 60 Hz. */
        const val SLOW_FRAME_NS = 16_666_667L

        fun median(values: List<Long>): Long? {
            if (values.isEmpty()) return null
            val s = values.sorted()
            return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
        }
    }
}
