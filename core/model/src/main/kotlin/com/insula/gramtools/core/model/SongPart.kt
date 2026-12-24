package com.insula.gramtools.core.model

/** The part of a song that plays under a design: [fromMs] to [toMs] of the song. */
data class SongPart(val fromMs: Long, val toMs: Long) {
    val lengthMs: Long get() = toMs - fromMs

    /** This part kept inside a [songMs]-long song, at least [MIN_MS] long (or the whole of a shorter song). */
    fun within(songMs: Long): SongPart {
        val song = songMs.coerceAtLeast(1L)
        val min = MIN_MS.coerceAtMost(song)
        val len = lengthMs.coerceIn(min, song)
        val s = fromMs.coerceIn(0L, song - len)
        return SongPart(s, s + len)
    }

    /** This part moved so [momentMs] of the [songMs]-long song is in its middle, as near as the song's ends allow. */
    fun around(momentMs: Long, songMs: Long): SongPart = (momentMs - lengthMs / 2).let { SongPart(it, it + lengthMs) }.within(songMs)

    companion object {
        /** The shortest part that can be picked. */
        const val MIN_MS = 1_000L

        /** A design without a length gets this much of the song at first. */
        const val DEFAULT_MS = 15_000L

        /** The part offered first: from the song's start, as long as the design ([designMs]; 0 = [DEFAULT_MS]). */
        fun initial(songMs: Long, designMs: Long): SongPart =
            SongPart(0L, if (designMs > 0L) designMs else DEFAULT_MS).within(songMs)
    }
}
