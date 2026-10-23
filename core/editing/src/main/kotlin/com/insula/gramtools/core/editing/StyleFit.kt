package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.TypeStyle

/**
 * Fits a text style to where it's used: the words become readable on what's behind them, a box
 * that would vanish into the background takes a color from the design's theme, and an outline
 * that already makes the words stand out is respected.
 */
object StyleFit {
    fun fit(style: TypeStyle, behind: Color, theme: List<Color>): TypeStyle {
        val target = if (style.size >= 48f) ColorTheory.READABLE_LARGE else ColorTheory.READABLE
        val box = style.background
        if (box != null) {
            val boxColor = ColorTheory.average(box.paint) ?: box.color
            val newBox = if (ColorTheory.contrast(boxColor, behind) >= 1.4f) box else {
                val pick = ColorTheory.suggest(theme, behind, ColorTheory.Purpose.FILL)
                    .firstOrNull { ColorTheory.contrast(it, behind) >= 2f }
                    ?: if (ColorTheory.isDark(behind)) Color.White else ColorTheory.INK
                box.copy(color = pick, fill = null)
            }
            val newBoxColor = ColorTheory.average(newBox.paint) ?: newBox.color
            val fill = (style.fill as? Fill.Solid)?.let { f -> f.copy(color = ColorTheory.readable(f.color, newBoxColor, target)) } ?: style.fill
            return style.copy(background = newBox, fill = fill)
        }
        val outline = style.stroke
        if (outline != null && outline.width > 0f && ColorTheory.contrast(outline.color, behind) >= ColorTheory.READABLE_LARGE) return style
        val fill = (style.fill as? Fill.Solid)?.let { f -> f.copy(color = ColorTheory.readable(f.color, behind, target)) } ?: return style
        return style.copy(fill = fill)
    }
}
