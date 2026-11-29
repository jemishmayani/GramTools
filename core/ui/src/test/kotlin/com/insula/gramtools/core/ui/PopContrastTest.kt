package com.insula.gramtools.core.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

class PopContrastTest {
    private fun channel(c: Float) = if (c <= 0.03928f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    private fun luminance(c: Color) = 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    private fun ratio(a: Color, b: Color): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun everyTextPairIsReadableInLightAndDark() {
        for (dark in listOf(false, true)) {
            textPairs(dark).forEach { (name, pair) ->
                val r = ratio(pair.first, pair.second)
                assertTrue(r >= 4.5, "${if (dark) "dark" else "light"}: $name is ${"%.2f".format(r)}:1")
            }
        }
    }
}
