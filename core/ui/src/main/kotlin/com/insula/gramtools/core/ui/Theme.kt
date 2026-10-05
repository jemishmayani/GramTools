package com.insula.gramtools.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Inter (SIL OFL 1.1), bundled as one variable font. */
val InterFamily = FontFamily(
    listOf(400, 500, 600, 700).map { w ->
        Font(
            resId = R.font.inter_variable,
            weight = FontWeight(w),
            variationSettings = FontVariation.Settings(FontVariation.weight(w)),
        )
    },
)

/** DM Sans (SIL OFL 1.1): the interface font. Inter stays the default for designs. */
val DmSansFamily = FontFamily(
    listOf(400, 500, 600, 700).map { w ->
        Font(
            resId = R.font.dm_sans_variable,
            weight = FontWeight(w),
            variationSettings = FontVariation.Settings(FontVariation.weight(w)),
        )
    },
)

/**
 * "Clean light" (chosen direction B): white surfaces, hairline borders, soft shadows,
 * a near-black active tool and one blue accent. The dark scheme mirrors it in neutral greys.
 */
private val Accent = Color(0xFF2F6BFF)

private val LightColors = lightColorScheme(
    primary = Color(0xFF141418),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF141418),
    onPrimaryContainer = Color.White,
    secondary = Accent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEEF3FF),
    onSecondaryContainer = Color(0xFF0B2A80),
    background = Color.White,
    onBackground = Color(0xFF141418),
    surface = Color.White,
    onSurface = Color(0xFF141418),
    surfaceVariant = Color(0xFFF1F1F4),
    onSurfaceVariant = Color(0xFF5A5A64),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFAFB),
    surfaceContainer = Color(0xFFF4F4F6),
    surfaceContainerHigh = Color(0xFFEFEFF2),
    surfaceContainerHighest = Color(0xFFE9E9ED),
    outline = Color(0xFFCFCFD6),
    outlineVariant = Color(0xFFE4E4E9),
    inverseSurface = Color(0xFF141418),
    inverseOnSurface = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF4F4F6),
    onPrimary = Color(0xFF141418),
    primaryContainer = Color(0xFFF4F4F6),
    onPrimaryContainer = Color(0xFF141418),
    secondary = Color(0xFF6E97FF),
    onSecondary = Color(0xFF07163F),
    secondaryContainer = Color(0xFF1C2A4D),
    onSecondaryContainer = Color(0xFFDDE6FF),
    background = Color(0xFF151518),
    onBackground = Color(0xFFF1F1F4),
    surface = Color(0xFF1B1B1F),
    onSurface = Color(0xFFF1F1F4),
    surfaceVariant = Color(0xFF26262B),
    onSurfaceVariant = Color(0xFFA8A8B3),
    surfaceContainerLowest = Color(0xFF121215),
    surfaceContainerLow = Color(0xFF18181C),
    surfaceContainer = Color(0xFF111114),
    surfaceContainerHigh = Color(0xFF232328),
    surfaceContainerHighest = Color(0xFF2B2B31),
    outline = Color(0xFF4A4A52),
    outlineVariant = Color(0xFF2E2E34),
    inverseSurface = Color(0xFFF1F1F4),
    inverseOnSurface = Color(0xFF141418),
)

private fun Typography.withFamily(f: FontFamily): Typography {
    fun TextStyle.f() = copy(fontFamily = f)
    return Typography(
        displayLarge = displayLarge.f(), displayMedium = displayMedium.f(), displaySmall = displaySmall.f(),
        headlineLarge = headlineLarge.f(), headlineMedium = headlineMedium.f(), headlineSmall = headlineSmall.f(),
        titleLarge = titleLarge.f(), titleMedium = titleMedium.f(), titleSmall = titleSmall.f(),
        bodyLarge = bodyLarge.f(), bodyMedium = bodyMedium.f(), bodySmall = bodySmall.f(),
        labelLarge = labelLarge.f(), labelMedium = labelMedium.f(), labelSmall = labelSmall.f(),
    )
}

private val AppTypography = Typography().withFamily(DmSansFamily)

@Composable
fun GramToolsTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
