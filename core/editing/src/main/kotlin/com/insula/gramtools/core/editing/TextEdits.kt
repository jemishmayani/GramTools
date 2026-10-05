package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.Handle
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
        p.updateNode(id) { n -> (n as? TextNode)?.let { remeasured(it.copy(text = text), measure) } ?: n }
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
        if (handle.hx == 0) return start
        val box = resized(start, parentToArtboard, handle, pointer, keepAspect = handle.isCorner, minSize = 8f) as TextNode
        return if (handle.isCorner) {
            val k = box.size.width / start.size.width
            remeasured(box.copy(style = start.style.copy(size = (start.style.size * k).coerceIn(4f, 2000f))), measure)
        } else {
            remeasured(box.copy(size = Size(box.size.width, start.size.height)), measure)
        }
    }

    /** Re-measures every top-level text layer (for example after fonts load). Unchanged layers stay identical. */
    fun remeasureAll(p: Project, measure: TextHeight): Project =
        p.layers.fold(p) { acc, n -> if (n is TextNode) acc.updateNode(n.id) { remeasured(it as TextNode, measure) } else acc }
}
