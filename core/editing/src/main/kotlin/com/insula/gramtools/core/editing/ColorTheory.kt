package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Color sense for the whole app: contrast (WCAG), readable variants, and harmonious suggestions
 * built from the colors a design already uses.
 */
object ColorTheory {
    /** Body text needs this much contrast; large headings 3. */
    const val READABLE = 4.5f
    const val READABLE_LARGE = 3f

    private fun channel(c: Int) = (c / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

    /** Relative luminance, 0 (black) to 1 (white). */
    fun luminance(c: Color): Float {
        val a = c.argb
        return (0.2126 * channel(a shr 16 and 255) + 0.7152 * channel(a shr 8 and 255) + 0.0722 * channel(a and 255)).toFloat()
    }

    /** WCAG contrast ratio, 1 (same) to 21 (black on white). */
    fun contrast(a: Color, b: Color): Float {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
    }

    fun isDark(c: Color) = luminance(c) < 0.18f

    /** [c] as hue (0..360), saturation and lightness (0..1). */
    fun hsl(c: Color): FloatArray {
        val r = (c.argb shr 16 and 255) / 255f
        val g = (c.argb shr 8 and 255) / 255f
        val b = (c.argb and 255) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        if (mx == mn) return floatArrayOf(0f, 0f, l)
        val d = mx - mn
        val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f))
            g -> ((b - r) / d + 2f)
            else -> ((r - g) / d + 4f)
        } * 60f
        return floatArrayOf(h, s, l)
    }

    /** A color from hue, saturation, lightness, with [alpha] 0..255. */
    fun fromHsl(h: Float, s: Float, l: Float, alpha: Int = 255): Color {
        val hh = ((h % 360f) + 360f) % 360f / 360f
        val ss = s.coerceIn(0f, 1f)
        val ll = l.coerceIn(0f, 1f)
        fun hue(p: Float, q: Float, t0: Float): Float {
            var t = t0
            if (t < 0f) t += 1f
            if (t > 1f) t -= 1f
            return when {
                t < 1f / 6f -> p + (q - p) * 6f * t
                t < 0.5f -> q
                t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
                else -> p
            }
        }
        val (r, g, b) = if (ss == 0f) Triple(ll, ll, ll) else {
            val q = if (ll < 0.5f) ll * (1f + ss) else ll + ss - ll * ss
            val p = 2f * ll - q
            Triple(hue(p, q, hh + 1f / 3f), hue(p, q, hh), hue(p, q, hh - 1f / 3f))
        }
        fun byte(v: Float) = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
        return Color((alpha.coerceIn(0, 255) shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b))
    }

    /** The one color a fill mostly reads as (a gradient's average). */
    fun average(f: Fill): Color? = when (f) {
        is Fill.Solid -> f.color
        is Fill.LinearGradient -> mix(f.stops.map { it.color })
        is Fill.RadialGradient -> mix(f.stops.map { it.color })
        is Fill.SweepGradient -> mix(f.stops.map { it.color })
        else -> null
    }

    fun mix(colors: List<Color>): Color? {
        if (colors.isEmpty()) return null
        fun avg(shift: Int) = colors.map { it.argb shr shift and 255 }.average().toInt()
        return Color((avg(24) shl 24) or (avg(16) shl 16) or (avg(8) shl 8) or avg(0))
    }

    /** True when [f] can be seen through ([alpha] below half). */
    fun seeThrough(f: Fill): Boolean = average(f)?.let { (it.argb ushr 24) < 128 } ?: true

    /**
     * A version of [preferred] that reads on [behind]: same hue, lightness moved until the contrast
     * reaches [target]; black or white when the hue can't get there.
     */
    fun readable(preferred: Color, behind: Color, target: Float = READABLE): Color {
        if (contrast(preferred, behind) >= target) return preferred
        val (h, s, l) = hsl(preferred)
        val darker = isDark(behind).not()
        var step = l
        repeat(40) {
            step = if (darker) step - 0.025f else step + 0.025f
            if (step !in 0f..1f) return@repeat
            val c = fromHsl(h, s, step)
            if (contrast(c, behind) >= target) return c
        }
        return if (contrast(Color.White, behind) >= contrast(INK, behind)) Color.White else INK
    }

    val INK = Color.fromHex("#FF141418")

    private fun opaque(c: Color) = Color(c.argb or 0xFF000000.toInt())

    private fun distinct(colors: List<Color>): List<Color> {
        val out = ArrayList<Color>()
        for (c in colors) {
            val o = opaque(c)
            if (out.none { near(it, o) }) out += o
        }
        return out
    }

    private fun near(a: Color, b: Color): Boolean {
        val dr = abs((a.argb shr 16 and 255) - (b.argb shr 16 and 255))
        val dg = abs((a.argb shr 8 and 255) - (b.argb shr 8 and 255))
        val db = abs((a.argb and 255) - (b.argb and 255))
        return dr + dg + db < 36
    }

    /** What a color suggestion is for: each wants different colors. */
    enum class Purpose { TEXT, BOX, LINE, SHADOW, FILL, BACKGROUND }

    /**
     * Suggestions that fit a design: [theme] is the colors already on the slide (most used first),
     * [behind] what the layer sits on, [own] the layer's own main color (e.g. text over a box).
     */
    fun suggest(theme: List<Color>, behind: Color, purpose: Purpose, own: Color? = null, count: Int = 10): List<Color> {
        val base = distinct(theme.filter { (it.argb ushr 24) > 40 })
        val vivid = base.filter { hsl(it)[1] > 0.25f && hsl(it)[2] in 0.15f..0.85f }
        val hue = (vivid.firstOrNull() ?: base.firstOrNull())?.let { hsl(it)[0] } ?: 220f
        val sat = (vivid.firstOrNull()?.let { hsl(it)[1] } ?: 0.45f).coerceIn(0.25f, 0.85f)
        val out = when (purpose) {
            // Readable on what's behind: theme colors adjusted to read, the theme's own ink, then black/white.
            Purpose.TEXT -> base.map { readable(it, behind) } +
                listOf(readable(fromHsl(hue, sat * 0.6f, 0.12f), behind), readable(fromHsl(hue, sat * 0.3f, 0.96f), behind)) +
                listOf(readable(INK, behind), readable(Color.White, behind)) +
                vivid.map { readable(fromHsl(hsl(it)[0] + 180f, hsl(it)[1], hsl(it)[2]), behind, READABLE_LARGE) }
            // Behind text: theme colors that keep the text readable, plus soft tints of the theme hue.
            Purpose.BOX -> {
                val text = own ?: INK
                (base + listOf(fromHsl(hue, sat, 0.92f), fromHsl(hue, sat, 0.35f), fromHsl(hue + 30f, sat, 0.85f), fromHsl(hue, sat * 0.4f, 0.16f)))
                    .filter { contrast(it, text) >= READABLE }
                    .ifEmpty { listOf(if (isDark(text)) Color.White else INK) }
            }
            // Outlines and borders: stand out from the layer and what's behind it.
            Purpose.LINE -> (base + listOf(INK, Color.White, fromHsl(hue, sat, 0.25f), fromHsl(hue + 180f, sat, 0.55f)))
                .filter { contrast(it, own ?: behind) >= 2f || contrast(it, behind) >= 2f }
            // Shadows: a deep shade of the theme hue, soft black, and a glow in the theme's brightest color.
            Purpose.SHADOW -> listOf(
                fromHsl(hue, sat * 0.5f, 0.12f, 0x66), Color(0x55000000), Color(0x33000000), fromHsl(hue, sat * 0.7f, 0.3f, 0x80),
            ) + vivid.take(3).map { Color((0xB3 shl 24) or (it.argb and 0xFFFFFF)) }
            // Shapes and fills: the theme, then its harmonies (analogous, complementary, tints and shades).
            Purpose.FILL -> base + listOf(
                fromHsl(hue + 30f, sat, 0.5f), fromHsl(hue - 30f, sat, 0.5f), fromHsl(hue + 180f, sat, 0.55f),
                fromHsl(hue, sat, 0.85f), fromHsl(hue, sat, 0.3f), fromHsl(hue + 150f, sat * 0.8f, 0.6f), fromHsl(hue + 210f, sat * 0.8f, 0.6f),
            )
            // Backgrounds: calm versions of the theme (light, deep, neutral) so content stays readable.
            Purpose.BACKGROUND -> listOf(
                fromHsl(hue, sat * 0.35f, 0.97f), fromHsl(hue, sat * 0.4f, 0.9f), fromHsl(hue, sat * 0.6f, 0.1f), fromHsl(hue, sat * 0.8f, 0.3f),
                fromHsl(hue + 30f, sat * 0.3f, 0.94f), Color.White, fromHsl(hue, 0.08f, 0.96f), INK,
            ) + base.filter { hsl(it)[1] < 0.6f }
        }
        return (if (purpose == Purpose.SHADOW) out else distinct(out)).take(count)
    }
}
