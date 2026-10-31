package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class V20Test {
    @Test
    fun trimSpeedAndLoopMapDesignTimeToClipTime() {
        val clip = VideoClip(trimStartMs = 2000, trimEndMs = 6000) // 4 s used of a 10 s clip
        assertEquals(4000L, clip.playMs(10_000))
        assertEquals(2000L, clip.sourceAt(0, 10_000))
        assertEquals(3500L, clip.sourceAt(1500, 10_000))
        assertEquals(5999L, clip.sourceAt(9000, 10_000), "without loop the last frame holds")
        val fast = clip.copy(speed = 2f)
        assertEquals(2000L, fast.playMs(10_000))
        assertEquals(4000L, fast.sourceAt(1000, 10_000))
        val looped = clip.copy(loop = true)
        assertEquals(2500L, looped.sourceAt(4500, 10_000), "loops back to the trim start")
        // A trim past the end of the clip uses up to its end.
        assertEquals(1000L, VideoClip(trimStartMs = 9000, trimEndMs = 20_000).usedMs(10_000))
    }

    @Test
    fun invalidClipsAreRefused() {
        assertFailsWith<IllegalArgumentException> { VideoClip(trimStartMs = 3000, trimEndMs = 3000) }
        assertFailsWith<IllegalArgumentException> { VideoClip(speed = 8f) }
        assertFailsWith<IllegalArgumentException> { AudioTrack("t", "a", fadeInMs = -1) }
    }

    @Test
    fun musicFadesAndLowersUnderClipSound() {
        val t = AudioTrack("t", "song", startMs = 1000, trimStartMs = 0, trimEndMs = 11_000, volume = 1f, fadeInMs = 1000, fadeOutMs = 2000)
        assertEquals(0f, t.loudnessAt(500, 60_000, clipSound = false), "before it starts")
        assertEquals(0.5f, t.loudnessAt(1500, 60_000, clipSound = false), 1e-4f)
        assertEquals(1f, t.loudnessAt(5000, 60_000, clipSound = false))
        assertEquals(AudioTrack.DUCKED, t.loudnessAt(5000, 60_000, clipSound = true), 1e-4f)
        assertEquals(0.5f, t.loudnessAt(11_000, 60_000, clipSound = false), 1e-4f, "half way through the fade out")
        assertEquals(0f, t.loudnessAt(12_000, 60_000, clipSound = false), "after it ends")
    }

    @Test
    fun clipsAndMusicCountAsUsedAssets() {
        val p = fullFixtureProject()
        assertTrue("v1" in p.usedAssetIds() && "m1" in p.usedAssetIds())
        assertTrue(p.layers.any { it is ImageNode && it.isVideo })
    }

    @Test
    fun olderDesignsLoadWithoutVideoOrMusic() {
        val text = requireNotNull(javaClass.getResource("/fixtures/project-v19.json")).readText()
        val p = ProjectJson.load(text).project
        assertTrue(p.audio.isEmpty())
        assertTrue(p.layers.none { it is ImageNode && it.isVideo })
        assertEquals(0L, p.coverMs)
    }
}
