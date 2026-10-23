package com.insula.gramtools.core.render

import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.TextAlign
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TypeStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt

/** Supplies typefaces for text layers. Null means "not available": Inter (or the default) is used. */
fun interface TypefaceSource {
    fun typeface(font: FontRef): Typeface?
}

/** A laid-out text layer. Owns its paint, so cached layouts never affect each other. */
class LaidOutText(val layout: StaticLayout, val paint: TextPaint, val text: String, val style: TypeStyle) {
    /**
     * Draws only characters [start, end) from now on (the rest stays laid out but invisible), for
     * animating text piece by piece without cutting any letter. [showAll] undoes it.
     */
    fun showOnly(start: Int, end: Int) {
        val sp = layout.text as? android.text.Spannable ?: return
        sp.removeSpan(hideBefore)
        sp.removeSpan(hideAfter)
        if (start > 0) sp.setSpan(hideBefore, 0, start.coerceAtMost(sp.length), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (end < sp.length) sp.setSpan(hideAfter, end.coerceAtLeast(0), sp.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    fun showAll() {
        val sp = layout.text as? android.text.Spannable ?: return
        sp.removeSpan(hideBefore)
        sp.removeSpan(hideAfter)
    }

    private val hideBefore = HiddenSpan()
    private val hideAfter = HiddenSpan()

    /** Curved text applies only to a single line. */
    val curved: Boolean get() = style.curve != 0f && layout.lineCount == 1 && '\n' !in text

    /** Width of the single line, for curving. */
    val lineWidth: Float get() = paint.measureText(text)

    /** The arc's radius and sweep (radians) for curved text: the arc length equals the line width. */
    val arcSweep: Float get() = (abs(style.curve) * PI).toFloat()
    val arcRadius: Float get() = lineWidth / arcSweep.coerceAtLeast(1e-3f)

    /** Height the text occupies: the laid-out lines, or the arc's sag plus one line when curved. */
    val height: Float
        get() = if (curved) {
            val sag = arcRadius * (1f - cos(arcSweep / 2f))
            sag + style.size * style.lineHeight
        } else {
            // Every line gets the same height, including the last. Android's layout adds the extra
            // spacing between lines only, which would leave the last line short.
            layout.lineCount * style.size * style.lineHeight
        }
}

/** Builds and caches text layouts. Rebuilt only when the text, style, width or font changes. */
/** Bold: the font's heavier weight when there is one, otherwise a synthesized bold. */
private class BoldSpan(private val heavy: Typeface?) : android.text.style.MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) = apply(paint)
    override fun updateDrawState(paint: TextPaint) = apply(paint)
    private fun apply(paint: TextPaint) {
        if (heavy != null) paint.typeface = heavy else paint.isFakeBoldText = true
    }
}

/** Laid out but not drawn (fill, outline and gradients alike). */
private class HiddenSpan : android.text.style.CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) {
        tp.alpha = 0
    }
}

/** Italic: a slant (bundled fonts have no italic files). */
private class ItalicSpan : android.text.style.MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) { paint.textSkewX = -0.22f }
    override fun updateDrawState(paint: TextPaint) { paint.textSkewX = -0.22f }
}

/** The text with bold and italic applied to their ranges (plain text when there are none). */
internal fun styled(text: String, formats: List<com.insula.gramtools.core.model.TextFormat>, bold: Typeface?): CharSequence {
    val relevant = formats.filter { (it.bold || it.italic) && it.end > it.start }
    // Always spannable, so pieces of the text can be shown one at a time when it animates.
    val sp = android.text.SpannableString(text)
    relevant.forEach { f ->
        val a = f.start.coerceIn(0, text.length)
        val b = f.end.coerceIn(0, text.length)
        if (b <= a) return@forEach
        if (f.bold) sp.setSpan(BoldSpan(bold), a, b, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (f.italic) sp.setSpan(ItalicSpan(), a, b, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    return sp
}

class TextLayouts {
    private val cache = object : android.util.LruCache<String, LaidOutText>(64) {}

    /** [bold] is the font's heavier weight for bold ranges (null: a synthesized bold). */
    fun get(node: TextNode, typeface: Typeface, width: Float = node.size.width, bold: Typeface? = null): LaidOutText {
        val w = max(1, width.roundToInt())
        // Colors don't change the layout; leave them out so recoloring never re-lays out.
        val s = node.style
        val key = "${node.text.hashCode()}:${node.text.length}:${s.font}:${s.size}:${s.align}:${s.lineHeight}:" +
            "${s.letterSpacing}:${s.curve}:$w:${System.identityHashCode(typeface)}:${System.identityHashCode(bold)}:" +
            node.formats.filter { it.bold || it.italic }.joinToString(",") { "${it.start}-${it.end}${if (it.bold) "b" else ""}${if (it.italic) "i" else ""}" }
        cache.get(key)?.let { return it }
        val made = build(node.text, s, typeface, w, node.formats, bold)
        cache.put(key, made)
        return made
    }

    companion object {
        fun build(
            text: String,
            style: TypeStyle,
            typeface: Typeface,
            width: Int,
            formats: List<com.insula.gramtools.core.model.TextFormat> = emptyList(),
            bold: Typeface? = null,
        ): LaidOutText {
            val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
                this.typeface = typeface
                textSize = style.size
                letterSpacing = style.letterSpacing
                isSubpixelText = true
            }
            val align = when (style.align) {
                TextAlign.START, TextAlign.JUSTIFY -> Layout.Alignment.ALIGN_NORMAL
                TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
                TextAlign.END -> Layout.Alignment.ALIGN_OPPOSITE
            }
            // Line height is a multiple of the size, whatever the font's own spacing.
            val add = style.size * style.lineHeight - paint.fontSpacing
            val builder = StaticLayout.Builder.obtain(styled(text, formats, bold), 0, text.length, paint, width)
                .setAlignment(align)
                .setIncludePad(false)
                .setLineSpacing(add, 1f)
            if (style.align == TextAlign.JUSTIFY) {
                builder.setJustificationMode(
                    if (android.os.Build.VERSION.SDK_INT >= 29) android.graphics.text.LineBreaker.JUSTIFICATION_MODE_INTER_WORD
                    else @Suppress("WrongConstant") Layout.JUSTIFICATION_MODE_INTER_WORD, // same value on Android 8–9
                )
            }
            return LaidOutText(builder.build(), paint, text, style)
        }
    }
}

/** Measures the height a text layer needs at its current width (for auto-height text boxes). */
class TextMeasurer(private val fonts: TypefaceSource?) {
    private val layouts = TextLayouts()

    fun height(node: TextNode, width: Float = node.size.width): Float {
        val typeface = fonts?.typeface(node.style.font) ?: Typeface.DEFAULT
        val bold = if (node.formats.any { it.bold }) fonts?.typeface(node.style.font.copy(weight = (node.style.font.weight + 300).coerceAtMost(900))) else null
        return layouts.get(node, typeface, width, bold).height.coerceAtLeast(1f)
    }
}
