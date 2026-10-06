package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/**
 * v9: which brand color a color stands for. Templates mark their colors with roles so "Apply brand"
 * can swap exactly those for the active Brand Kit's colors, and nothing else.
 */
@Serializable
enum class ColorRole { PRIMARY, SECONDARY, ACCENT, BACKGROUND, TEXT }

/** v9: which brand font a text uses, so "Apply brand" can swap heading and body fonts. */
@Serializable
enum class FontRole { HEADING, BODY }
