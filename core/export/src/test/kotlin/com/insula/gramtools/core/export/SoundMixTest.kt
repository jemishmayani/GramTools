package com.insula.gramtools.core.export

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SoundMixTest {
    /** [frames] stereo frames all at [level] (a fraction of full scale). */
    private fun tone(frames: Int, level: Float) = ShortArray(frames * 2) { (level * 32767).toInt().toShort() }

    private fun mixed(clips: List<MixClip>, music: MixMusic?, from: Long, count: Int): ShortArray =
        ShortArray(count * 2).also { SoundMix.mix(clips, music, from, count, it) }

    @Test
    fun aClipPlaysOnlyWhileItsLayerIsOnScreen() {
        val clip = MixClip(tone(100, 0.5f), startFrame = 10, endFrame = 50, loop = false, gain = 1f)
        val out = mixed(listOf(clip), null, 0, 60)
        assertEquals(0, out[2 * 5].toInt(), "before it appears")
        assertTrue(out[2 * 20] > 16000, "while on screen")
        assertEquals(0, out[2 * 55].toInt(), "after it leaves")
    }

    @Test
    fun aShortClipIsSilentAfterItsEndUnlessItLoops() {
        val once = MixClip(tone(10, 0.5f), 0, 100, loop = false, gain = 1f)
        val looped = MixClip(tone(10, 0.5f), 0, 100, loop = true, gain = 1f)
        assertEquals(0, mixed(listOf(once), null, 30, 1)[0].toInt())
        assertTrue(mixed(listOf(looped), null, 30, 1)[0] > 16000)
    }

    @Test
    fun volumeAndMusicDuckingApply() {
        val clip = MixClip(tone(1000, 0.2f), 0, 500, loop = false, gain = 0.5f)
        val music = MixMusic(tone(1000, 0.4f), 0) { _, clipSound -> if (clipSound) 0.3f else 1f }
        val under = mixed(listOf(clip), music, 100, 1)[0] / 32767f
        val alone = mixed(listOf(clip), music, 700, 1)[0] / 32767f
        // 0.2 × 0.5 clip + 0.4 × 0.3 ducked music, then music alone at full.
        assertEquals(0.22f, under, 0.002f)
        assertEquals(0.4f, alone, 0.002f)
        assertEquals(0, mixed(emptyList(), null, 0, 1)[0].toInt(), "silence where nothing plays")
    }

    @Test
    fun aClipsVolumeCanChangeAsItPlays() {
        val fadeIn = com.insula.gramtools.core.model.VideoClip(fadeInMs = 1000)
        val clip = MixClip(java.nio.ShortBuffer.wrap(tone(88_200, 0.5f)), 44_100, 132_300, loop = false) { local -> fadeIn.loudnessAt(local, 2000, 2000) }
        assertEquals(0, mixed(listOf(clip), null, 44_100, 1)[0].toInt(), "silent as it appears")
        assertEquals(0.25f, mixed(listOf(clip), null, 66_150, 1)[0] / 32767f, 0.002f)
        assertEquals(0.5f, mixed(listOf(clip), null, 100_000, 1)[0] / 32767f, 0.002f)
    }

    @Test
    fun missingSoundIsNamed() {
        assertEquals(null, MissingSound.words(emptyList()))
        assertTrue("the clip that starts at 0:05" in MissingSound.words(listOf(MissingSound.Clip(5200)))!!)
        assertTrue("the clips that start at 0:00 and 1:05 and the music" in MissingSound.words(listOf(MissingSound.Music, MissingSound.Clip(65_000), MissingSound.Clip(0)))!!)
        assertTrue("0:05, the music and a voice recording, so" in MissingSound.words(listOf(MissingSound.Voice(1), MissingSound.Music, MissingSound.Clip(5000)))!!)
        assertTrue("4 clips" in MissingSound.words(List(4) { MissingSound.Clip(it * 1000L) })!!)
    }

    @Test
    fun loudSumsNeverClip() {
        val a = MixClip(tone(10, 0.9f), 0, 10, false, 1f)
        val b = MixClip(tone(10, 0.9f), 0, 10, false, 1f)
        val v = mixed(listOf(a, b), null, 0, 1)[0]
        assertTrue(v < 32767 && v > 29000, "bent under full scale: $v")
        assertEquals(0.5f, SoundMix.limit(0.5f))
        assertTrue(SoundMix.limit(5f) < 1f && SoundMix.limit(-5f) > -1f)
        assertEquals(44_100L, SoundMix.frameAt(1000))
        assertEquals(1000L, SoundMix.msAt(44_100))
    }
}
