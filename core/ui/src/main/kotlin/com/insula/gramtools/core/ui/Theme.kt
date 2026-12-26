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
 * The app's own colours: five pastels that mark kinds of things, on quiet surfaces. Nothing is
 * outlined: what can be pressed has a tone of its own. Text on a pastel is always ink, in light and dark.
 */
object Pop {
    val Ink = Color(0xFF1D1A26)
    val Lilac = Color(0xFFD6C9FF)
    val Mint = Color(0xFFBDF0DA)
    val Butter = Color(0xFFFFE79A)
    val Pink = Color(0xFFFFCFE2)
    val Sky = Color(0xFFC6E3FF)

    /** The pastels in the order groups of tools take them. */
    val pastels = listOf(Lilac, Mint, Butter, Pink, Sky)

    /** A pastel for the [index]th group, round and round. */
    fun pastel(index: Int): Color = pastels[((index % pastels.size) + pastels.size) % pastels.size]

    /** The frame around a picked part of a song or a strip. */
    val Outline = 2.dp
}

/** The colour of lines drawn on a timeline (the playhead, a picked bar): near black on light, near white on dark. */
@Immutable
data class PopColors(val line: Color, val dark: Boolean)

val LocalPop = staticCompositionLocalOf { PopColors(Pop.Ink, dark = false) }

private val LightColors = lightColorScheme(
    primary = Color(0xFF5A3FD6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE4DBFF),
    onPrimaryContainer = Color(0xFF1F0F5C),
    secondary = Color(0xFF5A3FD6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4DBFF),
    onSecondaryContainer = Color(0xFF1F0F5C),
    tertiary = Color(0xFF0E6B4A),
    onTertiary = Color.White,
    tertiaryContainer = Pop.Mint,
    onTertiaryContainer = Pop.Ink,
    background = Color(0xFFF6F4FA),
    onBackground = Pop.Ink,
    surface = Color(0xFFF6F4FA),
    onSurface = Pop.Ink,
    surfaceVariant = Color(0xFFEAE6F2),
    onSurfaceVariant = Color(0xFF4B4758),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEFECF5),
    surfaceContainerHigh = Color(0xFFEDE9F4),
    surfaceContainerHighest = Color(0xFFE5E0EE),
    outline = Color(0xFF7A7488),
    outlineVariant = Color(0xFFD5CFE0),
    inverseSurface = Color(0xFF322F3B),
    inverseOnSurface = Color(0xFFF5F0FB),
    inversePrimary = Color(0xFFCBBFFF),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Pop.Pink,
    onErrorContainer = Pop.Ink,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFCBBFFF),
    onPrimary = Color(0xFF2C1980),
    primaryContainer = Color(0xFF443397),
    onPrimaryContainer = Color(0xFFE8DFFF),
    secondary = Color(0xFFCBBFFF),
    onSecondary = Color(0xFF2C1980),
    secondaryContainer = Color(0xFF443397),
    onSecondaryContainer = Color(0xFFE8DFFF),
    tertiary = Pop.Mint,
    onTertiary = Pop.Ink,
    tertiaryContainer = Pop.Mint,
    onTertiaryContainer = Pop.Ink,
    background = Color(0xFF131218),
    onBackground = Color(0xFFE8E3F0),
    surface = Color(0xFF131218),
    onSurface = Color(0xFFE8E3F0),
    surfaceVariant = Color(0xFF34313D),
    onSurfaceVariant = Color(0xFFCAC4D6),
    surfaceContainerLowest = Color(0xFF0E0D12),
    surfaceContainerLow = Color(0xFF211F28),
    surfaceContainer = Color(0xFF1B1921),
    surfaceContainerHigh = Color(0xFF2C2A34),
    surfaceContainerHighest = Color(0xFF37343F),
    outline = Color(0xFF958FA3),
    outlineVariant = Color(0xFF494554),
    inverseSurface = Color(0xFFE8E3F0),
    inverseOnSurface = Color(0xFF322F3B),
    inversePrimary = Color(0xFF5A3FD6),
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
        "tonal button" to (c.onPrimaryContainer to c.primaryContainer),
        "text on a chip" to (c.onSurface to c.surfaceContainerHigh),
        "secondary text on a chip" to (c.onSurfaceVariant to c.surfaceContainerHighest),
        "link on cards" to (c.primary to c.surfaceContainerLow),
        "error" to (c.onError to c.error),
    )
    Pop.pastels.forEachIndexed { i, p -> pairs["ink on pastel $i"] = Pop.Ink to p }
    return pairs
}

/**
 * The phone's own font, as the rest of its apps have it, set a little tighter than the default so
 * names of tools fit under them.
 */
private val AppTypography = Typography().run {
    fun TextStyle.set(spacing: Float, weight: FontWeight? = null) = copy(letterSpacing = spacing.sp, fontWeight = weight ?: fontWeight)
    copy(
        titleLarge = titleLarge.set(0f, FontWeight.Medium), titleMedium = titleMedium.set(0.05f), titleSmall = titleSmall.set(0.05f),
        bodyLarge = bodyLarge.set(0.1f), bodyMedium = bodyMedium.set(0.1f), bodySmall = bodySmall.set(0.15f),
        labelLarge = labelLarge.set(0.05f), labelMedium = labelMedium.set(0.1f), labelSmall = labelSmall.set(0.1f),
    )
}

/** Fields and small tiles 12 dp, cards 20 dp, sheets 28 dp. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun GramToolsTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val pop = if (darkTheme) PopColors(DarkColors.onSurface, dark = true) else PopColors(Pop.Ink, dark = false)
    CompositionLocalProvider(LocalPop provides pop) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
