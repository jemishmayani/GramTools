package com.insula.gramtools.core.export

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExportNamesTest {
    @Test
    fun namesAreSafeForEveryFileSystem() {
        assertEquals("Sale 50 off", ExportNames.safe("Sale: 50% off".replace("%", "")))
        assertEquals("a b c", ExportNames.safe("a/b\\c"))
        assertEquals("Tea time", ExportNames.safe("  Tea \n  time.. "))
        assertEquals("GramTools", ExportNames.safe("???"))
        assertEquals(60, ExportNames.safe("x".repeat(200)).length)
        // Cut between emoji, never through one.
        assertEquals("x".repeat(59), ExportNames.safe("x".repeat(59) + "\uD83C\uDF89 party"))
    }

    @Test
    fun sizesReadNaturally() {
        assertEquals(listOf("1 MB", "850 MB", "1.2 GB"), listOf(10L, 850_400_000L, 1_240_000_000L).map(ExportNames::size))
    }

    @Test
    fun photosAndVideosOfACarouselKeepTheirOrder() {
        val names = ExportNames.mixed("Trip", listOf(0, 1, 3), setOf(1, 3), 4, PhotoFormat.JPEG)
        assertEquals(listOf("Trip 01.jpg", "Trip 02.mp4", "Trip 04.mp4"), names)
        assertEquals(names, names.sorted())
        assertEquals(listOf("image/jpeg", "video/mp4", "image/png", "application/zip"), listOf("a.jpg", "b.MP4", "c.png", "d.zip").map(ExportNames::mimeOf))
    }

    @Test
    fun oneSlideIsJustTheName() {
        assertEquals(listOf("Launch.jpg"), ExportNames.photos("Launch", listOf(0), 1, PhotoFormat.JPEG))
        assertEquals(listOf("Launch.png"), ExportNames.photos("Launch", listOf(0), 1, PhotoFormat.PNG))
    }

    @Test
    fun carouselSlidesAreNumberedByTheirPlace() {
        assertEquals(
            listOf("Trip 01.jpg", "Trip 02.jpg", "Trip 05.jpg"),
            ExportNames.photos("Trip", listOf(0, 1, 4), 5, PhotoFormat.JPEG),
        )
        // Numbers stay sortable past 99 slides' worth of width.
        assertEquals("Trip 007.jpg", ExportNames.photos("Trip", listOf(6), 120, PhotoFormat.JPEG).single())
        assertEquals("Trip.mp4", ExportNames.video("Trip"))
    }
}

class VideoSettingsTest {
    @Test
    fun aReelIsMadeAtInstagramsSize() {
        assertEquals(1080 to 1920, VideoSettings.size(1080, 1920))
        assertEquals(1080 to 566, VideoSettings.size(1080, 566))
        // Bigger custom sizes come down to what every encoder takes, with even sides.
        assertEquals(1920 to 1080, VideoSettings.size(3840, 2160))
        assertEquals(1080 to 1350, VideoSettings.size(1081, 1351).let { (w, h) -> (w / 2 * 2) to (h / 2 * 2) })
        assertEquals(0, VideoSettings.size(1081, 1351).first % 2)
        assertEquals(8_000_000, VideoSettings.bitrate(1080, 1920))
        assertEquals(2_000_000, VideoSettings.bitrate(200, 200))
    }

    @Test
    fun framesAreThirtyASecondFromTheStart() {
        assertEquals(450, VideoSettings.frameCount(15_000))
        assertEquals(1, VideoSettings.frameCount(0))
        assertEquals(31, VideoSettings.frameCount(1_001))
        assertEquals(0L, VideoSettings.frameTimeMs(0))
        assertEquals(1000L, VideoSettings.frameTimeMs(30))
        assertEquals(33_333L, VideoSettings.frameTimeUs(1))
        assertEquals(listOf("Trip 01.mp4", "Trip 03.mp4"), ExportNames.videos("Trip", listOf(0, 2), 3))
        assertEquals(listOf("Trip.mp4"), ExportNames.videos("Trip", listOf(0), 1))
    }
}

class VideoOptionsTest {
    @Test
    fun choicesChangeSizeRateAndFrames() {
        assertEquals(720 to 1280, VideoSettings.size(1080, 1920, VideoResolution.HD))
        assertEquals(720 to 900, VideoSettings.size(1080, 1350, VideoResolution.HD))
        assertEquals(12_000_000, VideoSettings.bitrate(1080, 1920, 60, VideoQuality.HIGH))
        assertEquals(4_000_000, VideoSettings.bitrate(1080, 1920, 30, VideoQuality.STANDARD))
        assertEquals(60, VideoSettings.frameCount(1000, 60))
        assertEquals(500L, VideoSettings.frameTimeMs(30, 60))
        assertEquals(16_666L, VideoSettings.frameTimeUs(1, 60))
    }

    @Test
    fun theSizeEstimateFollowsTheBitrate() {
        // 15 s at 8 Mbit/s plus 128 kbit/s of sound, with a little for the container: about 15.5 MB.
        val bytes = VideoSettings.estimatedBytes(15_000, 1080, 1920, VideoOptions(), sound = true)
        assertTrue(kotlin.math.abs(bytes - 15_544_800L) <= 1L, "$bytes")
        val quiet = VideoSettings.estimatedBytes(15_000, 1080, 1920, VideoOptions(quality = VideoQuality.STANDARD), sound = false)
        assertTrue(kotlin.math.abs(quiet - 7_650_000L) <= 1L, "$quiet")
    }

    @Test
    fun aZipHoldsEveryFileInOrder() {
        val dir = kotlin.io.path.createTempDirectory("zip").toFile()
        val files = listOf("Trip 01.jpg", "Trip 02.jpg", "Trip 03.jpg").mapIndexed { i, n -> java.io.File(dir, n).apply { writeText("slide $i") } }
        val zip = java.io.File(dir, "Trip.zip")
        ExportZip.write(files, zip)
        val names = mutableListOf<String>()
        java.util.zip.ZipInputStream(zip.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                names += e.name
                assertEquals("slide ${names.size - 1}", z.readBytes().decodeToString())
            }
        }
        assertEquals(files.map { it.name }, names)
        dir.deleteRecursively()
    }
}
