package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.FontRole
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TextNode

/** A brand to apply: a color per role and a heading/body font pairing. */
data class Brand(val colors: Map<ColorRole, Color>, val heading: FontRef, val body: FontRef)

/**
 * Apply brand: colors that carry a role take the brand's color for that role (fills, gradient
 * stops, text, text boxes, borders, the background), and fonts marked heading or body take the
 * brand's fonts. Untagged colors, untagged fonts and photos are never changed. A solid color keeps
 * its own transparency (a 40% tint of the primary stays a 40% tint). One command = one undo step.
 */
object BrandEdits {

    fun apply(brand: Brand) = Command { p -> branded(p, brand, fonts = true) }

    /**
     * Only the colors of [colors] (by role), fonts untouched: e.g. a template slide taking the
     * palette of the design it's added to.
     */
    fun applyColors(colors: Map<com.insula.gramtools.core.model.ColorRole, Color>) = Command { p ->
        branded(p, Brand(colors, com.insula.gramtools.core.model.FontRef.Default, com.insula.gramtools.core.model.FontRef.Default), fonts = false)
    }

    private fun branded(p: com.insula.gramtools.core.model.Project, brand: Brand, fonts: Boolean): com.insula.gramtools.core.model.Project {
        val branded = p.copy(
            background = recolor(p.background, brand),
            slides = p.slides.map { s -> s.copy(background = s.background?.let { recolor(it, brand) }) },
            layers = p.layers.map { node(it, brand, fonts) },
            palette = p.palette + brand.colors,
            subtitles = p.subtitles?.let { SubtitleEdits.branded(it, brand, fonts) },
        )
        // Brand colors can land text on a background it can't be read on: those texts take the
        // most fitting readable brand color instead.
        return Legibility.ensureReadable(branded)
    }

    private fun node(n: Node, brand: Brand, fonts: Boolean = true): Node = when (n) {
        is ShapeNode -> n.copy(fill = recolor(n.fill, brand), border = n.border?.let { border(it, brand) })
        is TextNode -> n.copy(
            style = n.style.copy(
                fill = recolor(n.style.fill, brand),
                font = if (fonts) refont(n.style.font, brand) else n.style.font,
                background = n.style.background?.let { box(it, brand) },
            ),
        )
        is GroupNode -> n.copy(children = n.children.map { node(it, brand, fonts) })
        is com.insula.gramtools.core.model.CollageNode -> n.copy(
            background = n.background?.let { recolor(it, brand) },
            cells = n.cells.map { node(it, brand) as ImageNode },
        )
        is ImageNode -> n.copy(border = n.border?.let { border(it, brand) }) // the photo itself stays as it is
    }

    private fun border(b: Border, brand: Brand): Border {
        val fill = b.fill ?: return b
        val next = recolor(fill, brand)
        return if (next == fill) b else b.copy(fill = next, color = (next as? Fill.Solid)?.color ?: b.color)
    }

    private fun box(b: TextBackground, brand: Brand): TextBackground {
        val fill = b.fill ?: return b
        val next = recolor(fill, brand)
        return if (next == fill) b.copy(border = b.border?.let { border(it, brand) })
        else b.copy(fill = next, color = (next as? Fill.Solid)?.color ?: b.color, border = b.border?.let { border(it, brand) })
    }

    /** [to] with [from]'s alpha. */
    private fun keepAlpha(from: Color, to: Color) = Color((from.argb and 0xFF000000.toInt()) or (to.argb and 0x00FFFFFF))

    fun recolor(f: Fill, brand: Brand): Fill = when (f) {
        is Fill.Solid -> f.role?.let { r -> brand.colors[r]?.let { f.copy(color = keepAlpha(f.color, it)) } } ?: f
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
