package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class V22Test {
    @Test
    fun olderDesignsLoadWithoutFadesOrACaption() {
        val p = ProjectJson.load(requireNotNull(javaClass.getResource("/fixtures/project-v21.json")).readText()).project
        assertEquals("", p.caption)
        assertTrue(p.audio.none { it.muted })
        val clip = p.layers.filterIsInstance<ImageNode>().firstNotNullOf { it.video }
        assertEquals(0L, clip.fadeInMs)
        assertEquals(0L, clip.fadeOutMs)
        assertTrue(p.layers.all { (it.animation?.loopOffsetMs ?: 0L) == 0L })
    }

    @Test
    fun clipSoundFadesInAndOut() {
        val clip = VideoClip(volume = 0.8f, fadeInMs = 1000, fadeOutMs = 2000)
        assertEquals(0f, clip.loudnessAt(-1, 10_000, 10_000))
        assertEquals(0f, clip.loudnessAt(0, 10_000, 10_000))
        assertEquals(0.4f, clip.loudnessAt(500, 10_000, 10_000), 1e-4f)
        assertEquals(0.8f, clip.loudnessAt(5000, 10_000, 10_000), 1e-4f)
        assertEquals(0.4f, clip.loudnessAt(9000, 10_000, 10_000), 1e-4f)
        assertEquals(0f, clip.loudnessAt(10_000, 10_000, 12_000), "silent once the clip has played")
        // The layer leaves before the clip ends: the fade finishes there.
        assertEquals(0.4f, clip.loudnessAt(5000, 10_000, 6000), 1e-4f)
        // A looping clip plays on, and fades out where its layer leaves.
        val looped = clip.copy(loop = true)
        assertEquals(0.8f, looped.loudnessAt(10_000, 10_000, 30_000), 1e-4f)
        assertEquals(0.4f, looped.loudnessAt(29_000, 10_000, 30_000), 1e-4f)
        assertEquals(0f, clip.copy(muted = true).loudnessAt(5000, 10_000, 10_000))
        assertFailsWith<IllegalArgumentException> { VideoClip(fadeInMs = -1) }
    }

    @Test
    fun mutedMusicKeepsItsVolume() {
        val t = AudioTrack("t", "song", volume = 0.6f)
        assertEquals(0.6f, t.loudnessAt(1000, 60_000, clipSound = false))
        assertEquals(0f, t.copy(muted = true).loudnessAt(1000, 60_000, clipSound = false))
        assertTrue(t.copy(muted = true).silent && !t.silent && t.copy(volume = 0f).silent)
    }

    @Test
    fun aRepeatingMotionCanStartPartWay() {
        val zoom = Motion("ken-burns", durationMs = 4000)
        val whole = LayerAnimation(loop = zoom)
        val second = LayerAnimation(loop = zoom, startMs = 1500, loopOffsetMs = 1500)
        for (t in 1500L..8000L step 250L) assertEquals(Motions.stateAt(whole, t, 8000), Motions.stateAt(second, t, 8000), "at $t")
    }
}
