package com.insula.gramtools.core.export

import kotlin.test.Test
import kotlin.test.assertEquals

class ExportNamesTest {
    @Test
    fun namesAreSafeForEveryFileSystem() {
        assertEquals("Sale 50 off", ExportNames.safe("Sale: 50% off".replace("%", "")))
        assertEquals("a b c", ExportNames.safe("a/b\\c"))
        assertEquals("Tea time", ExportNames.safe("  Tea \n  time.. "))
        assertEquals("GramTools", ExportNames.safe("???"))
        assertEquals(60, ExportNames.safe("x".repeat(200)).length)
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
