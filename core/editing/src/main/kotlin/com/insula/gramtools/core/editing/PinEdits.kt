package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Pin
import com.insula.gramtools.core.model.PinEdge
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.TextNode

/** Any layer with [pin] (null = placed automatically when the design is resized). */
fun Node.withPin(pin: Pin?): Node {
    val next = pin?.takeUnless { it.horizontal == PinEdge.AUTO && it.vertical == PinEdge.AUTO && it.scale }
    if (next == this.pin) return this
    return when (this) {
        is ShapeNode -> copy(pin = next)
        is ImageNode -> copy(pin = next)
        is TextNode -> copy(pin = next)
        is GroupNode -> copy(pin = next)
        is CollageNode -> copy(pin = next)
    }
}

/** Pin commands: where layers hold on when the design is resized. One undo step each. */
object PinEdits {
    /** Pins layers [ids] ([pin] null = back to automatic). */
    fun set(ids: Collection<String>, pin: Pin?) = Command { p ->
        ids.fold(p) { acc, id -> acc.updateNode(id) { it.withPin(pin) } }
    }
}
