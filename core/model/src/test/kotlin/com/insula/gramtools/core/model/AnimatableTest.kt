package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class AnimatableTest {
    private val ramp = Animatable(
        value = 99f,
        keyframes = listOf(Keyframe(100, 0f), Keyframe(200, 10f)),
    )

    @Test
    fun noKeyframesReturnsValueAtAnyTime() {
        val a = Animatable(5f)
        assertFalse(a.isAnimated)
        assertEquals(5f, a.valueAt(0))
        assertEquals(5f, a.valueAt(123_456))
    }

    @Test
    fun clampsBeforeFirstAndAfterLastKeyframe() {
        assertEquals(0f, ramp.valueAt(0))
        assertEquals(0f, ramp.valueAt(100))
        assertEquals(10f, ramp.valueAt(200))
        assertEquals(10f, ramp.valueAt(5_000))
    }

    @Test
    fun interpolatesLinearlyBetweenKeyframes() {
        assertEquals(5f, ramp.valueAt(150), 1e-5f)
        assertEquals(2.5f, ramp.valueAt(125), 1e-5f)
    }

    @Test
    fun easingOfStartKeyframeIsApplied() {
        val easeIn = Animatable(0f, listOf(Keyframe(0, 0f, Easing.EASE_IN), Keyframe(100, 8f)))
        assertEquals(1f, easeIn.valueAt(50), 1e-5f) // 0.5^3 * 8

        val hold = Animatable(0f, listOf(Keyframe(0, 3f, Easing.HOLD), Keyframe(100, 8f)))
        assertEquals(3f, hold.valueAt(99))
        assertEquals(8f, hold.valueAt(100))
    }

    @Test
    fun easingCurvesHitEndpoints() {
        for (easing in Easing.entries.filter { it != Easing.HOLD }) {
            assertEquals(0f, easing.transform(0f), 1e-6f, "$easing at 0")
            assertEquals(1f, easing.transform(1f), 1e-6f, "$easing at 1")
        }
        assertEquals(0.5f, Easing.EASE_IN_OUT.transform(0.5f), 1e-6f)
    }

    @Test
    fun interpolatesVectors() {
        val move = Animatable(Vec2.Zero, listOf(Keyframe(0, Vec2(0f, 0f)), Keyframe(1000, Vec2(100f, 50f))))
        assertEquals(Vec2(50f, 25f), move.valueAt(500))
    }

    @Test
    fun unsortedKeyframesAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            Animatable(0f, listOf(Keyframe(200, 0f), Keyframe(100, 1f)))
        }
        assertFailsWith<IllegalArgumentException> {
            Animatable(0f, listOf(Keyframe(100, 0f), Keyframe(100, 1f)))
        }
    }
}
