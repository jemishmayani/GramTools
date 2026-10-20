package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/**
 * A look for a shape or photo frame: corners, border and shadow together, applied in one tap.
 * Sizes are fractions of the layer's shorter side (a border of 0.04 on a 500 px card is 20 px),
 * so a look fits any layer it's applied to. Not part of a project; saved looks live in settings.
 */
@Serializable
data class Look(
    val id: String,
    val name: String,
    val corner: Float = 0f,
    /** Width as a fraction of the shorter side. */
    val border: Border? = null,
    /** Blur and offset as fractions of the shorter side. */
    val shadow: Shadow? = null,
)
