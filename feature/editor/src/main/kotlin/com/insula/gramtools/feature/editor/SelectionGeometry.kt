package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.editing.geometry.Handle
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.localToArtboard
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Vec2
import kotlin.math.sqrt

/** On-screen handle positions for a single selected node. */
data class HandleLayout(
    val id: String,
    /** Box corners on screen, clockwise from the node's local top-left. */
    val corners: List<Vec2>,
    val handles: Map<Handle, Vec2>,
    val rotation: Vec2,
    val topMid: Vec2,
)

/** Selected ids that still exist (deleted nodes can linger in a restored selection). */
fun Project.liveSelection(selection: Set<String>): Set<String> = selection.filterTo(LinkedHashSet()) { findNode(it) != null }

fun handleLayout(project: Project, id: String, viewport: Viewport, rotationOffsetPx: Float): HandleLayout? {
    val node = project.findNode(id) ?: return null
    val m = project.localToArtboard(id) ?: return null
    val w = node.size.width
    val h = node.size.height
    fun s(x: Float, y: Float) = viewport.toScreen(m.map(Vec2(x, y)))
    val corners = listOf(s(0f, 0f), s(w, 0f), s(w, h), s(0f, h))
    val handles = mapOf(
        Handle.TOP_LEFT to corners[0], Handle.TOP_RIGHT to corners[1],
        Handle.BOTTOM_RIGHT to corners[2], Handle.BOTTOM_LEFT to corners[3],
        Handle.TOP to s(w / 2f, 0f), Handle.RIGHT to s(w, h / 2f),
        Handle.BOTTOM to s(w / 2f, h), Handle.LEFT to s(0f, h / 2f),
    )
    val center = s(w / 2f, h / 2f)
    val topMid = handles.getValue(Handle.TOP)
    var dx = topMid.x - center.x
    var dy = topMid.y - center.y
    val len = sqrt(dx * dx + dy * dy)
    if (len < 1e-3f) { dx = 0f; dy = -1f } else { dx /= len; dy /= len }
    return HandleLayout(id, corners, handles, Vec2(topMid.x + dx * rotationOffsetPx, topMid.y + dy * rotationOffsetPx), topMid)
}

fun distance(a: Vec2, b: Vec2): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    return sqrt(dx * dx + dy * dy)
}
