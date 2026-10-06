package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.Handle
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.resized
import com.insula.gramtools.core.editing.geometry.shiftedBy
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.newId

/**
 * Measures the height a text layer needs at its width (artboard pixels). Supplied by the editor,
 * which owns fonts and text layout; this module stays free of Android.
 */
fun interface TextHeight {
    fun of(node: TextNode): Float
}

/** Text layer commands. Every change re-measures the box so its height always fits the text. */
object TextEdits {

    const val DEFAULT_TEXT = "Your text"

    /** A new text layer centered on [center], [width] wide, at [size] text size. */
    fun newText(center: Vec2, width: Float, size: Float, measure: TextHeight, id: String = newId()): TextNode {
        val draft = TextNode(
            id = id,
            size = Size(width, size * 1.2f),
            transform = Transform(position = Animatable(center)),
            text = DEFAULT_TEXT,
            style = TypeStyle(size = size),
        )
        return draft.copy(size = Size(width, measure.of(draft)))
    }

    fun setText(id: String, text: String, measure: TextHeight) = Command { p ->
        // Typing real words replaces sample (placeholder) text.
        p.updateNode(id) { n ->
            (n as? TextNode)?.let { remeasured(it.copy(text = text, placeholder = false, marks = marksAfterEdit(it.marks, it.text, text)), measure) } ?: n
        }
    }

    /**
     * Keeps marks on their words when the text changes: positions before the edit stay, positions
     * after it shift by the change, and a mark left with no characters is dropped.
     */
    fun marksAfterEdit(marks: List<com.insula.gramtools.core.model.TextMark>, old: String, new: String): List<com.insula.gramtools.core.model.TextMark> {
        if (marks.isEmpty() || old == new) return marks
        var prefix = 0
        val maxPrefix = minOf(old.length, new.length)
        while (prefix < maxPrefix && old[prefix] == new[prefix]) prefix++
        var suffix = 0
        while (suffix < old.length - prefix && suffix < new.length - prefix && old[old.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix++
        val delta = new.length - old.length
        val editEnd = new.length - suffix
        fun map(i: Int): Int = when {
            i <= prefix -> i
            i >= old.length - suffix -> i + delta
            else -> editEnd // inside the changed part: to its end
        }
        return marks.mapNotNull { m ->
            val s = map(m.start).coerceIn(0, new.length)
            val e = map(m.end).coerceIn(0, new.length)
            if (e > s) m.copy(start = s, end = e) else null
        }
    }

    fun addMark(id: String, mark: com.insula.gramtools.core.model.TextMark) = Command { p ->
        p.updateNode(id) { n -> (n as? TextNode)?.copy(marks = n.marks + mark) ?: n }
    }

    fun updateMark(id: String, markId: String, change: (com.insula.gramtools.core.model.TextMark) -> com.insula.gramtools.core.model.TextMark) = Command { p ->
        p.updateNode(id) { n -> (n as? TextNode)?.copy(marks = n.marks.map { if (it.id == markId) change(it) else it }) ?: n }
    }

    fun removeMark(id: String, markId: String) = Command { p ->
        p.updateNode(id) { n -> (n as? TextNode)?.copy(marks = n.marks.filter { it.id != markId }) ?: n }
    }

    /** Marks text as sample text (shown faintly until replaced), or back to normal text. */
    fun setPlaceholder(ids: Collection<String>, placeholder: Boolean) = Command { p ->
        ids.fold(p) { acc, id -> acc.updateNode(id) { n -> (n as? TextNode)?.copy(placeholder = placeholder) ?: n } }
    }

    /** Sets a text layer's wrap width; the box height follows the text, keeping the top edge. */
    fun setWidth(id: String, width: Float, measure: TextHeight) = Command { p ->
        p.updateNode(id) { n ->
            (n as? TextNode)?.let { t ->
                val w = width.coerceAtLeast(8f)
                val dx = (w - t.size.width) * t.transform.pivot.x * t.transform.scale.value.x
                val shift = Affine.rotateDegrees(t.transform.rotation.value.toDouble()).mapVector(Vec2(dx, 0f))
                remeasured(
                    t.copy(size = Size(w, t.size.height), transform = t.transform.copy(position = t.transform.position.shiftedBy(shift))),
                    measure,
                )
            } ?: n
        }
    }

    /** Applies [change] to the style of every selected text layer. */
    fun setStyle(ids: Collection<String>, measure: TextHeight, change: (TypeStyle) -> TypeStyle) = Command { p ->
        ids.fold(p) { acc, id ->
            acc.updateNode(id) { n -> (n as? TextNode)?.let { remeasured(it.copy(style = change(it.style)), measure) } ?: n }
        }
    }

    /**
     * Fits the box height to the text, keeping the box's top edge where it was (also when rotated),
     * so text grows downward as you type.
     */
    fun remeasured(node: TextNode, measure: TextHeight): TextNode {
        if (!node.autoHeight) return node
        val newH = measure.of(node).coerceAtLeast(1f)
        val oldH = node.size.height
        if (kotlin.math.abs(newH - oldH) < 0.01f) return node
        val t = node.transform
        val dy = (newH - oldH) * t.pivot.y * t.scale.value.y
        val shift = Affine.rotateDegrees(t.rotation.value.toDouble()).mapVector(Vec2(0f, dy))
        return node.copy(size = Size(node.size.width, newH), transform = t.copy(position = t.position.shiftedBy(shift)))
    }

    /**
     * Resizing text never distorts letters: side handles change the wrap width (height follows the
     * text); corner handles scale the text size. Top and bottom handles do nothing.
     */
    fun resizedText(
        start: TextNode,
        parentToArtboard: Affine,
        handle: Handle,
        pointer: Vec2,
        measure: TextHeight,
    ): TextNode {
        if (start.style.background?.keepSize == true) {
            // A fixed-size box resizes like a shape; the letters keep their size.
            return resized(start, parentToArtboard, handle, pointer, keepAspect = false, minSize = 8f) as TextNode
        }
        if (handle.hx == 0) return start
        val box = resized(start, parentToArtboard, handle, pointer, keepAspect = handle.isCorner, minSize = 8f) as TextNode
        return if (handle.isCorner) {
            val k = box.size.width / start.size.width
            remeasured(box.copy(style = start.style.copy(size = (start.style.size * k).coerceIn(4f, 2000f))), measure)
        } else {
            remeasured(box.copy(size = Size(box.size.width, start.size.height)), measure)
        }
    }

    /**
     * Turns a shape into a text layer with the same id, place, rotation, opacity and blend. The
     * shape's look becomes the text's background box (same color or gradient, same corners; an
     * ellipse becomes a fully rounded box) and its shadow carries over. The padding makes the box
     * match the shape's size; the text is centered and colored to contrast with the box.
     */
    fun shapeToText(id: String, measure: TextHeight, text: String = DEFAULT_TEXT) = Command { p ->
        val shape = p.findNode(id) as? com.insula.gramtools.core.model.ShapeNode ?: return@Command p
        val sc = shape.transform.scale.value
        val w = shape.size.width * kotlin.math.abs(sc.x)
        val h = shape.size.height * kotlin.math.abs(sc.y)
        val padX = (kotlin.math.min(w, h) * 0.12f).coerceIn(8f, 80f)
        val textW = (w - 2 * padX).coerceAtLeast(20f)
        val size = kotlin.math.min(h * 0.32f, textW * 0.16f).coerceIn(12f, 300f)
        val corner = if (shape.shape == com.insula.gramtools.core.model.ShapeType.ELLIPSE) kotlin.math.min(w, h) / 2f
        else shape.cornerRadius * kotlin.math.min(kotlin.math.abs(sc.x), kotlin.math.abs(sc.y))
        val base = when (val f = shape.fill) {
            is com.insula.gramtools.core.model.Fill.Solid -> f.color
            is com.insula.gramtools.core.model.Fill.LinearGradient -> f.stops.first().color
            is com.insula.gramtools.core.model.Fill.RadialGradient -> f.stops.first().color
            is com.insula.gramtools.core.model.Fill.SweepGradient -> f.stops.first().color
            else -> com.insula.gramtools.core.model.Color.White
        }
        val gradient = shape.fill.takeIf { it !is com.insula.gramtools.core.model.Fill.Solid && it !is com.insula.gramtools.core.model.Fill.ImageFill }
        val draft = TextNode(
            id = shape.id,
            name = "Text",
            size = Size(textW, size * 1.2f),
            transform = shape.transform.copy(scale = Animatable(Vec2.One)),
            opacity = shape.opacity,
            constraints = shape.constraints,
            blend = shape.blend,
            locked = shape.locked,
            hidden = shape.hidden,
            text = text,
            style = TypeStyle(
                size = size,
                fill = com.insula.gramtools.core.model.Fill.Solid(contrastOn(base)),
                align = com.insula.gramtools.core.model.TextAlign.CENTER,
                shadow = shape.shadow,
                background = com.insula.gramtools.core.model.TextBackground(color = base, padding = padX, cornerRadius = corner, fill = gradient),
            ),
        )
        // Keeps the shape's exact size (switchable to "fit to text" in the Background panel).
        val finished = draft.copy(
            size = Size(w, h),
            autoHeight = false,
            style = draft.style.copy(background = draft.style.background!!.copy(keepSize = true)),
        )
        p.updateNode(id) { finished }
    }

    /**
     * Switches text boxes between hugging their text and keeping a fixed size. Going fixed, the
     * layer grows by the padding so the box looks the same; going back, it shrinks and re-measures.
     */
    fun setBoxSizeKept(ids: Collection<String>, keep: Boolean, measure: TextHeight) = Command { p ->
        ids.fold(p) { acc, id ->
            acc.updateNode(id) { n ->
                val t = n as? TextNode ?: return@updateNode n
                val bg = t.style.background ?: return@updateNode n
                if (bg.keepSize == keep) return@updateNode n
                if (keep) {
                    t.copy(
                        size = Size(t.size.width + bg.left + bg.right, t.size.height + bg.top + bg.bottom),
                        autoHeight = false,
                        style = t.style.copy(background = bg.copy(keepSize = true)),
                    )
                } else {
                    remeasured(
                        t.copy(
                            size = Size((t.size.width - bg.left - bg.right).coerceAtLeast(20f), t.size.height),
                            autoHeight = true,
                            style = t.style.copy(background = bg.copy(keepSize = false)),
                        ),
                        measure,
                    )
                }
            }
        }
    }

    /** Black or white, whichever reads better on [c]. */
    fun contrastOn(c: com.insula.gramtools.core.model.Color): com.insula.gramtools.core.model.Color {
        val argb = c.argb
        val lum = 0.299 * (argb shr 16 and 0xFF) + 0.587 * (argb shr 8 and 0xFF) + 0.114 * (argb and 0xFF)
        return if (lum > 150) com.insula.gramtools.core.model.Color.Black else com.insula.gramtools.core.model.Color.White
    }

    /** Re-measures every top-level text layer (for example after fonts load). Unchanged layers stay identical. */
    fun remeasureAll(p: Project, measure: TextHeight): Project =
        p.layers.fold(p) { acc, n -> if (n is TextNode) acc.updateNode(n.id) { remeasured(it as TextNode, measure) } else acc }
}
