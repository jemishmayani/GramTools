package com.insula.gramtools.core.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed

/**
 * A slide to the side that stays with the finger until it lifts, however slanted it gets, or a tap
 * (when there's an [onTap]). A touch that lands where [takes] says no is left to whatever is around.
 *
 * Compose's own horizontal drag lets go of the moves that go straight up or down, and whatever is
 * around it (a scrolling column, a sheet that can be swiped away) then takes the drag over halfway
 * through. Here every move is kept once the slide has begun.
 */
suspend fun PointerInputScope.detectSideDrag(
    onStart: (Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit,
    onTap: ((Offset) -> Unit)? = null,
    takes: (Offset) -> Boolean = { true },
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    if (!takes(down.position)) return@awaitEachGesture
    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
    if (first == null) {
        if (onTap == null) return@awaitEachGesture
        val up = currentEvent.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
        val still = (up.position - down.position).getDistance() < viewConfiguration.touchSlop
        if (up.changedToUpIgnoreConsumed() && !up.isConsumed && still) {
            up.consume()
            onTap(up.position)
        }
        return@awaitEachGesture
    }
    onStart(first.position)
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == first.id } ?: break
        val up = change.changedToUpIgnoreConsumed()
        change.consume()
        if (up) break
        onMove(change.position)
    }
    onEnd()
}
