package com.insula.gramtools.core.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill

/** One color of the active Brand Kit as offered in pickers: its name, paint and role. */
data class BrandSwatch(val name: String, val fill: Fill, val role: ColorRole?)

/** The active Brand Kit's colors (empty when there is none). Shown first in every color editor. */
val LocalBrandSwatches = staticCompositionLocalOf<List<BrandSwatch>> { emptyList() }

/** The swatch's paint, tagged with its role so Apply brand can update it later. */
fun BrandSwatch.taggedFill(): Fill = when (val f = fill) {
    is Fill.Solid -> f.copy(role = role)
    else -> f
}
