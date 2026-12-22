package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Transition
import com.insula.gramtools.core.model.Transitions

/** Transitions between photos and clips that follow each other (see [Transitions]). One command = one undo step. */
object TransitionEdits {
    /** Photo or clip [id] comes in with [transition] (null = a plain cut). Only where it follows another one. */
    fun set(id: String, transition: Transition?) = Command { p ->
        if (transition != null && Transitions.before(p, id) == null) p else p.updateNode(id) { n -> (n as? ImageNode)?.copy(transition = transition) ?: n }
    }

    /** The same [transition] at every place on the design where one photo or clip follows another. */
    fun setAll(transition: Transition?) = Command { p ->
        val ids = if (transition == null) p.layers.filter { it is ImageNode && it.transition != null }.map { it.id } else Transitions.joins(p).map { it.id }
        ids.fold(p) { acc: Project, id -> acc.updateNode(id) { n -> (n as? ImageNode)?.copy(transition = transition) ?: n } }
    }
}
