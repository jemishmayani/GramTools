package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.BuiltInTemplates.story
import com.insula.gramtools.core.model.ColorRole.ACCENT
import com.insula.gramtools.core.model.ColorRole.BACKGROUND
import com.insula.gramtools.core.model.ColorRole.PRIMARY
import com.insula.gramtools.core.model.ColorRole.SECONDARY
import com.insula.gramtools.core.model.ColorRole.TEXT
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.TextAlign

/** The built-in stories. Words stay out of the top and bottom 250, which Instagram covers. */
internal object TemplateStories {
    fun all(): List<BuiltInTemplate> = listOf(
        story("story-announcement", "Announcement story", "Announcement", TemplatePalette.Sunset, TemplateFonts.Modern) {
            background = gradient(PRIMARY, SECONDARY, 70f)
            rect(0, 480f, -180f, 860f, 860f, solid(ACCENT), ellipse = true)
            rect(0, -320f, 1400f, 820f, 820f, solid(ACCENT, 50), ellipse = true)
            photo(0, 560f, 270f, 430f, 430f, mask = MaskShape.ELLIPSE, border = outline(BACKGROUND, 14f))
            pill(0, 80f, 790f, "IT'S HERE", TEXT, BACKGROUND, size = 42f, letterSpacing = 0.14f)
            text(0, 80f, 940f, 920f, "Our new collection", 168f, color = BACKGROUND, align = TextAlign.START, lineHeight = 0.98f)
            text(0, 84f, 1490f, 720f, "Tap the link to shop first", 50f, heading = false, color = BACKGROUND, align = TextAlign.START, weight = 500)
            arrow(0, 850f, 1502f, 130f, ACCENT, 10f)
        },
        story("story-question", "Ask me anything", "Personal", TemplatePalette.Lilac, TemplateFonts.Friendly) {
            background = solid(PRIMARY)
            rect(0, -260f, -200f, 760f, 760f, solid(SECONDARY), ellipse = true)
            rect(0, 700f, 1320f, 760f, 760f, solid(ACCENT), ellipse = true)
            photo(0, 370f, 330f, 340f, 340f, mask = MaskShape.ELLIPSE, border = outline(ACCENT, 16f))
            text(0, 80f, 720f, 920f, "Ask me anything", 168f, color = BACKGROUND, lineHeight = 1.0f)
            rect(0, 130f, 1140f, 820f, 340f, solid(BACKGROUND), corner = 56f, shadow = softShadow(0x40))
            text(0, 190f, 1280f, 700f, "Put the question sticker here", 42f, heading = false)
        },
        story("story-countdown", "Countdown", "Event", TemplatePalette.Neon, TemplateFonts.Loud) {
            rect(0, -160f, 1360f, 1400f, 150f, solid(ACCENT), rotation = -7f)
            text(0, 90f, 310f, 900f, "LAUNCHING IN", 54f, heading = false, color = SECONDARY, letterSpacing = 0.2f, weight = 600)
            text(0, 90f, 400f, 900f, "3", 620f, color = PRIMARY, lineHeight = 1.02f)
            text(0, 90f, 1010f, 900f, "DAYS", 210f, lineHeight = 1.1f)
            text(0, 0f, 1390f, 1080f, "SET A REMINDER", 74f, rotation = -7f, letterSpacing = 0.04f)
            text(0, 190f, 1580f, 700f, "Put the countdown sticker here", 40f, heading = false, color = SECONDARY)
        },
        story("story-quote", "Quote story", "Quote", TemplatePalette.Forest, TemplateFonts.Editorial) {
            background = solid(ACCENT)
            rect(0, 60f, 60f, 960f, 1800f, solid(BACKGROUND), corner = 480f)
            text(0, 340f, 330f, 400f, "“", 420f, color = SECONDARY, lineHeight = 1f, sample = false)
            text(0, 140f, 640f, 800f, "Grow slowly. Trees do, and look at them.", 128f, color = PRIMARY, lineHeight = 1.08f)
            rect(0, 480f, 1330f, 120f, 6f, solid(SECONDARY))
            text(0, 190f, 1380f, 700f, "Your name", 48f, heading = false)
        },
        story("story-new-post", "New post alert", "Announcement", TemplatePalette.Berry, TemplateFonts.Clean) {
            background = gradient(SECONDARY, PRIMARY, 60f)
            rect(0, 150f, 490f, 780f, 950f, solid(ACCENT), corner = 48f, rotation = -7f)
            photo(0, 150f, 490f, 780f, 950f, corner = 48f, border = outline(BACKGROUND, 18f), shadow = softShadow(0x50), rotation = 3f)
            text(0, 90f, 270f, 900f, "New post", 130f, color = BACKGROUND, lineHeight = 1.1f)
            pill(0, 540f, 1520f, "Tap to see it", TEXT, ACCENT, size = 50f, center = true)
        },
        story("story-product-drop", "Product drop", "Product", TemplatePalette.Mono, TemplateFonts.Poster) {
            background = solid(TEXT)
            photo(0, 0f, 0f, 1080f, 1120f)
            rect(0, 760f, 980f, 240f, 240f, solid(ACCENT), ellipse = true)
            text(0, 760f, 1038f, 240f, "NEW", 110f, lineHeight = 1.1f)
            text(0, 80f, 1160f, 660f, "DROP 02", 250f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.0f)
            text(0, 86f, 1418f, 900f, "Limited run, Friday 6 PM", 50f, heading = false, color = BACKGROUND, align = TextAlign.START)
            pill(0, 84f, 1530f, "SHOP THE DROP", TEXT, ACCENT, size = 40f, corner = 16f, letterSpacing = 0.08f)
        },
        story("story-bts", "Behind the scenes", "Personal", TemplatePalette.Sand, TemplateFonts.Fashion) {
            background = solid(ACCENT)
            photo(0, 80f, 290f, 620f, 760f, border = outline(BACKGROUND, 26f), shadow = softShadow(), rotation = -5f)
            photo(0, 450f, 760f, 560f, 620f, border = outline(BACKGROUND, 26f), shadow = softShadow(), rotation = 4f)
            text(0, 80f, 1400f, 920f, "Behind the scenes", 124f, align = TextAlign.START, lineHeight = 0.98f)
        },
        story("story-this-or-that", "This or that story", "Other", TemplatePalette.Ocean, TemplateFonts.Modern) {
            rect(0, 0f, 0f, 1080f, 960f, solid(PRIMARY))
            rect(0, 0f, 960f, 1080f, 960f, solid(ACCENT))
            photo(0, 90f, 290f, 500f, 560f, corner = 48f)
            photo(0, 490f, 1070f, 500f, 560f, corner = 48f)
            text(0, 610f, 470f, 420f, "This", 130f, color = BACKGROUND)
            text(0, 50f, 1270f, 420f, "That", 130f)
            rect(0, 420f, 840f, 240f, 240f, solid(BACKGROUND), ellipse = true, shadow = softShadow(0x40))
            text(0, 420f, 904f, 240f, "OR", 96f, color = PRIMARY, sample = false)
        },
        story("story-tip", "Tip of the day", BuiltInTemplates.HEALTH, TemplatePalette.Clinic, TemplateFonts.Care) {
            background = solid(PRIMARY)
            rect(0, 560f, -260f, 860f, 860f, solid(ACCENT), ellipse = true)
            rect(0, 70f, 620f, 940f, 900f, solid(BACKGROUND), corner = 64f, shadow = softShadow(0x40))
            pill(0, 80f, 320f, "TIP OF THE DAY", BACKGROUND, SECONDARY, size = 42f, letterSpacing = 0.1f)
            text(0, 140f, 710f, 800f, "Look away from your screen every 20 minutes", 112f, align = TextAlign.START, lineHeight = 1.06f)
            wave(0, 144f, 1230f, 260f, PRIMARY, 12f)
            text(0, 140f, 1310f, 800f, "Pick something far off and count to twenty", 46f, heading = false, color = PRIMARY, align = TextAlign.START, lineHeight = 1.35f, weight = 500)
        },
        story("story-booking", "Booking open", BuiltInTemplates.HEALTH, TemplatePalette.Coral, TemplateFonts.Care) {
            background = solid(SECONDARY)
            photo(0, 0f, 0f, 1080f, 860f)
            rect(0, 0f, 780f, 1080f, 1140f, solid(SECONDARY), corner = 80f)
            text(0, 80f, 850f, 920f, "Bookings are open", 150f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.0f)
            listOf("Mon to Fri" to "10 AM to 1 PM", "Saturday" to "4 PM to 7 PM").forEachIndexed { i, (d, t) ->
                val top = 1236f + i * 110f
                rect(0, 80f, top - 22f, 920f, 3f, solid(ACCENT, 140))
                text(0, 80f, top, 440f, d, 48f, heading = false, color = ACCENT, align = TextAlign.START, weight = 600)
                text(0, 520f, top, 480f, t, 48f, heading = false, color = BACKGROUND, align = TextAlign.END, weight = 500)
            }
            pill(0, 80f, 1500f, "Tap to book a visit", TEXT, ACCENT, size = 48f)
        },
        story("story-poll", "Photo poll", "Other", TemplatePalette.Pastel, TemplateFonts.Clean) {
            background = solid(TEXT)
            photo(0, 0f, 0f, 1080f, 1920f)
            shade(0, 900f, 1020f)
            text(0, 80f, 1110f, 920f, "Keep it or change it?", 140f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.0f)
            rect(0, 80f, 1450f, 450f, 170f, solid(PRIMARY), corner = 48f)
            rect(0, 550f, 1450f, 450f, 170f, solid(ACCENT), corner = 48f)
            text(0, 80f, 1500f, 450f, "Keep", 60f, color = BACKGROUND)
            text(0, 550f, 1500f, 450f, "Change", 60f)
        },
        story("story-ticket", "Event ticket", "Event", TemplatePalette.Midnight, TemplateFonts.Grotesque) {
            background = solid(ACCENT)
            rect(0, 90f, 280f, 900f, 1340f, solid(BACKGROUND), corner = 64f, shadow = softShadow(0x50))
            photo(0, 130f, 320f, 820f, 560f, corner = 40f)
            text(0, 150f, 930f, 780f, "Open mic night", 132f, color = PRIMARY, align = TextAlign.START, lineHeight = 0.98f)
            rect(0, 44f, 1246f, 92f, 92f, solid(ACCENT), ellipse = true)
            rect(0, 944f, 1246f, 92f, 92f, solid(ACCENT), ellipse = true)
            for (i in 0..14) rect(0, 160f + i * 52f, 1289f, 28f, 6f, solid(SECONDARY, 150), corner = 3f)
            listOf("DATE" to "Fri, 9 May", "DOORS" to "7 PM", "ENTRY" to "Free").forEachIndexed { i, (k, v) ->
                val x = listOf(150f, 480f, 730f)[i]
                text(0, x, 1370f, 240f, k, 32f, heading = false, color = SECONDARY, align = TextAlign.START, letterSpacing = 0.12f, weight = 600)
                text(0, x, 1426f, if (i == 0) 320f else 220f, v, 56f, align = TextAlign.START)
            }
        },
    )
}
