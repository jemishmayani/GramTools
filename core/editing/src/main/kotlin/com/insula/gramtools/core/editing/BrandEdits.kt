package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.FontRole
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.TextNode

/** A brand to apply: a color per role and a heading/body font pairing. */
data class Brand(val colors: Map<ColorRole, Color>, val heading: FontRef, val body: FontRef)

/**
 * Apply brand: colors that carry a role take the brand's color for that role (fills, gradient
 * stops, text, the background), and fonts marked heading or body take the brand's fonts.
 * Untagged colors, untagged fonts and photos are never changed. One command = one undo step.
 */
object BrandEdits {

    fun apply(brand: Brand) = Command { p ->
        p.copy(
            background = recolor(p.background, brand),
            layers = p.layers.map { node(it, brand) },
            palette = p.palette + brand.colors,
        )
    }

    private fun node(n: Node, brand: Brand): Node = when (n) {
        is ShapeNode -> n.copy(fill = recolor(n.fill, brand))
        is TextNode -> n.copy(style = n.style.copy(fill = recolor(n.style.fill, brand), font = refont(n.style.font, brand)))
        is GroupNode -> n.copy(children = n.children.map { node(it, brand) })
        is ImageNode -> n // photos stay as they are
    }

    fun recolor(f: Fill, brand: Brand): Fill = when (f) {
        is Fill.Solid -> f.role?.let { r -> brand.colors[r]?.let { f.copy(color = it) } } ?: f
        is Fill.LinearGradient -> f.copy(stops = f.stops.map { s -> s.role?.let { r -> brand.colors[r]?.let { s.copy(color = it) } } ?: s })
        is Fill.RadialGradient -> f.copy(stops = f.stops.map { s -> s.role?.let { r -> brand.colors[r]?.let { s.copy(color = it) } } ?: s })
        is Fill.SweepGradient -> f.copy(stops = f.stops.map { s -> s.role?.let { r -> brand.colors[r]?.let { s.copy(color = it) } } ?: s })
        else -> f
    }

    fun refont(f: FontRef, brand: Brand): FontRef = when (f.role) {
        FontRole.HEADING -> brand.heading.copy(role = FontRole.HEADING)
        FontRole.BODY -> brand.body.copy(role = FontRole.BODY)
        null -> f
    }
}
