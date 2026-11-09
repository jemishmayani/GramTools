package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.allNodes
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.boundsOf
import com.insula.gramtools.core.editing.geometry.centerX
import com.insula.gramtools.core.editing.geometry.centerY
import com.insula.gramtools.core.editing.geometry.corners
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.localToParent
import com.insula.gramtools.core.editing.geometry.minus
import com.insula.gramtools.core.editing.geometry.moved
import com.insula.gramtools.core.editing.geometry.normalizeDegrees
import com.insula.gramtools.core.editing.geometry.parentOf
import com.insula.gramtools.core.editing.geometry.parentToArtboard
import com.insula.gramtools.core.editing.geometry.removeNodes
import com.insula.gramtools.core.editing.geometry.shiftedBy
import com.insula.gramtools.core.editing.geometry.siblingsOf
import com.insula.gramtools.core.editing.geometry.union
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.editing.geometry.updateSiblingsOf
import com.insula.gramtools.core.editing.geometry.withCommon
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.newId
import kotlin.math.abs
import kotlin.math.sqrt

enum class Arrange { FORWARD, BACKWARD, TO_FRONT, TO_BACK }
enum class Alignment { LEFT, CENTER_H, RIGHT, TOP, CENTER_V, BOTTOM }
enum class Axis { HORIZONTAL, VERTICAL }

/**
 * Every Phase 1 editing action as a pure [Command]. Commands that find nothing to change
 * return the same Project instance, so EditorStore records no undo step.
 */
object Edits {

    // --- Create and delete ---

    /** A new shape centered on [center], [width] wide (height equal for a square or circle). */
    fun newShape(type: ShapeType, center: Vec2, width: Float, fill: Fill, id: String = newId()) = ShapeNode(
        id = id,
        name = when (type) { ShapeType.RECT -> "Rectangle"; ShapeType.ELLIPSE -> "Ellipse"; ShapeType.ARROW -> "Arrow" },
        shape = type,
        // Arrows: a wide, low box (the arrow runs across it); room above and below for curves.
        size = if (type == ShapeType.ARROW) Size(width, width * 0.3f) else Size(width, width),
        arrow = if (type == ShapeType.ARROW) com.insula.gramtools.core.model.ArrowStyle(thickness = width * 0.025f) else null,
        transform = Transform(position = Animatable(center)),
        fill = fill,
    )

    /** Adds [node] on top of [parentId]'s children (or the top-level layers), or at [index]. */
    fun add(node: Node, parentId: String? = null, index: Int? = null) = Command { p ->
        fun List<Node>.inserted() = toMutableList().also { it.add((index ?: size).coerceIn(0, size), node) }
        if (parentId == null) p.copy(layers = p.layers.inserted())
        else p.updateNode(parentId) { (it as? GroupNode)?.copy(children = it.children.inserted()) ?: it }
    }

    /**
     * Adds photos as image layers, each fitted into 60% of [area] (artboard pixels) keeping its
     * proportions, centered and cascaded by 40 px so none hides another. [newIds] names the layers.
     */
    fun addImages(assets: List<com.insula.gramtools.core.model.Asset>, area: Rect, newIds: List<String>) = Command { p ->
        require(assets.size == newIds.size) { "One id per image" }
        if (assets.isEmpty()) return@Command p
        val maxW = area.width * 0.6f
        val maxH = area.height * 0.6f
        val nodes = assets.mapIndexed { i, a ->
            val k = minOf(maxW / a.width.coerceAtLeast(1), maxH / a.height.coerceAtLeast(1))
            val offset = 40f * i
            ImageNode(
                id = newIds[i],
                size = Size(a.width * k, a.height * k),
                transform = Transform(position = Animatable(Vec2(area.centerX + offset, area.centerY + offset))),
                assetId = a.id,
            )
        }
        p.copy(layers = p.layers + nodes, assets = p.assets + assets.associateBy { it.id })
    }

    fun delete(ids: Collection<String>) = Command { p -> p.removeNodes(ids.toSet()) }

    /**
     * Copies each node in [ids] directly above its original, offset by [offset].
     * [newIds] gives the top-level copies' ids (same order), so the caller can select them.
     */
    fun duplicate(ids: List<String>, newIds: List<String>, offset: Vec2 = Vec2(40f, 40f)) = Command { p ->
        require(ids.size == newIds.size) { "One new id per duplicated node" }
        ids.zip(newIds).fold(p) { acc, (id, copyId) ->
            val original = acc.findNode(id) ?: return@fold acc
            val copy = original.deepCopy(copyId).let { moved(it, acc.parentToArtboard(id), offset) }
            acc.updateSiblingsOf(id) { siblings ->
                siblings.toMutableList().also { it.add(siblings.indexOfFirst { n -> n.id == id } + 1, copy) }
            }
        }
    }

    /** A copy of this node with [id], and fresh ids for everything inside it. */
    internal fun Node.deepCopy(id: String): Node = when (this) {
        is ShapeNode -> copy(id = id)
        is ImageNode -> copy(id = id)
        is TextNode -> copy(id = id)
        is GroupNode -> copy(id = id, children = children.map { it.deepCopy(newId()) })
        is com.insula.gramtools.core.model.CollageNode -> copy(id = id, cells = cells.map { it.copy(id = newId()) })
    }

    // --- Transform ---

    /** Replaces a node by id; used while a gesture updates a transaction. */
    fun replace(node: Node) = Command { p -> p.updateNode(node.id) { node } }

    /** Moves nodes by [artboardDelta] (artboard pixels), whatever group they are in. */
    fun moveBy(ids: Collection<String>, artboardDelta: Vec2) = Command { p ->
        if (artboardDelta == Vec2.Zero) p
        else ids.fold(p) { acc, id ->
            val toArtboard = acc.parentToArtboard(id)
            acc.updateNode(id) { moved(it, toArtboard, artboardDelta) }
        }
    }

    /**
     * Numeric frame edit in the node's parent space. [x]/[y] are the top-left of the unrotated,
     * scaled box; [width]/[height] are its scaled size. Null leaves a value unchanged.
     */
    fun setFrame(
        id: String,
        x: Float? = null,
        y: Float? = null,
        width: Float? = null,
        height: Float? = null,
        rotation: Float? = null,
    ) = Command { p ->
        p.updateNode(id) { node ->
            val t = node.transform
            val s = t.scale.value
            val ew = width?.coerceAtLeast(1f) ?: (node.size.width * s.x)
            val eh = height?.coerceAtLeast(1f) ?: (node.size.height * s.y)
            val sized = when (node) {
                is ShapeNode -> node.copy(size = Size(ew / s.x, eh / s.y))
                is ImageNode -> node.copy(size = Size(ew / s.x, eh / s.y))
                is TextNode -> node.copy(size = Size(ew / s.x, eh / s.y))
                is GroupNode -> node.copy(
                    transform = t.copy(scale = t.scale.copy(value = Vec2(ew / node.size.width, eh / node.size.height))),
                )
                // A collage re-flows its cells into the new size (gaps stay even).
                is com.insula.gramtools.core.model.CollageNode -> CollageEdits.resized(node, Size(ew / s.x, eh / s.y))
            }
            val st = sized.transform
            val oldLeft = t.position.value.x - t.pivot.x * node.size.width * s.x
            val oldTop = t.position.value.y - t.pivot.y * node.size.height * s.y
            val left = x ?: oldLeft
            val top = y ?: oldTop
            val pos = Vec2(left + t.pivot.x * ew, top + t.pivot.y * eh)
            sized.withCommon(
                transform = st.copy(
                    position = st.position.shiftedBy(pos - st.position.value),
                    rotation = if (rotation != null) st.rotation.copy(value = normalizeDegrees(rotation)) else st.rotation,
                ),
            )
        }
    }

    // --- Appearance ---

    fun setFill(ids: Collection<String>, fill: Fill) = Command { p ->
        ids.fold(p) { acc, id -> acc.updateNode(id) { (it as? ShapeNode)?.copy(fill = fill) ?: it } }
    }

    fun setCornerRadius(ids: Collection<String>, radius: Float) = Command { p ->
        ids.fold(p) { acc, id -> acc.updateNode(id) { (it as? ShapeNode)?.copy(cornerRadius = radius.coerceAtLeast(0f)) ?: it } }
    }

    fun setOpacity(ids: Collection<String>, opacity: Float) = Command { p ->
        ids.fold(p) { acc, id ->
            acc.updateNode(id) { it.withCommon(opacity = it.opacity.copy(value = opacity.coerceIn(0f, 1f))) }
        }
    }

    fun setBlend(ids: Collection<String>, mode: com.insula.gramtools.core.model.BlendMode) = Command { p ->
        ids.fold(p) { acc, id -> acc.updateNode(id) { it.withCommon(blend = mode) } }
    }

    fun setBackground(fill: Fill) = Command { p -> if (p.background == fill) p else p.copy(background = fill) }

    // --- Layer state ---

    fun setLocked(ids: Collection<String>, locked: Boolean) = Command { p ->
        ids.fold(p) { acc, id -> acc.updateNode(id) { it.withCommon(locked = locked) } }
    }

    fun setHidden(ids: Collection<String>, hidden: Boolean) = Command { p ->
        ids.fold(p) { acc, id -> acc.updateNode(id) { it.withCommon(hidden = hidden) } }
    }

    fun rename(id: String, name: String) = Command { p ->
        val trimmed = name.trim()
        if (trimmed.isEmpty()) p else p.updateNode(id) { it.withCommon(name = trimmed) }
    }

    // --- Order ---

    /** Moves nodes among their siblings, keeping their relative order. */
    fun arrange(ids: Collection<String>, action: Arrange) = Command { p ->
        val byParent = ids.filter { p.findNode(it) != null }.groupBy { p.parentOf(it)?.id }
        byParent.values.fold(p) { acc, group ->
            val selected = group.toSet()
            acc.updateSiblingsOf(group.first()) { it.arranged(selected, action) }
        }
    }

    private fun List<Node>.arranged(selected: Set<String>, action: Arrange): List<Node> {
        val list = toMutableList()
        when (action) {
            Arrange.TO_FRONT -> return filter { it.id !in selected } + filter { it.id in selected }
            Arrange.TO_BACK -> return filter { it.id in selected } + filter { it.id !in selected }
            Arrange.FORWARD -> for (i in list.lastIndex - 1 downTo 0) {
                if (list[i].id in selected && list[i + 1].id !in selected) list.swap(i, i + 1)
            }
            Arrange.BACKWARD -> for (i in 1..list.lastIndex) {
                if (list[i].id in selected && list[i - 1].id !in selected) list.swap(i, i - 1)
            }
        }
        return list
    }

    private fun MutableList<Node>.swap(i: Int, j: Int) {
        val t = this[i]; this[i] = this[j]; this[j] = t
    }

    /** Moves a node to [index] among its siblings (layers panel drag). */
    fun moveToIndex(id: String, index: Int) = Command { p ->
        p.updateSiblingsOf(id) { siblings ->
            val from = siblings.indexOfFirst { it.id == id }
            if (from < 0) return@updateSiblingsOf siblings
            val list = siblings.toMutableList()
            val node = list.removeAt(from)
            list.add(index.coerceIn(0, list.size), node)
            list
        }
    }

    // --- Group ---

    /**
     * Groups nodes that share a parent. Every object keeps its exact on-screen position; the group
     * takes the place of the front-most selected object.
     */
    fun group(ids: Collection<String>, groupId: String, name: String = "Group") = Command { p ->
        val selected = ids.toSet()
        val first = ids.firstOrNull() ?: return@Command p
        val parentId = p.parentOf(first)?.id
        if (selected.size < 2 || selected.any { p.findNode(it) == null || p.parentOf(it)?.id != parentId }) {
            return@Command p
        }
        p.updateSiblingsOf(first) { siblings ->
            val members = siblings.filter { it.id in selected }
            val box = members.map { boundsOf(it.corners(it.localToParent())) }.reduce(Rect::union)
            val origin = Vec2(box.left, box.top)
            val children = members.map { child ->
                child.withCommon(transform = child.transform.copy(position = child.transform.position.shiftedBy(Vec2.Zero - origin)))
            }
            val group = GroupNode(
                id = groupId,
                name = name,
                size = Size(box.width, box.height),
                transform = Transform(position = Animatable(Vec2(box.centerX, box.centerY))),
                children = children,
            )
            val frontIndex = siblings.indexOfLast { it.id in selected }
            siblings.mapIndexedNotNull { i, n -> if (i == frontIndex) group else n.takeIf { it.id !in selected } }
        }
    }

    /**
     * Moves a group's children out to the group's parent, keeping each child's on-screen position,
     * rotation, scale and combined opacity. Exact unless the group has non-uniform scale and a child
     * is rotated by a non-right angle (a skew), which is approximated with uniform scale.
     */
    fun ungroup(groupId: String) = Command { p ->
        val group = p.findNode(groupId) as? GroupNode ?: return@Command p
        val g = group.localToParent()
        val gt = group.transform
        val gRot = gt.rotation.value
        val gs = gt.scale.value
        val gOpacity = group.opacity.value
        val lifted = group.children.map { child -> child.liftedOutOf(g, gRot, gs, gOpacity) }
        p.updateSiblingsOf(groupId) { siblings ->
            siblings.flatMap { if (it.id == groupId) lifted else listOf(it) }
        }
    }

    private fun Node.liftedOutOf(g: Affine, gRot: Float, gs: Vec2, gOpacity: Float): Node {
        val t = transform
        fun scaleFor(childRot: Float, cs: Vec2): Vec2 {
            if (abs(gs.x - gs.y) < 1e-4f) return Vec2(gs.x * cs.x, gs.y * cs.y)
            val r = ((normalizeDegrees(childRot) % 180f) + 180f) % 180f
            return when {
                r < 1e-3f || r > 180f - 1e-3f -> Vec2(gs.x * cs.x, gs.y * cs.y)
                abs(r - 90f) < 1e-3f -> Vec2(gs.y * cs.x, gs.x * cs.y)
                else -> sqrt(gs.x * gs.y).let { k -> Vec2(k * cs.x, k * cs.y) }
            }
        }
        val rotation = t.rotation
        val newTransform = t.copy(
            position = t.position.copy(
                value = g.map(t.position.value),
                keyframes = t.position.keyframes.map { it.copy(value = g.map(it.value)) },
            ),
            rotation = rotation.copy(
                value = normalizeDegrees(rotation.value + gRot),
                keyframes = rotation.keyframes.map { it.copy(value = normalizeDegrees(it.value + gRot)) },
            ),
            scale = t.scale.copy(
                value = scaleFor(rotation.value, t.scale.value),
                keyframes = t.scale.keyframes.map { it.copy(value = scaleFor(rotation.value, it.value)) },
            ),
        )
        val newOpacity = opacity.copy(
            value = opacity.value * gOpacity,
            keyframes = opacity.keyframes.map { it.copy(value = it.value * gOpacity) },
        )
        return withCommon(transform = newTransform, opacity = newOpacity)
    }

    // --- Align and distribute ---

    /**
     * Aligns nodes by their artboard bounds. One node aligns to the slide containing its center;
     * several align to their combined bounds.
     */
    fun align(ids: List<String>, alignment: Alignment) = Command { p ->
        val existing = ids.filter { p.findNode(it) != null }
        if (existing.isEmpty()) return@Command p
        val target = if (existing.size == 1) {
            val b = p.artboardBounds(existing.single()) ?: return@Command p
            val index = (b.centerX / p.slideSize.width).toInt().coerceIn(0, p.slides.lastIndex)
            p.slideRect(index)
        } else {
            p.artboardBounds(existing) ?: return@Command p
        }
        existing.fold(p) { acc, id ->
            val b = acc.artboardBounds(id) ?: return@fold acc
            val delta = when (alignment) {
                Alignment.LEFT -> Vec2(target.left - b.left, 0f)
                Alignment.CENTER_H -> Vec2(target.centerX - b.centerX, 0f)
                Alignment.RIGHT -> Vec2(target.right - b.right, 0f)
                Alignment.TOP -> Vec2(0f, target.top - b.top)
                Alignment.CENTER_V -> Vec2(0f, target.centerY - b.centerY)
                Alignment.BOTTOM -> Vec2(0f, target.bottom - b.bottom)
            }
            moveBy(listOf(id), delta).apply(acc)
        }
    }

    /** Equal gaps between 3 or more nodes along [axis]; the outermost two stay in place. */
    fun distribute(ids: List<String>, axis: Axis) = Command { p ->
        val items = ids.mapNotNull { id -> p.artboardBounds(id)?.let { id to it } }
        if (items.size < 3) return@Command p
        val horizontal = axis == Axis.HORIZONTAL
        fun Rect.start() = if (horizontal) left else top
        fun Rect.end() = if (horizontal) right else bottom
        val sorted = items.sortedBy { (_, b) -> (b.start() + b.end()) / 2f }
        val span = sorted.last().second.end() - sorted.first().second.start()
        val gap = (span - sorted.sumOf { (_, b) -> (b.end() - b.start()).toDouble() }.toFloat()) / (sorted.size - 1)
        var cursor = sorted.first().second.start()
        sorted.fold(p) { acc, (id, b) ->
            val shift = cursor - b.start()
            cursor += (b.end() - b.start()) + gap
            moveBy(listOf(id), if (horizontal) Vec2(shift, 0f) else Vec2(0f, shift)).apply(acc)
        }
    }

    /** Ids of every node, for "select all" and tests. */
    fun allIds(p: Project): List<String> = p.allNodes().map { it.id }
}
