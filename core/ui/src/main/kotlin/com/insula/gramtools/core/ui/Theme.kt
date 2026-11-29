package com.insula.gramtools.core.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Inter (SIL OFL 1.1), bundled as one variable font: the default font for designs. */
val InterFamily = FontFamily(
    listOf(400, 500, 600, 700).map { w ->
        Font(
            resId = R.font.inter_variable,
            weight = FontWeight(w),
            variationSettings = FontVariation.Settings(FontVariation.weight(w)),
        )
    },
)

/**
 * Bricolage Grotesque (SIL OFL 1.1): the interface font, one variable font cut down to Latin
 * letters. Text weights use its small optical size; the heavy weights, used for headings, a
 * larger one, so they look as drawn for big type.
 */
val BricolageFamily = FontFamily(
    listOf(400 to 14f, 500 to 14f, 600 to 16f, 700 to 24f, 800 to 36f).map { (w, opsz) ->
        Font(
            resId = R.font.bricolage_variable,
            weight = FontWeight(w),
            variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.Setting("opsz", opsz)),
        )
    },
)

/**
 * Pastel Pop: cream paper, five pastels, ink outlines and a hard offset shadow on what you press.
 * Text on a pastel is always ink, in light and dark.
 */
object Pop {
    val Ink = Color(0xFF141414)
    val Cream = Color(0xFFFFFBEF)
    val Lilac = Color(0xFFC8B6FF)
    val Mint = Color(0xFFB8F0D8)
    val Butter = Color(0xFFFFE58F)
    val Pink = Color(0xFFFFC6DE)
    val Sky = Color(0xFFBFE0FF)

    /** The pastels in the order groups of tools take them. */
    val pastels = listOf(Lilac, Mint, Butter, Pink, Sky)

    /** A pastel for the [index]th group, round and round. */
    fun pastel(index: Int): Color = pastels[((index % pastels.size) + pastels.size) % pastels.size]

    /** Outline width of pressable things and cards. */
    val Outline = 2.dp

    /** How far the hard shadow sits under a button or card. */
    val Shadow = 3.dp
}

/** The outline and shadow colors of the current theme (ink on light, cream on dark). */
@Immutable
data class PopColors(val line: Color, val shadow: Color, val dark: Boolean)

val LocalPop = staticCompositionLocalOf { PopColors(Pop.Ink, Pop.Ink, dark = false) }

private val LightColors = lightColorScheme(
    primary = Pop.Ink,
    onPrimary = Color.White,
    primaryContainer = Pop.Lilac,
    onPrimaryContainer = Pop.Ink,
    secondary = Color(0xFF5A3FD6),
    onSecondary = Color.White,
    secondaryContainer = Pop.Butter,
    onSecondaryContainer = Pop.Ink,
    tertiary = Color(0xFF0E6B4A),
    onTertiary = Color.White,
    tertiaryContainer = Pop.Mint,
    onTertiaryContainer = Pop.Ink,
    background = Pop.Cream,
    onBackground = Pop.Ink,
    surface = Pop.Cream,
    onSurface = Pop.Ink,
    surfaceVariant = Color(0xFFF4EEDD),
    onSurfaceVariant = Color(0xFF4A4740),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF4EEDD),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFEFE8D4),
    outline = Pop.Ink,
    outlineVariant = Color(0xFFD9D0B8),
    inverseSurface = Pop.Ink,
    inverseOnSurface = Pop.Cream,
    inversePrimary = Pop.Butter,
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Pop.Pink,
    onErrorContainer = Pop.Ink,
)

private val DarkColors = darkColorScheme(
    primary = Pop.Cream,
    onPrimary = Pop.Ink,
    primaryContainer = Pop.Lilac,
    onPrimaryContainer = Pop.Ink,
    secondary = Pop.Lilac,
    onSecondary = Pop.Ink,
    secondaryContainer = Pop.Butter,
    onSecondaryContainer = Pop.Ink,
    tertiary = Pop.Mint,
    onTertiary = Pop.Ink,
    tertiaryContainer = Pop.Mint,
    onTertiaryContainer = Pop.Ink,
    background = Color(0xFF16141C),
    onBackground = Pop.Cream,
    surface = Color(0xFF16141C),
    onSurface = Pop.Cream,
    surfaceVariant = Color(0xFF2C2838),
    onSurfaceVariant = Color(0xFFD6CFBF),
    surfaceContainerLowest = Color(0xFF110F16),
    surfaceContainerLow = Color(0xFF221F2B),
    surfaceContainer = Color(0xFF1C1924),
    surfaceContainerHigh = Color(0xFF221F2B),
    surfaceContainerHighest = Color(0xFF2C2838),
    outline = Pop.Cream,
    outlineVariant = Color(0xFF47414F),
    inverseSurface = Pop.Cream,
    inverseOnSurface = Pop.Ink,
    inversePrimary = Pop.Ink,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Pop.Pink,
    onErrorContainer = Pop.Ink,
)

/** The theme's color pairs that carry text, for the readability test (name to foreground/background). */
internal fun textPairs(dark: Boolean): Map<String, Pair<Color, Color>> {
    val c = if (dark) DarkColors else LightColors
    val pairs = mutableMapOf(
        "text on background" to (c.onBackground to c.background),
        "secondary text on background" to (c.onSurfaceVariant to c.background),
        "text on cards" to (c.onSurface to c.surfaceContainerLow),
        "secondary text on cards" to (c.onSurfaceVariant to c.surfaceContainerLow),
        "main button" to (c.onPrimary to c.primary),
        "secondary button" to (c.onSecondary to c.secondary),
        "error" to (c.onError to c.error),
    )
    Pop.pastels.forEachIndexed { i, p -> pairs["ink on pastel $i"] = Pop.Ink to p }
    return pairs
}

private fun Typography.pop(f: FontFamily): Typography {
    fun TextStyle.f(weight: FontWeight? = null, spacing: Float? = null) =
        copy(fontFamily = f, fontWeight = weight ?: fontWeight, letterSpacing = spacing?.sp ?: letterSpacing)
    return Typography(
        displayLarge = displayLarge.f(FontWeight.ExtraBold, -1.5f), displayMedium = displayMedium.f(FontWeight.ExtraBold, -1f),
        displaySmall = displaySmall.f(FontWeight.ExtraBold, -0.8f),
        headlineLarge = headlineLarge.f(FontWeight.ExtraBold, -0.8f), headlineMedium = headlineMedium.f(FontWeight.ExtraBold, -0.6f),
        headlineSmall = headlineSmall.f(FontWeight.ExtraBold, -0.4f),
        titleLarge = titleLarge.f(FontWeight.ExtraBold, -0.3f), titleMedium = titleMedium.f(FontWeight.Bold), titleSmall = titleSmall.f(FontWeight.Bold),
        bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(FontWeight.Bold), labelMedium = labelMedium.f(FontWeight.SemiBold), labelSmall = labelSmall.f(FontWeight.SemiBold),
    )
}

private val AppTypography = Typography().pop(BricolageFamily)

/** Rounded and friendly: buttons and cards 16 dp, sheets and big cards 24 dp. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun GramToolsTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val pop = if (darkTheme) PopColors(Pop.Cream, Pop.Cream.copy(alpha = 0.85f), dark = true) else PopColors(Pop.Ink, Pop.Ink, dark = false)
    CompositionLocalProvider(LocalPop provides pop) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
