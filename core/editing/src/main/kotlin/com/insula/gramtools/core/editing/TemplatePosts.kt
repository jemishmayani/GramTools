package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.BuiltInTemplates.post
import com.insula.gramtools.core.model.ColorRole.ACCENT
import com.insula.gramtools.core.model.ColorRole.BACKGROUND
import com.insula.gramtools.core.model.ColorRole.PRIMARY
import com.insula.gramtools.core.model.ColorRole.SECONDARY
import com.insula.gramtools.core.model.ColorRole.TEXT
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.TextAlign

/** The built-in single posts: square, and 4:5 where the design is tall. */
internal object TemplatePosts {
    fun all(): List<BuiltInTemplate> = everyday() + sharing() + health()

    private fun everyday() = listOf(
        post("quote-bold", "Bold quote", "Quote", TemplatePalette.Sunset, TemplateFonts.Editorial) {
            background = gradient(PRIMARY, SECONDARY, 120f)
            rect(0, 640f, -260f, 700f, 700f, solid(ACCENT, 46), ellipse = true)
            text(0, 84f, 70f, 300f, "“", 340f, color = ACCENT, align = TextAlign.START, lineHeight = 1f, sample = false)
            text(0, 90f, 320f, 900f, "Make it simple, but make it matter.", 116f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.06f)
            photo(0, 90f, 850f, 130f, 130f, mask = MaskShape.ELLIPSE, border = outline(ACCENT, 6f))
            text(0, 250f, 862f, 700f, "Your name", 46f, color = BACKGROUND, align = TextAlign.START)
            text(0, 250f, 922f, 700f, "What you do", 34f, heading = false, color = BACKGROUND, align = TextAlign.START)
        },
        post("announcement", "Big news", "Announcement", TemplatePalette.Ocean, TemplateFonts.Modern) {
            background = solid(PRIMARY)
            rect(0, 560f, -240f, 780f, 780f, solid(SECONDARY), ellipse = true)
            rect(0, 830f, 120f, 300f, 300f, solid(ACCENT), ellipse = true)
            pill(0, 90f, 110f, "NEW", TEXT, ACCENT, letterSpacing = 0.2f)
            text(0, 90f, 420f, 900f, "Something big is coming", 132f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.0f)
            wave(0, 96f, 842f, 300f, ACCENT)
            text(0, 90f, 912f, 760f, "All the details on Friday", 44f, heading = false, color = BACKGROUND, align = TextAlign.START)
            arrow(0, 880f, 922f, 110f, ACCENT, 10f)
        },
        post("photo-caption", "Photo + caption", "Personal", TemplatePalette.Sand, TemplateFonts.Elegant, tall = true) {
            photo(0, 60f, 60f, 960f, 960f, corner = 40f)
            pill(0, 100f, 898f, "Sunday, 6:40 PM", TEXT, BACKGROUND, size = 34f, padding = 20f)
            text(0, 70f, 1060f, 940f, "Golden hour, again", 92f, align = TextAlign.START, lineHeight = 1.05f)
            text(0, 72f, 1190f, 900f, "A few favourite moments from this week", 40f, heading = false, color = SECONDARY, align = TextAlign.START)
        },
        post("tips-list", "Quick tips", "Tips", TemplatePalette.Forest, TemplateFonts.Friendly, tall = true) {
            background = solid(PRIMARY)
            rect(0, 700f, -180f, 560f, 560f, solid(SECONDARY), ellipse = true)
            text(0, 80f, 90f, 860f, "3 tips to grow faster", 104f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.05f)
            listOf("Post at the same time every day", "Reply to comments in the first hour", "Keep a list of hooks that worked").forEachIndexed { i, tip ->
                val top = 410f + i * 290f
                rect(0, 80f, top, 920f, 256f, solid(BACKGROUND), corner = 40f)
                rect(0, 120f, top + 68f, 120f, 120f, solid(ACCENT), ellipse = true)
                text(0, 120f, top + 92f, 120f, "${i + 1}", 60f, sample = false)
                text(0, 284f, top + 64f, 660f, tip, 50f, heading = false, align = TextAlign.START, lineHeight = 1.25f, weight = 500)
            }
        },
        post("product", "Product spotlight", "Product", TemplatePalette.Pastel, TemplateFonts.Clean) {
            background = solid(ACCENT)
            rect(0, 560f, 0f, 520f, 1080f, solid(PRIMARY))
            photo(0, 450f, 150f, 530f, 780f, mask = MaskShape.ARCH, shadow = softShadow(0x40))
            eyebrow(0, 70f, 170f, 360f, "JUST IN", PRIMARY)
            text(0, 70f, 236f, 370f, "Meet the new classic", 88f, align = TextAlign.START, lineHeight = 1.02f)
            text(0, 70f, 590f, 350f, "Made to be used every single day.", 38f, heading = false, align = TextAlign.START, lineHeight = 1.35f)
            pill(0, 70f, 800f, "Shop now", BACKGROUND, PRIMARY)
        },
        post("event", "Event invite", "Event", TemplatePalette.Berry, TemplateFonts.Fashion, tall = true) {
            background = gradient(SECONDARY, PRIMARY, 90f)
            rect(0, 50f, 50f, 980f, 1250f, solid(BACKGROUND, 0), corner = 490f, border = outline(ACCENT, 5f))
            eyebrow(0, 140f, 230f, 800f, "YOU'RE INVITED", BACKGROUND, TextAlign.CENTER)
            text(0, 110f, 310f, 860f, "Summer Launch Party", 138f, color = BACKGROUND, lineHeight = 1.0f)
            text(0, 150f, 690f, 220f, "SAT", 50f, heading = false, color = BACKGROUND, letterSpacing = 0.12f, weight = 600)
            text(0, 390f, 622f, 300f, "14", 180f, color = ACCENT, lineHeight = 1f)
            text(0, 710f, 690f, 220f, "JUNE", 50f, heading = false, color = BACKGROUND, letterSpacing = 0.12f, weight = 600)
            rect(0, 160f, 780f, 200f, 4f, solid(ACCENT))
            rect(0, 720f, 780f, 200f, 4f, solid(ACCENT))
            text(0, 190f, 880f, 700f, "7 PM, The Garden Rooftop", 44f, heading = false, color = BACKGROUND)
            pill(0, 540f, 1020f, "Save your seat", TEXT, ACCENT, size = 42f, center = true)
        },
        post("before-after", "Before / after", "Before/after", TemplatePalette.Mono, TemplateFonts.Poster) {
            background = solid(TEXT)
            photo(0, 0f, 0f, 534f, 1080f)
            photo(0, 546f, 0f, 534f, 1080f)
            pill(0, 267f, 900f, "BEFORE", TEXT, BACKGROUND, size = 62f, center = true, corner = 14f, heading = true, padding = 20f)
            pill(0, 813f, 900f, "AFTER", BACKGROUND, TEXT, size = 62f, center = true, corner = 14f, heading = true, padding = 20f)
            rect(0, 465f, 465f, 150f, 150f, solid(BACKGROUND), ellipse = true, shadow = softShadow())
            arrow(0, 500f, 520f, 80f, TEXT, 10f)
        },
        post("about-me", "About me", "Personal", TemplatePalette.Lilac, TemplateFonts.Friendly, tall = true) {
            rect(0, 0f, 0f, 1080f, 520f, solid(PRIMARY))
            rect(0, -120f, -160f, 420f, 420f, solid(ACCENT), ellipse = true)
            rect(0, 860f, 250f, 340f, 340f, solid(SECONDARY), ellipse = true)
            photo(0, 310f, 210f, 460f, 460f, mask = MaskShape.ELLIPSE, border = outline(BACKGROUND, 18f))
            text(0, 90f, 720f, 900f, "Hi, I'm Alex", 112f)
            text(0, 140f, 880f, 800f, "I help small brands look bigger than they are. Here's what you'll find on this page.", 42f, heading = false, lineHeight = 1.4f)
            pills(0, 1140f, 34f, listOf(Triple("Design tips", TEXT, ACCENT), Triple("Client stories", BACKGROUND, PRIMARY), Triple("Coffee", BACKGROUND, SECONDARY)))
        },
        post("minimal", "Minimal statement", "Other", TemplatePalette.Mono, TemplateFonts.Elegant) {
            rect(0, 90f, 96f, 44f, 44f, solid(PRIMARY), ellipse = true)
            text(0, 90f, 400f, 900f, "Less,\nbut better.", 190f, align = TextAlign.START, lineHeight = 0.98f)
            rect(0, 90f, 900f, 900f, 3f, solid(ACCENT))
            text(0, 90f, 936f, 900f, "A note on doing fewer things well", 38f, heading = false, color = SECONDARY, align = TextAlign.START)
        },
        post("this-or-that", "This or that", "Other", TemplatePalette.Berry, TemplateFonts.Modern) {
            rect(0, 0f, 0f, 540f, 1080f, solid(PRIMARY))
            rect(0, 540f, 0f, 540f, 1080f, solid(SECONDARY))
            photo(0, 70f, 190f, 400f, 400f, mask = MaskShape.ELLIPSE, border = outline(BACKGROUND, 12f))
            photo(0, 610f, 190f, 400f, 400f, mask = MaskShape.ELLIPSE, border = outline(BACKGROUND, 12f))
            text(0, 40f, 640f, 460f, "Coffee", 100f, color = BACKGROUND)
            text(0, 580f, 640f, 460f, "Tea", 100f, color = BACKGROUND)
            rect(0, 460f, 310f, 160f, 160f, solid(ACCENT), ellipse = true, shadow = softShadow())
            text(0, 460f, 352f, 160f, "OR", 62f, sample = false)
            pill(0, 540f, 860f, "Comment your pick", TEXT, BACKGROUND, size = 42f, center = true)
        },
    )

    private fun sharing() = listOf(
        post("sale", "Sale", "Product", TemplatePalette.Neon, TemplateFonts.Loud) {
            rect(0, -100f, 650f, 1280f, 130f, solid(ACCENT), rotation = 6f)
            rect(0, -100f, 640f, 1280f, 170f, solid(PRIMARY), rotation = -5f)
            text(0, 40f, 190f, 1000f, "50% OFF", 260f, color = PRIMARY, lineHeight = 1.1f)
            text(0, 0f, 662f, 1080f, "FLASH SALE", 108f, color = BACKGROUND, rotation = -5f)
            text(0, 140f, 880f, 800f, "Everything in store, this weekend only", 42f, heading = false, weight = 500)
            text(0, 140f, 950f, 800f, "Use code WEEKEND", 42f, heading = false, color = SECONDARY, weight = 600)
        },
        post("testimonial", "Testimonial", "Quote", TemplatePalette.Ocean, TemplateFonts.Clean, tall = true) {
            background = gradient(PRIMARY, SECONDARY, 110f)
            rect(0, 80f, 190f, 920f, 970f, solid(BACKGROUND), corner = 60f, shadow = softShadow(0x40))
            rect(0, 140f, 110f, 170f, 170f, solid(ACCENT), ellipse = true)
            text(0, 140f, 130f, 170f, "“", 220f, lineHeight = 1f, sample = false)
            text(0, 140f, 350f, 800f, "The best decision we made this year. We save hours every week.", 78f, align = TextAlign.START, lineHeight = 1.16f)
            text(0, 140f, 830f, 800f, "★★★★★", 60f, heading = false, color = PRIMARY, align = TextAlign.START, sample = false)
            photo(0, 140f, 950f, 140f, 140f, mask = MaskShape.ELLIPSE)
            text(0, 312f, 966f, 620f, "Jamie Rivera", 46f, align = TextAlign.START)
            text(0, 312f, 1028f, 620f, "Studio North", 36f, heading = false, color = SECONDARY, align = TextAlign.START)
        },
        post("hiring", "We're hiring", "Announcement", TemplatePalette.Lilac, TemplateFonts.Grotesque) {
            background = solid(PRIMARY)
            rect(0, 660f, 560f, 620f, 620f, solid(ACCENT), ellipse = true)
            photo(0, 620f, 440f, 400f, 560f, corner = 200f, border = outline(BACKGROUND, 14f))
            text(0, 80f, 90f, 920f, "We're hiring", 170f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1f)
            text(0, 80f, 460f, 480f, "Front desk coordinator", 68f, color = ACCENT, align = TextAlign.START, lineHeight = 1.08f)
            text(0, 80f, 660f, 480f, "Full time, in person.\nStarts in March.", 42f, heading = false, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.4f)
            pill(0, 80f, 880f, "Apply by Friday", TEXT, BACKGROUND, size = 40f)
        },
        post("milestone", "Thank you", "Announcement", TemplatePalette.Midnight, TemplateFonts.Grotesque) {
            listOf(
                listOf(90f, 120f, 60f), listOf(900f, 90f, 90f), listOf(960f, 640f, 54f), listOf(60f, 700f, 80f), listOf(520f, 60f, 40f), listOf(810f, 880f, 44f), listOf(220f, 930f, 50f),
            ).forEachIndexed { i, (x, y, d) -> rect(0, x, y, d, d, solid(listOf(PRIMARY, SECONDARY, ACCENT)[i % 3]), corner = if (i % 2 == 0) 0f else d / 2f, rotation = if (i % 2 == 0) 20f + i * 17f else 0f) }
            wave(0, 690f, 170f, 150f, SECONDARY, 10f)
            wave(0, 90f, 560f, 130f, PRIMARY, 10f)
            text(0, 90f, 240f, 900f, "10K", 400f, color = PRIMARY, lineHeight = 1f)
            text(0, 90f, 660f, 900f, "Thank you!", 110f)
            text(0, 190f, 810f, 700f, "We built this page together", 42f, heading = false, color = SECONDARY)
        },
        post("photo-quote", "Quote on a photo", "Quote", TemplatePalette.Coral, TemplateFonts.Magazine, tall = true) {
            background = solid(TEXT)
            photo(0, 0f, 0f, 1080f, 1350f)
            shade(0, 420f, 930f)
            rect(0, 90f, 748f, 90f, 10f, solid(ACCENT), corner = 5f)
            text(0, 90f, 800f, 900f, "Rest is part of the work.", 124f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.03f)
            text(0, 90f, 1130f, 900f, "Save this for a hard day", 42f, heading = false, color = BACKGROUND, align = TextAlign.START)
        },
        post("moodboard", "Mood board", "Personal", TemplatePalette.Sand, TemplateFonts.Magazine, tall = true) {
            photo(0, 50f, 50f, 560f, 700f, corner = 28f)
            photo(0, 640f, 50f, 390f, 390f, corner = 28f)
            photo(0, 640f, 470f, 390f, 280f, corner = 28f)
            photo(0, 50f, 780f, 390f, 520f, corner = 28f)
            rect(0, 470f, 780f, 560f, 520f, solid(PRIMARY), corner = 28f)
            eyebrow(0, 520f, 840f, 460f, "NOW SAVING", BACKGROUND)
            text(0, 520f, 910f, 460f, "Warm, slow,\nlived in", 84f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.03f)
            arrow(0, 520f, 1220f, 120f, ACCENT, 8f)
        },
    )

    private fun health() = listOf(
        post("did-you-know", "Did you know?", HEALTH, TemplatePalette.Clinic, TemplateFonts.Care) {
            background = solid(ACCENT)
            rect(0, 60f, 60f, 960f, 960f, solid(BACKGROUND), corner = 56f)
            rect(0, 790f, 110f, 180f, 180f, solid(PRIMARY), ellipse = true)
            text(0, 790f, 140f, 180f, "?", 120f, color = BACKGROUND, lineHeight = 1f, sample = false)
            pill(0, 120f, 140f, "DID YOU KNOW?", BACKGROUND, SECONDARY, size = 34f, letterSpacing = 0.1f, padding = 22f)
            text(0, 120f, 350f, 840f, "Your brain stays busy all night while you sleep", 96f, align = TextAlign.START, lineHeight = 1.08f)
            wave(0, 124f, 800f, 260f, PRIMARY, 11f)
            text(0, 120f, 872f, 840f, "Add where the fact comes from", 36f, heading = false, color = PRIMARY, align = TextAlign.START)
        },
        post("warning-signs", "Know the signs", HEALTH, TemplatePalette.Coral, TemplateFonts.Care, tall = true) {
            eyebrow(0, 80f, 90f, 920f, "STROKE: KNOW THE SIGNS", PRIMARY)
            text(0, 80f, 146f, 920f, "Act F.A.S.T.", 130f, align = TextAlign.START, lineHeight = 1.05f)
            listOf(
                "F" to ("Face" to "One side droops"), "A" to ("Arms" to "One arm drifts down"),
                "S" to ("Speech" to "Slurred or strange"), "T" to ("Time" to "Call an ambulance now"),
            ).forEachIndexed { i, (letter, words) ->
                val top = 340f + i * 236f
                val last = i == 3
                rect(0, 80f, top, 920f, 212f, if (last) solid(PRIMARY) else solid(ACCENT), corner = 40f)
                rect(0, 110f, top + 30f, 152f, 152f, if (last) solid(BACKGROUND) else solid(PRIMARY), corner = 32f)
                text(0, 110f, top + 44f, 152f, letter, 104f, color = if (last) PRIMARY else BACKGROUND, lineHeight = 1.15f, sample = false)
                text(0, 306f, top + 42f, 660f, words.first, 58f, color = if (last) BACKGROUND else TEXT, align = TextAlign.START)
                text(0, 306f, top + 116f, 660f, words.second, 42f, heading = false, color = if (last) BACKGROUND else TEXT, align = TextAlign.START, weight = 500)
            }
        },
        post("big-number", "Big number", HEALTH, TemplatePalette.Clinic, TemplateFonts.Grotesque) {
            background = solid(SECONDARY)
            text(0, 80f, 90f, 920f, "1 in 4", 300f, color = ACCENT, align = TextAlign.START, lineHeight = 1f)
            for (i in 0..3) {
                rect(0, 90f + i * 170f, 470f, 120f, 120f, solid(if (i == 0) ACCENT else BACKGROUND, if (i == 0) 255 else 70), ellipse = true)
            }
            text(0, 80f, 670f, 900f, "Say what your number means in one line", 74f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.1f)
            text(0, 80f, 920f, 900f, "Source: where the number is from", 36f, heading = false, color = BACKGROUND, align = TextAlign.START)
        },
        post("meet-expert", "Meet the expert", HEALTH, TemplatePalette.Clinic, TemplateFonts.Care, tall = true) {
            rect(0, 540f, 0f, 540f, 1350f, solid(PRIMARY))
            photo(0, 430f, 150f, 560f, 780f, mask = MaskShape.ARCH)
            eyebrow(0, 70f, 170f, 340f, "MEET YOUR", PRIMARY)
            text(0, 70f, 226f, 350f, "Brain doctor", 92f, align = TextAlign.START, lineHeight = 1.05f)
            listOf("Headache", "Seizures", "Memory").forEachIndexed { i, w ->
                tick(0, 72f, 540f + i * 84f, 42f, PRIMARY)
                text(0, 136f, 526f + i * 84f, 280f, w, 42f, heading = false, align = TextAlign.START, weight = 500)
            }
            rect(0, 70f, 990f, 940f, 260f, solid(BACKGROUND), corner = 44f, shadow = softShadow(0x40))
            text(0, 120f, 1036f, 530f, "Dr. Your Name", 60f, align = TextAlign.START)
            text(0, 120f, 1124f, 520f, "Neurologist, City Clinic", 38f, heading = false, color = PRIMARY, align = TextAlign.START, weight = 500)
            pill(0, 664f, 1076f, "Book a visit", TEXT, ACCENT, size = 32f)
        },
    )

    private const val HEALTH = BuiltInTemplates.HEALTH
}
