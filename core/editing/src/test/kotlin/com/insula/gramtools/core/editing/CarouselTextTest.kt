package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.TextNode
import kotlin.math.ceil
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CarouselTextTest {
    private fun slides(text: String) = CarouselText.read(text).slides
    private fun s(heading: String, body: String = "") = SlideWords(heading, body)

    @Test
    fun emptyLinesCutSlides() {
        assertEquals(
            listOf(s("5 signs of a migraine"), s("Aura", "Zigzag lines before the pain."), s("Nausea", "Often worse with movement.")),
            slides("5 signs of a migraine\n\nAura\nZigzag lines before the pain.\n\n\nNausea\nOften worse with movement.\n"),
        )
    }

    @Test
    fun slideMarksCutSlidesAndAreRemoved() {
        val want = listOf(s("What is a stroke?"), s("Time is brain", "Every minute counts.\n\nCall for help."), s("Save this post"))
        assertEquals(want, slides("Slide 1: What is a stroke?\nSlide 2: Time is brain\nEvery minute counts.\n\nCall for help.\nSlide 3: Save this post"))
        assertEquals(want, slides("**Slide 1**\nWhat is a stroke?\n\n**Slide 2:** Time is brain\nEvery minute counts.\n\nCall for help.\n\n---\n[Slide 3]\nSave this post"))
        assertEquals(want, slides("SLIDE 1/3\nWhat is a stroke?\nSLIDE 2/3\nTime is brain\nEvery minute counts.\n\nCall for help.\nSLIDE 3/3\nSave this post"))
    }

    @Test
    fun dividersKeepEmptyLinesInASlide() {
        assertEquals(listOf(s("One", "a\n\nb"), s("Two")), slides("One\n\na\n\nb\n---\nTwo"))
        assertEquals(listOf(s("One"), s("Two")), slides("One\n* * *\nTwo\n\u2014\u2014\u2014"))
    }

    @Test
    fun markdownAndLabelsAreCleaned() {
        assertEquals(
            listOf(s("Sleep better", "\u2022 No screens\n\u2022 Cool room"), s("Why it works", "Your brain cleans itself.")),
            slides("## Sleep better\n- **No** screens\n- Cool room\n\n## Why it works\nYour *brain* cleans itself."),
        )
        assertEquals(listOf(s("Hello", "There"), s("Bye")), slides("Heading: Hello\nBody: There\n---\nTitle: Bye"))
        assertEquals(listOf(s("2 * 3 * 4 is 24"), s("x")), slides("2 * 3 * 4 is 24\n\nx"))
    }

    @Test
    fun aPlainNumberedListIsASlideEach() {
        assertEquals(listOf(s("3 habits"), s("1. Walk"), s("2. Sleep", "Eight hours."), s("3. Talk")), slides("3 habits\n1. Walk\n2. Sleep\nEight hours.\n3. Talk"))
    }

    @Test
    fun longParagraphsLeadWithTheirFirstSentence() {
        val body = "Most of the brain's repair happens in deep sleep, and most deep sleep comes in the first half of the night."
        assertEquals(listOf(s("Sleep is repair.", body), s("b")), slides("Sleep is repair. $body\n\nb"))
        val one = "a very long sentence that never stops and goes on and on until it is certainly longer than any heading should be on a slide"
        assertEquals(listOf(s("", one), s("b")), slides("$one\n\nb"))
        assertEquals(s("Ask Dr. Shah"), slides("Ask Dr. Shah\n\nb").first())
    }

    @Test
    fun theCaptionAndHashtagsAreKeptApart() {
        val r = CarouselText.read("One\n\nTwo\n\nCaption: Save this for later.\nTell a friend.\n\n#brain #health")
        assertEquals(listOf(s("One"), s("Two")), r.slides)
        assertEquals("Save this for later.\nTell a friend.\n\n#brain #health", r.caption)
        assertEquals("#brain #\u0938\u0947\u0939\u0924", CarouselText.read("One\n\nTwo\n\n#brain #\u0938\u0947\u0939\u0924").caption)
    }

    @Test
    fun atMostTwentySlides() {
        val r = CarouselText.read((1..25).joinToString("\n\n") { "Part $it" })
        assertEquals(20, r.slides.size)
        assertEquals(5, r.leftOut)
        assertEquals(emptyList(), CarouselText.read(" \n\n ").slides)
    }

    /** About as tall as real text: letters just over half as wide as they're high. */
    private fun height(t: TextNode): Float {
        val perLine = max(1f, t.size.width / (t.style.size * 0.55f))
        return t.text.split('\n').sumOf { max(1, ceil(it.length / perLine).toInt()) } * t.style.size * t.style.lineHeight
    }

    @Test
    fun wordsStayOnTheirSlideAndNeverOverlap() {
        val long = "This sentence is here to fill the slide with words. ".repeat(12).trim()
        val script = CarouselText.read("A hook that makes people stop\n\n1. Short\nBody.\n\nHeading\n$long\n\n${"Many words ".repeat(130)}\n\nFollow for more")
        for (style in TextCarouselStyle.entries) for (aspect in CarouselAspect.entries) {
            val made = CarouselText.make(script, style, aspect, 5L, measure = ::height)
            val p = made.project
            assertEquals(5, p.slides.size)
            // A tall slide has room for it all.
            if (aspect == CarouselAspect.SQUARE) assertTrue(3 in made.crowded, "$style $aspect")
            assertTrue(1 !in made.crowded)
            for (i in p.slides.indices) {
                val r = p.slideRect(i)
                val texts = p.layers.filterIsInstance<TextNode>().filter { it.transform.position.value.x in r.left..r.right && it.name != "Swipe" }
                    .sortedBy { it.transform.position.value.y }
                assertTrue(texts.isNotEmpty())
                var below = 0f
                texts.forEach { t ->
                    val top = t.transform.position.value.y - t.size.height / 2f
                    val bottom = top + t.size.height
                    assertTrue(top >= below - 0.5f && bottom <= r.height * 0.905f, "$style $aspect slide $i: $top..$bottom")
                    below = bottom
                }
            }
            assertEquals(p, ProjectJson.decode(ProjectJson.encode(p)))
        }
    }

    @Test
    fun aBrandRestylesItAndStaysReadable() {
        val brand = Brand(
            mapOf(ColorRole.PRIMARY to Color.fromHex("#FF112233"), ColorRole.BACKGROUND to Color.fromHex("#FFFFFFFF"), ColorRole.TEXT to Color.fromHex("#FF101010")),
            FontRef(family = "lora", weight = 700), FontRef(family = "inter"),
        )
        for (style in TextCarouselStyle.entries) {
            val p = CarouselText.make(CarouselText.read("Hook\n\nOne\ntwo\n\nThree\nfour"), style, CarouselAspect.PORTRAIT, 5L, brand, ::height).project
            val texts = p.layers.filterIsInstance<TextNode>()
            assertTrue(texts.any { it.style.font.family == "lora" } && texts.none { it.style.font.family !in setOf("lora", "inter") })
            assertTrue(texts.all { Legibility.isReadable(p, it) }, "$style")
        }
    }
}
