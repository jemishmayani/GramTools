package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class ColorNamesTest {
    private fun name(hex: String) = ColorNames.describe(Color.fromHex(hex).argb)

    @Test
    fun everydayNames() {
        assertEquals("white", name("#FFFFFFFF"))
        assertEquals("black", name("#FF000000"))
        assertEquals("gray", name("#FF808080"))
        assertEquals("red", name("#FFE11D48"))
        assertEquals("blue", name("#FF2F6BFF"))
        assertEquals("yellow", name("#FFFACC15"))
        assertEquals("green", name("#FF22C55E"))
        assertEquals("brown", name("#FF8B4513"))
        assertEquals("light blue", name("#FFBFDBFE"))
        assertEquals("dark blue", name("#FF00008B"))
    }
}
