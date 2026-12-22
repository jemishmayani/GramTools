package com.insula.gramtools.feature.export

import kotlin.test.Test
import kotlin.test.assertEquals

class CaptionCountTest {
    @Test
    fun charactersAndHashtagsAreCounted() {
        assertEquals("0 of 2,200 characters", captionCount(""))
        assertEquals("16 of 2,200 characters, 1 hashtag", captionCount("Sleep #health 😴\n"))
        assertEquals("1,000 of 2,200 characters", captionCount("a".repeat(1000)))
        assertEquals("15 of 2,200 characters, 3 hashtags", captionCount("#a #नींद #b_2 #"))
    }
}
