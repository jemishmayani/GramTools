package com.insula.gramtools.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class HueMemoryTest {
    @Test
    fun aFingerThatPassesThroughBlackOrGreyKeepsItsHue() {
        val m = HueMemory()
        assertEquals(220f, m.next(floatArrayOf(220f, 0.8f, 0.9f))[0])
        // Down to black, which says nothing of its hue or strength.
        m.picked(220f, 0.7f, 0f)
        assertEquals(listOf(220f, 0.7f, 0f), m.next(floatArrayOf(0f, 0f, 0f)).toList())
        // To the grey side, which has no hue.
        m.picked(220f, 0f, 0.5f)
        assertEquals(listOf(220f, 0f, 0.5f), m.next(floatArrayOf(0f, 0f, 0.5f)).toList())
    }

    @Test
    fun theHueBarKeepsItsRightEnd() {
        val m = HueMemory()
        m.picked(360f, 1f, 1f)
        assertEquals(360f, m.next(floatArrayOf(0f, 1f, 1f))[0])
    }

    @Test
    fun anotherColorBringsItsOwnHue() {
        val m = HueMemory()
        m.next(floatArrayOf(220f, 0.8f, 0.9f))
        assertEquals(listOf(30f, 0.5f, 0.8f), m.next(floatArrayOf(30f, 0.5f, 0.8f)).toList())
    }
}
