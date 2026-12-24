package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class SongPartTest {
    @Test
    fun theFirstPartIsAsLongAsTheDesign() {
        assertEquals(SongPart(0, 12_000), SongPart.initial(200_000, 12_000))
        assertEquals(SongPart(0, SongPart.DEFAULT_MS), SongPart.initial(200_000, 0))
        // A song shorter than the design: all of it.
        assertEquals(SongPart(0, 8_000), SongPart.initial(8_000, 12_000))
    }

    @Test
    fun aPartNeverRunsPastTheSongsEnd() {
        assertEquals(SongPart(188_000, 200_000), SongPart(195_000, 207_000).within(200_000), "slid back, same length")
        assertEquals(SongPart(0, 200_000), SongPart(-5_000, 400_000).within(200_000))
        assertEquals(1_000L, SongPart(50_000, 50_200).within(200_000).lengthMs, "never shorter than a second")
        assertEquals(SongPart(0, 500), SongPart(0, 100).within(500), "a very short song: all of it")
    }

    @Test
    fun aTouchedMomentLandsInTheMiddle() {
        assertEquals(SongPart(80_000, 116_000), SongPart(0, 36_000).around(98_000, 261_000))
        assertEquals(SongPart(0, 36_000), SongPart(50_000, 86_000).around(5_000, 261_000), "as far as the start allows")
        assertEquals(SongPart(225_000, 261_000), SongPart(0, 36_000).around(260_000, 261_000), "as far as the end allows")
    }
}
