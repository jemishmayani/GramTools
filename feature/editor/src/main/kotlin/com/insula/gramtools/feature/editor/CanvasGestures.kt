package com.insula.gramtools.feature.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.dp

/** One continuous one-finger drag (move, resize, rotate, marquee or pan). */
interface DragSession {
    fun onDrag(position: Offset)
    fun onEnd()
    fun onCancel()
}

/** What the canvas does with each gesture. Positions are in screen pixels within the canvas. */
interface CanvasGestureHandler {
    fun onTap(position: Offset)
    fun onDoubleTap(position: Offset)
    fun onLongPress(position: Offset)
    fun onDragStart(position: Offset): DragSession?
    /** Two or more fingers: [pan] in pixels and [zoom] factor since the last event, around [centroid]. */
    fun onTransform(centroid: Offset, pan: Offset, zoom: Float)
    /** All fingers lifted. */
    fun onGestureEnd() {}

    /** A long press that then moves (e.g. carrying a collage photo to another cell); null ignores the move. */
    fun onLongPressDrag(start: Offset): DragSession? = null

    /** A long press lifted without moving. */
    fun onLongPressUp(position: Offset) {}

    /** A quick tap with [fingers] (2 or 3) fingers together, none of them moving. */
    fun onFingersTap(fingers: Int) {}
}

/** The longest a two- or three-finger tap may last, first touch to last lift. */
internal const val FINGERS_TAP_MS = 300L

/**
 * Turns raw touches into taps, double-taps, long-presses, one-finger drags and two-finger
 * pinch/pan. A second finger cancels any one-finger drag in progress, so an accidental
 * drag never becomes an edit while zooming.
 */
fun Modifier.canvasGestures(handler: CanvasGestureHandler): Modifier = pointerInput(handler) {
    var lastTapTime = 0L
    var lastTapPosition = Offset.Zero
    val doubleTapDistance = 48.dp.toPx()

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val start = down.position
        val slop = viewConfiguration.touchSlop
        val longPressAt = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
        var drag: DragSession? = null
        var transforming = false
        var moved = false
        var longPressed = false
        // For two- and three-finger taps: where each finger came down, and whether any wandered.
        val fingerStarts = HashMap<androidx.compose.ui.input.pointer.PointerId, Offset>()
        fingerStarts[down.id] = start
        var mostFingers = 1
        var wandered = false

        while (true) {
            val waitingForLongPress = !moved && !transforming && !longPressed
            val event = if (waitingForLongPress) {
                val remaining = longPressAt - currentEvent.changes.first().uptimeMillis
                withTimeoutOrNull(remaining.coerceAtLeast(1)) { awaitPointerEvent() }
            } else {
                awaitPointerEvent()
            }
            if (event == null) {
                longPressed = true
                handler.onLongPress(start)
                continue
            }

            val pressed = event.changes.filter { it.pressed }
            for (c in pressed) {
                val from = fingerStarts.getOrPut(c.id) { c.position }
                if ((c.position - from).getDistance() > slop) wandered = true
            }
            mostFingers = maxOf(mostFingers, pressed.size)
            if (pressed.isEmpty()) {
                val up = event.changes.first()
                when {
                    mostFingers in 2..3 && !wandered && !longPressed && drag == null &&
                        up.uptimeMillis - down.uptimeMillis <= FINGERS_TAP_MS -> handler.onFingersTap(mostFingers)
                    drag != null -> drag.onEnd()
                    longPressed && !moved && !transforming -> handler.onLongPressUp(start)
                    transforming || moved || longPressed -> Unit
                    up.uptimeMillis - lastTapTime < viewConfiguration.doubleTapTimeoutMillis &&
                        (up.position - lastTapPosition).getDistance() < doubleTapDistance -> {
                        lastTapTime = 0L
                        handler.onDoubleTap(up.position)
                    }
                    else -> {
                        lastTapTime = up.uptimeMillis
                        lastTapPosition = up.position
                        handler.onTap(up.position)
                    }
                }
                handler.onGestureEnd()
                break
            }

            if (pressed.size >= 2) {
                if (!transforming) {
                    drag?.onCancel()
                    drag = null
                    transforming = true
                }
                PerfProbe.time("Touch") {
                    handler.onTransform(event.calculateCentroid(useCurrent = true), event.calculatePan(), event.calculateZoom())
                }
                event.changes.forEach { if (it.positionChanged()) it.consume() }
                continue
            }

            // One finger. After a pinch, wait for all fingers to lift.
            if (transforming) continue
            val change = pressed.first()
            if (longPressed) {
                // Held, then moved: a long-press drag (or nothing, if the handler doesn't want one).
                if (!moved && (change.position - start).getDistance() > slop) {
                    moved = true
                    drag = handler.onLongPressDrag(start)
                }
                drag?.let {
                    it.onDrag(change.position)
                    change.consume()
                }
                continue
            }
            if (!moved && (change.position - start).getDistance() > slop) {
                moved = true
                drag = handler.onDragStart(start)
            }
            drag?.let {
                PerfProbe.time("Touch") { it.onDrag(change.position) }
                change.consume()
            }
        }
    }
}
