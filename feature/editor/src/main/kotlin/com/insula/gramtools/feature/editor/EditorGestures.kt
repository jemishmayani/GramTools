package com.insula.gramtools.feature.editor

import androidx.compose.ui.geometry.Offset
import com.insula.gramtools.core.editing.Command
import com.insula.gramtools.core.editing.CropMath
import com.insula.gramtools.core.editing.ArrowEdits
import com.insula.gramtools.core.editing.ImageEdits
import com.insula.gramtools.core.editing.geometry.localToArtboard
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.editing.Edits
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.SnapLine
import com.insula.gramtools.core.editing.Snapping
import com.insula.gramtools.core.editing.TimelineEdits
import com.insula.gramtools.core.editing.geometry.Handle
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.collageOf
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.isCollageCell
import com.insula.gramtools.core.editing.geometry.hitTest
import com.insula.gramtools.core.editing.geometry.parentToArtboard
import com.insula.gramtools.core.editing.geometry.resized
import com.insula.gramtools.core.editing.geometry.rotated
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.stillAt
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Canvas gestures for editing: tap and marquee selection, moving, resizing and rotating with
 * snapping, plus viewport pinch/pan. Every edit runs in an EditorStore transaction, so one
 * gesture is one undo step.
 */
class EditorGestures(
    private val vm: EditorViewModel,
    private val store: EditorStore,
    /** Screen pixels: touch tolerance, handle grab radius, snap distance, rotation handle offset. */
    private val touchTolerancePx: Float,
    private val handleRadiusPx: Float,
    private val snapDistancePx: Float,
    private val rotationOffsetPx: Float,
    /** Extra snap lines from overlays (safe zones, grid), in artboard pixels. */
    private val extraSnapLines: () -> Pair<List<SnapLine>, List<SnapLine>>,
    private val onSnapEngaged: () -> Unit,
    private val onLongPressObject: (Offset) -> Unit,
    /** Whether two- and three-finger taps undo and redo (a setting, off unless chosen). */
    private val fingerTaps: () -> Boolean = { false },
    private val onFingerUndo: () -> Unit = {},
) : CanvasGestureHandler {

    private val project: Project get() = store.project.value
    private val viewport: Viewport? get() = vm.viewport.value
    private fun Offset.toArtboard(v: Viewport) = v.toArtboard(Vec2(x, y))

    /** What's on the canvas to touch: the moment shown, or the design as it's edited ([TimelineEdits.restAt]). */
    private fun seen(): Project =
        if (vm.moment.value) project.stillAt(vm.playhead.value)
        else TimelineEdits.restAt(project, vm.playhead.value, project.liveSelection(store.selection.value))

    private fun hit(position: Offset, on: Project = seen()): List<Node>? {
        val v = viewport ?: return null
        return on.hitTest(position.toArtboard(v), tolerance = touchTolerancePx / v.zoom)
    }

    // --- Taps ---

    private val cropping: String? get() = vm.cropTarget.value

    /** Crop edits run inside crop mode's open transaction; if it has already ended, ignore them. */
    private fun cropUpdate(command: com.insula.gramtools.core.editing.Command) {
        if (store.isInTransaction) store.update(command)
    }

    override fun onTap(position: Offset) {
        vm.finishTextEdit() // any canvas gesture ends a typing session first
        if (cropping != null || vm.drawingArrow.value != null) return
        val path = hit(position)
        // Editing what was touched: it gets its handles.
        if (path != null && vm.moment.value) vm.leaveMoment()
        // Swap mode: the next tap on another photo of the same collage trades their places.
        if (vm.swapFrom.value != null) {
            vm.finishSwap(path?.lastOrNull()?.id)
            return
        }
        val selection = project.liveSelection(store.selection.value)
        if (vm.multiSelect.value) {
            val id = path?.first()?.id ?: return
            store.setSelection(if (id in selection) selection - id else selection + id)
        } else {
            // Keep a child selected if the tap lands on it again; otherwise pick the top-level object.
            val keepChild = path?.firstOrNull { it.id in selection && it != path.first() }
            // A collage photo is picked straight away (drag then moves it in its frame); the gaps
            // between photos pick the whole collage.
            val cellHit = (path?.lastOrNull() as? ImageNode)?.takeIf { path.size > 1 && project.isCollageCell(it.id) }
            store.setSelection(setOfNotNull((keepChild ?: cellHit ?: path?.first())?.id))
            // Tapping an empty photo spot opens the photo picker to fill it.
            val spot = path?.lastOrNull() as? ImageNode
            if (spot != null && spot.placeholder && project.assets[spot.assetId] == null) {
                store.setSelection(setOf(spot.id))
                vm.requestPhotoFill()
            }
        }
    }

    override fun onDoubleTap(position: Offset) {
        if (cropping != null) return
        val path = hit(position)
        val text = path?.lastOrNull() as? com.insula.gramtools.core.model.TextNode
        when {
            text != null -> vm.startTextEdit(text.id) // double-tap text: edit its words
            path == null -> vm.toggleFitAndActualSize(Vec2(position.x, position.y))
            path.size > 1 -> store.setSelection(setOf(path.last().id)) // into the group
            else -> store.setSelection(setOf(path.first().id))
        }
    }

    /** A collage photo held down: dragging carries it to another cell; lifting opens the menu. */
    private var heldCell: String? = null

    override fun onLongPress(position: Offset) {
        vm.finishTextEdit() // any canvas gesture ends a typing session first
        if (cropping != null) return
        val path = hit(position) ?: return
        val cell = (path.lastOrNull() as? ImageNode)?.takeIf { project.isCollageCell(it.id) && it.assetId.isNotEmpty() && project.assets.containsKey(it.assetId) }
        if (cell != null) {
            heldCell = cell.id
            store.setSelection(setOf(cell.id))
            onSnapEngaged() // a tick: the photo is picked up
            return
        }
        val selection = project.liveSelection(store.selection.value)
        if (path.none { it.id in selection }) store.setSelection(setOf(path.first().id))
        onLongPressObject(position)
    }

    override fun onLongPressUp(position: Offset) {
        if (heldCell != null) {
            heldCell = null
            onLongPressObject(position)
        }
    }

    override fun onLongPressDrag(start: Offset): DragSession? {
        val cell = heldCell ?: return null
        heldCell = null
        return CellMoveSession(cell, start)
    }

    /**
     * Carries a collage photo to another cell (of this or another collage): the cell under the finger
     * lights up, and letting go there moves the photo in (or trades places with the photo there).
     */
    private inner class CellMoveSession(private val from: String, start: Offset) : DragSession {
        private var target: String? = null

        init {
            vm.setCellDrag(from, Vec2(start.x, start.y))
        }

        override fun onDrag(position: Offset) {
            vm.setCellDrag(from, Vec2(position.x, position.y))
            val over = (hit(position)?.lastOrNull() as? ImageNode)?.id?.takeIf { it != from && project.isCollageCell(it) }
            if (over != target) {
                target = over
                vm.setCellDropTarget(over)
                if (over != null) onSnapEngaged()
            }
        }

        override fun onEnd() = vm.dropCell(from, target)

        override fun onCancel() = vm.dropCell(from, null)
    }

    override fun onFingersTap(fingers: Int) {
        if (!fingerTaps()) return
        // Undo also cancels an open crop; redo needs something to redo.
        val can = if (fingers == 2) store.canUndo.value || vm.cropTarget.value != null else store.canRedo.value
        if (!can) return
        if (fingers == 2) vm.undo() else vm.redo()
        onFingerUndo()
    }

    override fun onGestureEnd() {
        if (zoomingCell) {
            zoomingCell = false
            if (store.isInTransaction) store.commit()
            vm.setCellAdjust(null)
        }
        vm.setInteracting(false)
    }

    /** True while a pinch is zooming the photo inside a selected collage cell (one undo step). */
    private var zoomingCell = false

    override fun onTransform(centroid: Offset, pan: Offset, zoom: Float) {
        vm.setInteracting(true)
        // A selected collage cell: pinch zooms its photo and two fingers move it (the cell stays put).
        val cell = project.liveSelection(store.selection.value).singleOrNull()?.takeIf { cropping == null && project.isCollageCell(it) }
        if (cell != null) {
            val v = viewport ?: return
            val node = project.findNode(cell) as? ImageNode ?: return
            if (node.assetId.isEmpty()) return
            if (!zoomingCell) {
                zoomingCell = true
                store.beginTransaction("Zoom photo", cell)
                vm.setCellAdjust(cell)
            }
            val local = project.localToArtboard(cell)?.invert() ?: return
            val d = local.mapVector(Vec2(pan.x / v.zoom, pan.y / v.zoom))
            val focus = local.map(Vec2(centroid.x, centroid.y).let { v.toArtboard(it) })
            val fx = (focus.x / node.size.width).coerceIn(0f, 1f).let { if (node.flipX) 1f - it else it }
            val fy = (focus.y / node.size.height).coerceIn(0f, 1f).let { if (node.flipY) 1f - it else it }
            val dx = if (node.flipX) -d.x else d.x
            val dy = if (node.flipY) -d.y else d.y
            val crop = CropMath.zoom(CropMath.pan(node.crop, node.size.width, node.size.height, dx, dy), zoom, fx, fy)
            store.update(ImageEdits.update(listOf(cell)) { it.copy(crop = crop) })
            return
        }
        val id = cropping
        if (id == null) {
            vm.beginViewGesture()
            vm.transformViewport(Vec2(centroid.x, centroid.y), pan.x, pan.y, zoom)
            return
        }
        // Crop mode: pinch scales the photo inside its frame, two-finger drag moves it.
        val v = viewport ?: return
        val node = project.findNode(id) as? ImageNode ?: return
        val local = project.localToArtboard(id)?.invert()?.mapVector(Vec2(pan.x / v.zoom, pan.y / v.zoom)) ?: return
        val dx = if (node.flipX) -local.x else local.x
        val dy = if (node.flipY) -local.y else local.y
        val crop = CropMath.zoom(CropMath.pan(node.crop, node.size.width, node.size.height, dx, dy), zoom)
        cropUpdate(ImageEdits.update(listOf(id)) { it.copy(crop = crop) })
    }

    // --- Drags ---

    override fun onDragStart(position: Offset): DragSession? {
        vm.finishTextEdit() // any canvas gesture ends a typing session first
        val seen = seen()
        // A photo of another moment that's still picked isn't the one under the finger.
        if (vm.moment.value && !vm.multiSelect.value) {
            val gone = project.layers.mapTo(HashSet()) { it.id } - seen.layers.mapTo(HashSet()) { it.id }
            if (gone.isNotEmpty()) store.selection.value.let { s -> if (s.any { it in gone }) store.setSelection(s - gone) }
        }
        vm.setInteracting(true)
        val v = viewport ?: return null
        // Drawing an arrow's path: one finger draws it.
        vm.drawingArrow.value?.let { id ->
            if (project.findNode(id) is com.insula.gramtools.core.model.ShapeNode) return DrawArrowSession(id, position)
        }
        // The points of an arrow's drawn path (shown while the Arrow panel is open) can be dragged.
        vm.arrowTarget.value?.let { id ->
            val node = project.findNode(id) as? com.insula.gramtools.core.model.ShapeNode
            val a = node?.arrow
            val m = project.localToArtboard(id)
            if (node != null && a != null && a.usesPath && m != null) {
                val touch = Vec2(position.x, position.y)
                fun screen(i: Int) = v.toScreen(m.map(Vec2(a.points[i].x * node.size.width, a.points[i].y * node.size.height)))
                a.points.indices.minByOrNull { distance(touch, screen(it)) }
                    ?.takeIf { distance(touch, screen(it)) <= handleRadiusPx }
                    ?.let { return ArrowPointSession(id, it) }
            }
        }
        // Blur markers (shown while the Blur panel is open) take priority over moving the photo.
        vm.blurTarget.value?.let { id ->
            val node = project.findNode(id) as? ImageNode
            val e = node?.blur
            val m = project.localToArtboard(id)
            if (node != null && e != null && m != null) {
                val touch = Vec2(position.x, position.y)
                BlurHandles.handles(e, node.size.width, node.size.height)
                    .minByOrNull { distance(touch, v.toScreen(m.map(it.second))) }
                    ?.takeIf { distance(touch, v.toScreen(m.map(it.second))) <= handleRadiusPx }
                    ?.let { return BlurSession(id, it.first) }
            }
        }
        // Gradient handles (shown while a fill panel is open) take priority over moving the object.
        vm.gradientTarget.value?.let { target ->
            val p = project
            val fill = GradientHandles.fillOf(p, target)
            val area = GradientHandles.areaOf(p, target)
            if (fill != null && area != null) {
                val touch = Vec2(position.x, position.y)
                GradientHandles.handles(fill, area.w, area.h)
                    .minByOrNull { distance(touch, v.toScreen(area.toArtboard.map(it.local))) }
                    ?.takeIf { distance(touch, v.toScreen(area.toArtboard.map(it.local))) <= handleRadiusPx }
                    ?.let { return GradientSession(target, it.kind, area) }
            }
        }
        cropping?.let { id ->
            // A collage cell's frame comes from the layout: only the photo moves inside it.
            if (project.isCollageCell(id)) return CropPanSession(id, position)
            // Crop mode: a handle moves that crop edge; anywhere else moves the photo in its frame.
            handleLayout(project, id, v, rotationOffsetPx)?.let { layout ->
                val p = Vec2(position.x, position.y)
                layout.handles.minByOrNull { distance(p, it.value) }
                    ?.takeIf { distance(p, it.value) <= handleRadiusPx }
                    ?.let { return CropEdgeSession(id, it.key, position) }
            }
            return CropPanSession(id, position)
        }
        val selection = project.liveSelection(store.selection.value)
        val single = selection.singleOrNull()
        // A selected collage: its divider grips resize the cells on either side.
        if (single != null && project.findNode(single) is com.insula.gramtools.core.model.CollageNode) {
            val touch = Vec2(position.x, position.y)
            collageDividers(project, single).minByOrNull { distance(touch, v.toScreen(it.grip)) }
                ?.takeIf { distance(touch, v.toScreen(it.grip)) <= handleRadiusPx * 1.4f }
                ?.let { return DividerSession(single, it.vertical, it.line) }
        }
        // A selected collage cell has no handles (the layout sets its frame); dragging it swaps photos.
        val cell = single?.takeIf { project.isCollageCell(it) }

        if (selection.size == 1 && cell == null) {
            handleLayout(project, selection.single(), v, rotationOffsetPx)?.let { layout ->
                val p = Vec2(position.x, position.y)
                if (distance(p, layout.rotation) <= handleRadiusPx) return RotateSession(layout.id, position)
                layout.handles.minByOrNull { distance(p, it.value) }
                    ?.takeIf { distance(p, it.value) <= handleRadiusPx }
                    ?.let { return ResizeSession(layout.id, it.key) }
            }
        }

        val path = hit(position, seen)
        if (path == null) return if (vm.multiSelect.value) MarqueeSession(position, selection) else PanSession(position)
        if (cell != null && path.any { it.id == cell }) return CellPanSession(cell, position)
        // Working inside a collage: dragging another of its photos picks that one and moves it in its frame.
        if (cell != null) {
            val other = (path.lastOrNull() as? ImageNode)?.takeIf {
                project.isCollageCell(it.id) && it.assetId.isNotEmpty() && path.any { n -> n is com.insula.gramtools.core.model.CollageNode && n.cells.any { c -> c.id == cell } }
            }
            if (other != null) {
                store.setSelection(setOf(other.id))
                return CellPanSession(other.id, position)
            }
        }
        val target = path.firstOrNull { it.id in selection }
        val ids = if (target != null) selection else setOf(path.first().id).also { store.setSelection(it) }
        return MoveSession(ids, position)
    }

    private fun snapThreshold(v: Viewport) = Snapping.threshold(snapDistancePx, v.zoom)

    private fun engaged(old: GestureVisuals, new: GestureVisuals) {
        val had = old.snapX.isNotEmpty() || old.snapY.isNotEmpty()
        val has = new.snapX.isNotEmpty() || new.snapY.isNotEmpty()
        if (has && (!had || new.snapX != old.snapX || new.snapY != old.snapY)) onSnapEngaged()
    }

    private abstract inner class EditSession(label: String, targetId: String?) : DragSession {
        init {
            store.beginTransaction(label, targetId)
        }

        protected fun show(visuals: GestureVisuals) {
            engaged(vm.visuals.value, visuals)
            vm.setVisuals(visuals)
        }

        override fun onEnd() {
            store.commit()
            vm.setVisuals(GestureVisuals.None)
        }

        override fun onCancel() {
            store.cancel()
            vm.setVisuals(GestureVisuals.None)
        }
    }

    private inner class MoveSession(private val ids: Set<String>, private val start: Offset) : EditSession("Move", ids.singleOrNull()) {
        private val startProject = project
        private val startBounds = startProject.artboardBounds(ids)
        private val targets = run {
            val (x, y) = extraSnapLines()
            Snapping.targets(startProject, exclude = ids, extraX = x, extraY = y)
        }

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            var delta = Vec2((position.x - start.x) / v.zoom, (position.y - start.y) / v.zoom)
            var visuals = GestureVisuals.None
            if (vm.snapping.value && startBounds != null) {
                val moved = Rect(startBounds.left + delta.x, startBounds.top + delta.y, startBounds.right + delta.x, startBounds.bottom + delta.y)
                val snap = Snapping.snapMove(moved, targets, snapThreshold(v))
                delta = Vec2(delta.x + snap.dx, delta.y + snap.dy)
                visuals = GestureVisuals(snapX = snap.linesX, snapY = snap.linesY)
            }
            val d = delta
            store.update(Command { Edits.moveBy(ids, d).apply(startProject) })
            show(visuals)
        }
    }

    private inner class ResizeSession(private val id: String, private val handle: Handle) : EditSession("Resize", id) {
        private val startNode = project.findNode(id)!!
        private val toArtboard = project.parentToArtboard(id)
        private val axisAligned = abs(startNode.transform.rotation.value % 90f) < 0.01f && toArtboard.b == 0.0 && toArtboard.c == 0.0
        private val targets = run {
            val (x, y) = extraSnapLines()
            Snapping.targets(project, exclude = setOf(id), extraX = x, extraY = y)
        }

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            var p = Vec2(position.x, position.y).let(v::toArtboard)
            var visuals = GestureVisuals.None
            if (vm.snapping.value && axisAligned) {
                val t = snapThreshold(v)
                val sx = if (handle.hx != 0) Snapping.snapValue(p.x, targets.xs, t) else null
                val sy = if (handle.hy != 0) Snapping.snapValue(p.y, targets.ys, t) else null
                p = Vec2(sx?.first ?: p.x, sy?.first ?: p.y)
                visuals = GestureVisuals(snapX = listOfNotNull(sx?.second), snapY = listOfNotNull(sy?.second))
            }
            val node = if (startNode is com.insula.gramtools.core.model.TextNode) {
                // Text never distorts: sides change wrap width, corners scale the text size.
                com.insula.gramtools.core.editing.TextEdits.resizedText(startNode, toArtboard, handle, p, vm.measure)
            } else {
                // Corners keep proportions; with "Lock", every handle does.
                val locked = (startNode as? ImageNode)?.let { it.aspectLocked || it.maskSquare } == true
                val proportional = handle.isCorner || locked
                val sized = resized(startNode, toArtboard, handle, p, keepAspect = proportional)
                // A photo frame is a window: changing its shape shows more or less photo, never stretches it.
                // A photo in a shape (mask) is a window: its shape changes, the photo isn't stretched. A plain
                // photo simply resizes (side handles stretch it; corners or Lock ratio keep its proportions).
                if (startNode is ImageNode && !proportional && startNode.inShape) CropMath.keepPhotoScale(startNode, sized as ImageNode, -handle.hx, -handle.hy)
                else sized
            }
            store.update(Edits.replace(node))
            show(visuals)
        }
    }

    private inner class RotateSession(private val id: String, private val start: Offset) : EditSession("Rotate", id) {
        private val startNode = project.findNode(id)!!
        private val toArtboard = project.parentToArtboard(id)

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            val node = rotated(
                startNode, toArtboard,
                start.toArtboard(v), position.toArtboard(v),
                snap = vm.snapping.value,
            )
            store.update(Edits.replace(node))
            show(GestureVisuals(angle = node.transform.rotation.value))
        }
    }

    private inner class MarqueeSession(private val start: Offset, private val initial: Set<String>) : DragSession {
        private var rect: Rect? = null

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            val a = start.toArtboard(v)
            val b = position.toArtboard(v)
            rect = Rect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)).also {
                vm.setVisuals(GestureVisuals(marquee = it))
            }
        }

        override fun onEnd() {
            rect?.let { r ->
                val inside = project.layers
                    .filter { !it.hidden && !it.locked }
                    .filter { node -> project.artboardBounds(node.id)?.intersects(r) == true }
                    .map { it.id }
                store.setSelection(initial + inside)
            }
            vm.setVisuals(GestureVisuals.None)
        }

        override fun onCancel() = vm.setVisuals(GestureVisuals.None)
    }

    /** Drags a blur marker on the photo; the whole drag is one undo step. */
    private inner class BlurSession(private val id: String, private val kind: BlurHandleKind) : EditSession("Blur", id) {
        private val start = project.findNode(id) as? ImageNode
        private val toLocal = project.localToArtboard(id)?.invert()

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            val node = start ?: return
            val e = node.blur ?: return
            val m = toLocal ?: return
            val local = m.map(v.toArtboard(Vec2(position.x, position.y)))
            val next = BlurHandles.dragged(e, kind, local, node.size.width, node.size.height)
            store.update(ImageEdits.update(listOf(id)) { it.copy(blur = next) })
        }
    }

    /** Draws an arrow's path with a finger; the arrow follows the stroke live. One undo step. */
    private inner class DrawArrowSession(private val id: String, start: Offset) : EditSession("Draw arrow", id) {
        private val startNode = project.findNode(id) as com.insula.gramtools.core.model.ShapeNode
        private val toParent = project.parentToArtboard(id).invert()
        private val stroke = ArrayList<Vec2>().also { list -> artboardToParent(start)?.let(list::add) }
        private var last = start

        private fun artboardToParent(o: Offset): Vec2? {
            val v = viewport ?: return null
            val m = toParent ?: return null
            return m.map(v.toArtboard(Vec2(o.x, o.y)))
        }

        private fun tolerance(screenPx: Float): Float = screenPx / (viewport?.zoom ?: 1f)

        override fun onDrag(position: Offset) {
            if ((position - last).getDistance() < 2f) return
            last = position
            artboardToParent(position)?.let(stroke::add)
            ArrowEdits.fromStroke(startNode, stroke, tolerance(0.75f))?.let { drawn ->
                store.update(ArrowEdits.updateArrow(id) { drawn })
            }
        }

        override fun onEnd() {
            // Tidy the stroke into a few smooth points before saving it.
            val drawn = ArrowEdits.fromStroke(startNode, stroke, tolerance(6f))
            vm.stopDrawingArrow()
            if (drawn == null) { super.onCancel(); return }
            store.update(ArrowEdits.updateArrow(id) { drawn })
            super.onEnd()
        }

        override fun onCancel() {
            vm.stopDrawingArrow()
            super.onCancel()
        }
    }

    /** Drags one point of an arrow's drawn path; the box refits around the path. */
    private inner class ArrowPointSession(private val id: String, private val index: Int) : EditSession("Move point", id) {
        private val startNode = project.findNode(id) as com.insula.gramtools.core.model.ShapeNode
        private val toLocal = project.localToArtboard(id)?.invert()

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            val m = toLocal ?: return
            val local = m.map(v.toArtboard(Vec2(position.x, position.y)))
            val moved = ArrowEdits.refit(ArrowEdits.movePoint(startNode, index, local))
            store.update(ArrowEdits.updateArrow(id) { moved })
        }
    }

    /** Drags a gradient handle on the canvas; the whole drag is one undo step. */
    private inner class GradientSession(
        private val target: GradientTarget,
        private val kind: GradientHandleKind,
        private val area: GradientArea,
    ) : EditSession("Gradient", null) {
        private val startFill = GradientHandles.fillOf(project, target)
        private val toLocal = area.toArtboard.invert()

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            val fill = startFill ?: return
            val m = toLocal ?: return
            val local = m.map(v.toArtboard(Vec2(position.x, position.y)))
            store.update(GradientHandles.setFill(target, GradientHandles.dragged(fill, kind, local, area.w, area.h), vm.measure))
        }
    }

    /** Drags one crop edge or corner; the photo stays put. Runs inside crop mode's own transaction. */
    private inner class CropEdgeSession(
        private val id: String,
        private val handle: com.insula.gramtools.core.editing.geometry.Handle,
        private val start: Offset,
    ) : DragSession {
        private val startNode = project.findNode(id) as? ImageNode
        private val toLocal = project.localToArtboard(id)?.invert()

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            val node = startNode ?: return
            val m = toLocal ?: return
            val local = m.mapVector(Vec2((position.x - start.x) / v.zoom, (position.y - start.y) / v.zoom))
            cropUpdate(com.insula.gramtools.core.editing.Edits.replace(CropMath.cropEdge(node, handle.hx, handle.hy, local.x, local.y)))
        }
        override fun onEnd() = Unit
        override fun onCancel() = Unit
    }

    /** Moves the photo inside its fixed frame. Runs inside crop mode's own transaction. */
    private inner class CropPanSession(private val id: String, private val start: Offset) : DragSession {
        private val startNode = project.findNode(id) as? ImageNode
        private val toLocal = project.localToArtboard(id)?.invert()

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            val node = startNode ?: return
            val m = toLocal ?: return
            val local = m.mapVector(Vec2((position.x - start.x) / v.zoom, (position.y - start.y) / v.zoom))
            val dx = if (node.flipX) -local.x else local.x
            val dy = if (node.flipY) -local.y else local.y
            val crop = CropMath.pan(node.crop, node.size.width, node.size.height, dx, dy)
            cropUpdate(ImageEdits.update(listOf(id)) { it.copy(crop = crop) })
        }
        override fun onEnd() = Unit
        override fun onCancel() = Unit
    }

    /** Drags a collage divider: the cells on both sides grow and shrink, gaps stay even. */
    private inner class DividerSession(private val id: String, private val vertical: Boolean, private val line: Int) : EditSession("Resize cells", id) {
        private val startProject = project

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            val f = collageFraction(startProject, id, position.toArtboard(v), vertical) ?: return
            store.update(Command { com.insula.gramtools.core.editing.CollageEdits.moveDivider(id, vertical, line, f).apply(startProject) })
        }
    }

    /** Moves the photo inside a selected collage cell with one finger (the cell stays put). */
    private inner class CellPanSession(private val id: String, private val start: Offset) : EditSession("Move photo", id) {
        private val startNode = project.findNode(id) as? ImageNode
        private val toLocal = project.localToArtboard(id)?.invert()

        init {
            vm.setCellAdjust(id)
        }

        override fun onEnd() {
            super.onEnd()
            vm.setCellAdjust(null)
        }

        override fun onCancel() {
            super.onCancel()
            vm.setCellAdjust(null)
        }

        override fun onDrag(position: Offset) {
            val v = viewport ?: return
            val node = startNode ?: return
            val m = toLocal ?: return
            if (node.assetId.isEmpty()) return
            val local = m.mapVector(Vec2((position.x - start.x) / v.zoom, (position.y - start.y) / v.zoom))
            val dx = if (node.flipX) -local.x else local.x
            val dy = if (node.flipY) -local.y else local.y
            val crop = CropMath.pan(node.crop, node.size.width, node.size.height, dx, dy)
            store.update(ImageEdits.update(listOf(id)) { it.copy(crop = crop) })
        }
    }

    private inner class PanSession(private var last: Offset) : DragSession {
        override fun onDrag(position: Offset) {
            vm.beginViewGesture()
            vm.panViewport(position.x - last.x, position.y - last.y)
            last = position
        }
        override fun onEnd() = Unit
        override fun onCancel() = Unit
    }
}

private fun Rect.intersects(o: Rect) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
