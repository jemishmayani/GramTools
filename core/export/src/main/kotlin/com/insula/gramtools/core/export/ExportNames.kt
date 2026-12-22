package com.insula.gramtools.core.export

/** Photo file types. JPEG is the default: Instagram re-compresses anyway, and it's a third of the size. */
enum class PhotoFormat(val extension: String, val mime: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
}

/** File names for exports. Pure, so they're tested on their own. */
object ExportNames {
    private const val MAX_NAME = 60
    private const val FALLBACK = "GramTools"
    private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val spaces = Regex("\\s+")

    /** [name] made safe as a file name: no characters file systems refuse, one space at a time, not too long. */
    fun safe(name: String): String =
        name.replace(forbidden, " ").replace(spaces, " ").trim().trim('.').take(MAX_NAME).trim().ifEmpty { FALLBACK }

    /**
     * Names for the photos of [slides] (indices into a design of [slideCount] slides): "Name.jpg"
     * for a one-slide design, otherwise "Name 01.jpg", "Name 02.jpg"… numbered by the slide's place
     * in the design (so a skipped slide leaves a gap) and as wide as the largest number.
     */
    fun photos(name: String, slides: List<Int>, slideCount: Int, format: PhotoFormat): List<String> {
        val base = safe(name)
        if (slideCount <= 1) return slides.map { "$base.${format.extension}" }
        val width = maxOf(2, slideCount.toString().length)
        return slides.map { "$base ${(it + 1).toString().padStart(width, '0')}.${format.extension}" }
    }

    /** [bytes] in words: "850 MB", "1.2 GB". */
    fun size(bytes: Long): String =
        if (bytes < 1_000_000_000L) "${(bytes / 1_000_000L).coerceAtLeast(1L)} MB"
        else String.format(java.util.Locale.ROOT, "%.1f GB", bytes / 1_000_000_000.0)

    /** The name of a design's video. */
    fun video(name: String): String = "${safe(name)}.mp4"

    /** Names for the videos of [slides]: numbered like [photos] when the design has several slides. */
    fun videos(name: String, slides: List<Int>, slideCount: Int): List<String> {
        if (slideCount <= 1) return slides.map { video(name) }
        val width = maxOf(2, slideCount.toString().length)
        return slides.map { "${safe(name)} ${(it + 1).toString().padStart(width, '0')}.mp4" }
    }
}
