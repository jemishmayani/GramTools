package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.ColorRole.ACCENT
import com.insula.gramtools.core.model.ColorRole.BACKGROUND
import com.insula.gramtools.core.model.ColorRole.PRIMARY
import com.insula.gramtools.core.model.ColorRole.SECONDARY
import com.insula.gramtools.core.model.ColorRole.TEXT
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.TextAlign

/** A ready-made design that ships with the app. [build] makes a fresh copy each time. */
class BuiltInTemplate(
    val id: String,
    val name: String,
    val category: String,
    val kind: ProjectKind,
    val width: Int,
    val height: Int,
    val slideCount: Int,
    private val draw: () -> Project,
) {
    fun build(): Project = draw()
}

/**
 * The built-in library: posts (square and 4:5), carousels and stories, made only from shapes,
 * gradients, text and photo spots, every color and font tagged with a brand role, so a Brand Kit
 * restyles any of them. Sample text and photo spots are placeholders to replace.
 */
object BuiltInTemplates {
    const val ID_PREFIX = "builtin-"

    val all: List<BuiltInTemplate> by lazy { posts() + carousels() + stories() + animated() + reels() }

    fun byId(id: String): BuiltInTemplate? = all.firstOrNull { it.id == id }

    fun isBuiltIn(id: String) = id.startsWith(ID_PREFIX)

    private fun template(
        slug: String, name: String, category: String, kind: ProjectKind, w: Int, h: Int, slides: Int,
        palette: TemplatePalette, fonts: TemplateFonts, body: TemplateKit.() -> Unit,
    ) = BuiltInTemplate(ID_PREFIX + slug, name, category, kind, w, h, slides) {
        TemplateKit(kind, w, h, slides, palette, fonts).apply(body).build(name)
    }

    private fun post(slug: String, name: String, category: String, palette: TemplatePalette, fonts: TemplateFonts, tall: Boolean = false, body: TemplateKit.() -> Unit) =
        template(slug, name, category, ProjectKind.POST, 1080, if (tall) 1350 else 1080, 1, palette, fonts, body)

    private fun carousel(slug: String, name: String, category: String, slides: Int, palette: TemplatePalette, fonts: TemplateFonts, body: TemplateKit.() -> Unit) =
        template(slug, name, category, ProjectKind.CAROUSEL, 1080, 1350, slides, palette, fonts, body)

    private fun story(slug: String, name: String, category: String, palette: TemplatePalette, fonts: TemplateFonts, body: TemplateKit.() -> Unit) =
        template(slug, name, category, ProjectKind.STORY, 1080, 1920, 1, palette, fonts, body)

    // region Posts

    private fun posts() = listOf(
        post("quote-bold", "Bold quote", "Quote", TemplatePalette.Sunset, TemplateFonts.Editorial) {
            background = gradient(PRIMARY, SECONDARY, 135f)
            text(0, 120f, 150f, 200f, "“", 260f, color = BACKGROUND, align = TextAlign.START)
            text(0, 120f, 380f, 840f, "Make it simple, but significant.", 92f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.1f)
            rect(0, 120f, 760f, 120f, 8f, solid(BACKGROUND))
            text(0, 120f, 800f, 840f, "— Your name", 40f, heading = false, color = BACKGROUND, align = TextAlign.START)
        },
        post("announcement", "Big news", "Announcement", TemplatePalette.Ocean, TemplateFonts.Modern) {
            rect(0, -200f, -260f, 760f, 760f, solid(PRIMARY), ellipse = true)
            rect(0, 760f, 760f, 520f, 520f, solid(SECONDARY, 200), ellipse = true)
            text(0, 140f, 300f, 800f, "NEW", 40f, heading = false, color = BACKGROUND, letterSpacing = 0.3f, box = TEXT, boxPadding = 22f)
            text(0, 90f, 420f, 900f, "Something big is coming", 104f, lineHeight = 1.05f)
            text(0, 190f, 720f, 700f, "Mark your calendar — details on Friday", 40f, heading = false)
        },
        post("photo-caption", "Photo + caption", "Personal", TemplatePalette.Sand, TemplateFonts.Elegant, tall = true) {
            photo(0, 60f, 60f, 960f, 920f, corner = 36f)
            text(0, 80f, 1030f, 920f, "Golden hour, again", 72f, align = TextAlign.START)
            text(0, 80f, 1140f, 920f, "A few favourite moments from this week", 38f, heading = false, color = SECONDARY, align = TextAlign.START)
        },
        post("tips-list", "Quick tips", "Tips", TemplatePalette.Forest, TemplateFonts.Friendly, tall = true) {
            rect(0, 0f, 0f, 1080f, 340f, solid(PRIMARY))
            text(0, 90f, 110f, 900f, "3 tips to grow faster", 80f, color = BACKGROUND, align = TextAlign.START)
            listOf("Post at the same time every day", "Reply to every comment in the first hour", "Save your best hooks in a swipe file").forEachIndexed { i, tip ->
                val top = 430f + i * 290f
                rect(0, 90f, top, 120f, 120f, solid(SECONDARY), ellipse = true)
                text(0, 90f, top + 26f, 120f, "${i + 1}", 56f, color = BACKGROUND, sample = false)
                text(0, 250f, top + 18f, 740f, tip, 44f, heading = false, align = TextAlign.START, lineHeight = 1.25f)
            }
        },
        post("product", "Product spotlight", "Product", TemplatePalette.Pastel, TemplateFonts.Clean) {
            background = gradient(BACKGROUND, ACCENT, 160f)
            rect(0, 190f, 120f, 700f, 700f, solid(PRIMARY, 60), ellipse = true)
            photo(0, 290f, 200f, 500f, 540f, corner = 40f, shadow = softShadow())
            text(0, 90f, 820f, 900f, "Meet the new classic", 70f)
            text(0, 340f, 930f, 400f, "Shop now", 38f, heading = false, color = BACKGROUND, box = PRIMARY, boxPadding = 26f)
        },
        post("event", "Event invite", "Event", TemplatePalette.Berry, TemplateFonts.Fashion, tall = true) {
            background = gradient(SECONDARY, PRIMARY, 90f)
            rect(0, 70f, 70f, 940f, 1210f, solid(BACKGROUND, 0), border = outline(ACCENT, 4f))
            text(0, 140f, 200f, 800f, "YOU'RE INVITED", 40f, heading = false, color = BACKGROUND, letterSpacing = 0.35f)
            text(0, 120f, 330f, 840f, "Summer Launch Party", 120f, color = BACKGROUND, lineHeight = 1.0f)
            rect(0, 490f, 740f, 100f, 4f, solid(ACCENT))
            text(0, 140f, 800f, 800f, "Saturday, 14 June · 7 PM", 48f, heading = false, color = BACKGROUND)
            text(0, 140f, 880f, 800f, "The Garden Rooftop", 40f, heading = false, color = BACKGROUND)
            text(0, 340f, 1080f, 400f, "RSVP", 38f, heading = false, color = TEXT, box = ACCENT, letterSpacing = 0.2f)
        },
        post("before-after", "Before / after", "Before/after", TemplatePalette.Mono, TemplateFonts.Poster) {
            photo(0, 0f, 0f, 540f, 1080f)
            photo(0, 540f, 0f, 540f, 1080f)
            rect(0, 536f, 0f, 8f, 1080f, solid(BACKGROUND))
            text(0, 60f, 60f, 260f, "BEFORE", 56f, color = BACKGROUND, box = TEXT, boxPadding = 20f, boxCorner = 8f)
            text(0, 760f, 60f, 260f, "AFTER", 56f, color = TEXT, box = ACCENT, boxPadding = 20f, boxCorner = 8f)
        },
        post("about-me", "About me", "Personal", TemplatePalette.Pastel, TemplateFonts.Friendly, tall = true) {
            rect(0, 0f, 0f, 1080f, 560f, solid(PRIMARY))
            photo(0, 340f, 300f, 400f, 400f, mask = MaskShape.ELLIPSE, border = outline(BACKGROUND, 14f))
            text(0, 90f, 760f, 900f, "Hi, I'm Alex", 84f)
            text(0, 140f, 880f, 800f, "Designer, coffee nerd and weekend hiker. Here's a little about me.", 40f, heading = false, lineHeight = 1.35f)
            text(0, 340f, 1130f, 400f, "Say hello", 36f, heading = false, color = BACKGROUND, box = SECONDARY)
        },
        post("sale", "Sale", "Product", TemplatePalette.Neon, TemplateFonts.Loud) {
            rect(0, -100f, 160f, 1280f, 240f, solid(PRIMARY), rotation = -8f)
            text(0, 0f, 200f, 1080f, "FLASH SALE", 150f, color = BACKGROUND, rotation = -8f)
            text(0, 90f, 470f, 900f, "50% OFF", 230f, color = PRIMARY)
            text(0, 140f, 780f, 800f, "Everything in store · this weekend only", 40f, heading = false)
            text(0, 340f, 900f, 400f, "Shop the sale", 38f, heading = false, color = BACKGROUND, box = SECONDARY)
        },
        post("minimal", "Minimal statement", "Other", TemplatePalette.Mono, TemplateFonts.Elegant) {
            rect(0, 490f, 300f, 100f, 6f, solid(ACCENT))
            text(0, 140f, 380f, 800f, "Less, but better.", 110f)
            text(0, 140f, 680f, 800f, "A note on doing fewer things well", 38f, heading = false, color = SECONDARY)
        },
        post("testimonial", "Testimonial", "Quote", TemplatePalette.Ocean, TemplateFonts.Clean, tall = true) {
            rect(0, 80f, 140f, 920f, 1000f, solid(BACKGROUND), corner = 48f, shadow = softShadow())
            background = solid(PRIMARY)
            text(0, 140f, 220f, 800f, "★★★★★", 64f, heading = false, color = PRIMARY, sample = false)
            text(0, 150f, 360f, 780f, "“The best decision we made this year. Our team saves hours every week.”", 56f, lineHeight = 1.25f)
            photo(0, 470f, 840f, 140f, 140f, mask = MaskShape.ELLIPSE)
            text(0, 190f, 1000f, 700f, "Jamie Rivera, Studio North", 36f, heading = false, color = SECONDARY)
        },
        post("this-or-that", "This or that", "Other", TemplatePalette.Berry, TemplateFonts.Modern) {
            rect(0, 0f, 0f, 540f, 1080f, solid(PRIMARY))
            rect(0, 540f, 0f, 540f, 1080f, solid(SECONDARY))
            text(0, 40f, 470f, 460f, "Coffee", 90f, color = BACKGROUND)
            text(0, 580f, 470f, 460f, "Tea", 90f, color = BACKGROUND)
            rect(0, 450f, 450f, 180f, 180f, solid(ACCENT), ellipse = true)
            text(0, 450f, 500f, 180f, "OR", 64f, color = TEXT, sample = false)
            text(0, 140f, 900f, 800f, "Comment your pick ↓", 40f, heading = false, color = BACKGROUND)
        },
    )

    // endregion

    // region Carousels

    /** A swipe hint arrow and page dots for carousel slides. */
    private fun TemplateKit.pageMarks(slide: Int, color: com.insula.gramtools.core.model.ColorRole) {
        val dots = slideCount
        val gap = 34f
        val start = (width - (dots - 1) * gap) / 2f - 7f
        for (i in 0 until dots) rect(slide, start + i * gap, height - 80f, 14f, 14f, solid(color, if (i == slide) 255 else 90), ellipse = true)
    }

    private fun TemplateKit.swipe(slide: Int, color: com.insula.gramtools.core.model.ColorRole) =
        text(slide, width - 340f, height - 170f, 280f, "Swipe →", 36f, heading = false, color = color, align = TextAlign.END, sample = false)

    private fun carousels() = listOf(
        carousel("steps", "Step-by-step guide", "Tips", 5, TemplatePalette.Ocean, TemplateFonts.Modern) {
            background = solid(BACKGROUND)
            rect(0, 0f, 0f, 1080f, 1350f, gradient(PRIMARY, SECONDARY, 150f))
            text(0, 100f, 420f, 880f, "How to plan a week of posts", 100f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.05f)
            text(0, 100f, 820f, 700f, "in 4 easy steps", 44f, heading = false, color = BACKGROUND, align = TextAlign.START)
            swipe(0, BACKGROUND)
            listOf("Pick three content pillars", "Batch your ideas", "Design in one sitting", "Schedule and relax").forEachIndexed { i, step ->
                val s = i + 1
                text(s, 100f, 160f, 400f, "0${i + 1}", 200f, color = PRIMARY, align = TextAlign.START, sample = false)
                text(s, 100f, 470f, 880f, step, 76f, align = TextAlign.START)
                text(s, 100f, 700f, 880f, "Explain this step in a sentence or two so it's easy to follow.", 42f, heading = false, color = SECONDARY, align = TextAlign.START, lineHeight = 1.35f)
                pageMarks(s, PRIMARY)
            }
        },
        carousel("listicle", "Top 5 list", "Tips", 7, TemplatePalette.Sunset, TemplateFonts.Poster) {
            text(0, 90f, 260f, 900f, "5 TOOLS I USE EVERY DAY", 150f, color = PRIMARY, align = TextAlign.START, lineHeight = 0.95f)
            text(0, 90f, 900f, 700f, "Save this for later", 44f, heading = false, align = TextAlign.START)
            swipe(0, PRIMARY)
            for (i in 1..5) {
                rect(i, 0f, 0f, 1080f, 620f, solid(if (i % 2 == 0) SECONDARY else PRIMARY))
                photo(i, 140f, 160f, 800f, 640f, corner = 32f, shadow = softShadow())
                text(i, 90f, 880f, 160f, "$i", 120f, color = PRIMARY, align = TextAlign.START, sample = false)
                text(i, 260f, 900f, 730f, "Tool name", 70f, align = TextAlign.START)
                text(i, 260f, 1000f, 730f, "Why it earns a spot on the list.", 38f, heading = false, align = TextAlign.START)
                pageMarks(i, PRIMARY)
            }
            rect(6, 0f, 0f, 1080f, 1350f, solid(PRIMARY))
            text(6, 90f, 480f, 900f, "WHICH ONE IS YOUR FAVOURITE?", 120f, color = BACKGROUND, lineHeight = 0.95f)
            text(6, 290f, 900f, 500f, "Follow for more", 40f, heading = false, color = TEXT, box = BACKGROUND)
        },
        carousel("myth-fact", "Myth vs fact", "Tips", 5, TemplatePalette.Mono, TemplateFonts.Tech) {
            text(0, 90f, 420f, 900f, "Myths about posting you should stop believing", 88f, align = TextAlign.START, lineHeight = 1.05f)
            rect(0, 90f, 330f, 120f, 10f, solid(ACCENT))
            swipe(0, TEXT)
            for (i in 1..3) {
                text(i, 90f, 140f, 320f, "MYTH", 40f, heading = false, color = TEXT, box = ACCENT, boxCorner = 10f, letterSpacing = 0.2f)
                text(i, 90f, 260f, 900f, "You need to post every single day.", 64f, align = TextAlign.START, color = SECONDARY)
                rect(i, 90f, 640f, 900f, 4f, solid(SECONDARY, 80))
                text(i, 90f, 720f, 320f, "FACT", 40f, heading = false, color = BACKGROUND, box = TEXT, boxCorner = 10f, letterSpacing = 0.2f)
                text(i, 90f, 840f, 900f, "Consistency beats frequency. Three great posts a week win.", 56f, align = TextAlign.START)
                pageMarks(i, TEXT)
            }
            rect(4, 0f, 0f, 1080f, 1350f, solid(TEXT))
            text(4, 90f, 520f, 900f, "Which myth surprised you?", 90f, color = BACKGROUND)
            text(4, 290f, 860f, 500f, "Tell me below", 40f, heading = false, color = TEXT, box = ACCENT)
        },
        carousel("features", "Product features", "Product", 4, TemplatePalette.Pastel, TemplateFonts.Clean) {
            background = gradient(BACKGROUND, ACCENT, 120f)
            photo(0, 190f, 160f, 700f, 760f, corner = 48f, shadow = softShadow())
            text(0, 90f, 1000f, 900f, "Why you'll love it", 84f)
            listOf("Lightweight", "Water resistant", "Lasts all day").forEachIndexed { i, f ->
                val s = i + 1
                rect(s, 90f, 160f, 900f, 1030f, solid(BACKGROUND), corner = 48f, shadow = softShadow(0x20))
                rect(s, 160f, 240f, 160f, 160f, solid(PRIMARY), corner = 40f)
                text(s, 160f, 270f, 160f, "${i + 1}", 80f, color = BACKGROUND, sample = false)
                text(s, 160f, 480f, 760f, f, 80f, align = TextAlign.START)
                text(s, 160f, 620f, 760f, "One or two lines on what this feature means for your customer.", 42f, heading = false, align = TextAlign.START, lineHeight = 1.35f)
                pageMarks(s, PRIMARY)
            }
        },
        carousel("case-study", "Case study", "Announcement", 5, TemplatePalette.Forest, TemplateFonts.Editorial) {
            rect(0, 0f, 0f, 1080f, 1350f, solid(PRIMARY))
            text(0, 90f, 200f, 600f, "CASE STUDY", 36f, heading = false, color = BACKGROUND, align = TextAlign.START, letterSpacing = 0.3f)
            text(0, 90f, 330f, 900f, "How a small bakery tripled its reach", 104f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.05f)
            swipe(0, BACKGROUND)
            listOf("The challenge", "What we did", "The result").forEachIndexed { i, h ->
                val s = i + 1
                text(s, 90f, 150f, 900f, h, 84f, align = TextAlign.START)
                rect(s, 90f, 280f, 120f, 8f, solid(SECONDARY))
                text(s, 90f, 360f, 900f, "Describe this part of the story in a short paragraph. Keep it specific and easy to skim on a phone.", 44f, heading = false, align = TextAlign.START, lineHeight = 1.4f)
                photo(s, 90f, 720f, 900f, 480f, corner = 24f)
                pageMarks(s, PRIMARY)
            }
            rect(4, 0f, 0f, 1080f, 1350f, solid(SECONDARY))
            text(4, 90f, 420f, 900f, "+212%", 220f, color = BACKGROUND)
            text(4, 140f, 720f, 800f, "more profile visits in 60 days", 48f, heading = false, color = BACKGROUND)
            text(4, 290f, 960f, 500f, "Work with us", 40f, heading = false, color = TEXT, box = BACKGROUND)
        },
        carousel("photo-dump", "Photo dump", "Personal", 4, TemplatePalette.Sand, TemplateFonts.Fashion) {
            photo(0, 90f, 120f, 900f, 900f, corner = 12f, border = outline(BACKGROUND, 24f, BorderPosition.INSIDE), shadow = softShadow(), rotation = -3f)
            text(0, 90f, 1100f, 900f, "September", 110f)
            photo(1, 60f, 80f, 960f, 1190f, corner = 24f)
            photo(2, 60f, 80f, 470f, 580f, corner = 24f)
            photo(2, 550f, 80f, 470f, 580f, corner = 24f)
            photo(2, 60f, 690f, 960f, 580f, corner = 24f)
            photo(3, 60f, 80f, 960f, 1000f, corner = 24f)
            text(3, 90f, 1140f, 900f, "Until next month ♡", 52f, heading = false)
        },
        carousel("checklist", "Checklist", "Tips", 3, TemplatePalette.Berry, TemplateFonts.Friendly) {
            background = gradient(BACKGROUND, ACCENT, 160f)
            text(0, 90f, 440f, 900f, "Launch day checklist", 110f, color = PRIMARY, lineHeight = 1.05f)
            text(0, 190f, 800f, 700f, "Save it for your next launch", 42f, heading = false)
            swipe(0, PRIMARY)
            listOf("Teaser posted", "Link in bio updated", "Stories scheduled", "Email sent", "Thank-you post ready").forEachIndexed { i, item ->
                val top = 180f + i * 200f
                rect(1, 110f, top, 90f, 90f, solid(BACKGROUND), corner = 22f, border = outline(PRIMARY, 6f))
                text(1, 116f, top + 12f, 80f, "✓", 56f, color = PRIMARY, sample = false)
                text(1, 240f, top + 14f, 760f, item, 52f, heading = false, align = TextAlign.START)
            }
            pageMarks(1, PRIMARY)
            rect(2, 0f, 0f, 1080f, 1350f, solid(PRIMARY))
            text(2, 90f, 480f, 900f, "You've got this!", 110f, color = BACKGROUND)
            text(2, 290f, 820f, 500f, "Share with a friend", 40f, heading = false, color = TEXT, box = ACCENT)
        },
        carousel("quote-series", "Quote series", "Quote", 4, TemplatePalette.Sunset, TemplateFonts.Elegant) {
            listOf("On starting", "On patience", "On doing the work", "On rest").forEachIndexed { s, topic ->
                val dark = s % 2 == 0
                rect(s, 0f, 0f, 1080f, 1350f, if (dark) solid(TEXT) else solid(BACKGROUND))
                text(s, 90f, 160f, 900f, topic.uppercase(), 36f, heading = false, color = if (dark) ACCENT else PRIMARY, letterSpacing = 0.3f)
                text(s, 120f, 420f, 840f, "“Start where you are. Use what you have. Do what you can.”", 78f, color = if (dark) BACKGROUND else TEXT, lineHeight = 1.2f)
                text(s, 140f, 1000f, 800f, "— Arthur Ashe", 40f, heading = false, color = if (dark) ACCENT else PRIMARY)
                pageMarks(s, if (dark) ACCENT else PRIMARY)
            }
        },
        carousel("schedule", "Weekly schedule", "Event", 3, TemplatePalette.Neon, TemplateFonts.Tech) {
            text(0, 90f, 420f, 900f, "THIS WEEK", 150f, color = PRIMARY)
            text(0, 190f, 650f, 700f, "Live sessions, drops and a giveaway", 44f, heading = false)
            swipe(0, SECONDARY)
            listOf("MON" to "Live Q&A", "WED" to "New drop", "FRI" to "Giveaway", "SUN" to "Recap").forEachIndexed { i, (day, what) ->
                val top = 170f + i * 260f
                rect(1, 90f, top, 900f, 210f, solid(SECONDARY, 40), corner = 28f, border = outline(SECONDARY, 3f))
                text(1, 140f, top + 64f, 220f, day, 64f, color = PRIMARY, align = TextAlign.START)
                text(1, 400f, top + 70f, 560f, what, 56f, heading = false, align = TextAlign.START)
            }
            pageMarks(1, PRIMARY)
            text(2, 90f, 480f, 900f, "Turn on notifications", 100f, color = PRIMARY)
            text(2, 290f, 860f, 500f, "So you don't miss it", 40f, heading = false, color = TEXT, box = ACCENT)
        },
        carousel("transformation", "Before / after story", "Before/after", 4, TemplatePalette.Ocean, TemplateFonts.Loud) {
            rect(0, 0f, 0f, 1080f, 1350f, solid(TEXT))
            text(0, 90f, 420f, 900f, "THE TRANSFORMATION", 140f, color = BACKGROUND, lineHeight = 0.95f)
            swipe(0, BACKGROUND)
            listOf("BEFORE", "DURING", "AFTER").forEachIndexed { i, label ->
                val s = i + 1
                photo(s, 0f, 0f, 1080f, 1350f)
                text(s, 60f, 70f, 360f, label, 64f, color = BACKGROUND, box = if (i == 2) PRIMARY else TEXT, boxPadding = 22f, boxCorner = 10f)
                text(s, 60f, 1120f, 960f, "A line about this stage", 48f, heading = false, color = BACKGROUND, box = TEXT, boxCorner = 16f, boxPadding = 22f)
            }
        },
    )

    // endregion

    // region Animated stories (Phase 6): story designs with motion added, ready to play

    private fun animated(): List<BuiltInTemplate> {
        val base = stories().associateBy { it.id.removePrefix(ID_PREFIX) }
        fun motion(slug: String, from: String, name: String, style: AnimationEdits.DesignStyle, extra: (Project) -> Project = { it }) =
            base.getValue(from).let { b ->
                BuiltInTemplate(ID_PREFIX + slug, name, ANIMATED, b.kind, b.width, b.height, b.slideCount) {
                    extra(AnimationEdits.animateDesign(style).apply(b.build()).copy(name = name))
                }
            }
        return listOf(
            motion("motion-announcement", "story-announcement", "Announcement in motion", AnimationEdits.DesignStyle.SNAPPY) { loopBiggestText(it, "pulse") },
            motion("motion-countdown", "story-countdown", "Countdown in motion", AnimationEdits.DesignStyle.BOUNCY) { loopBiggestText(it, "heartbeat") },
            motion("motion-quote", "story-quote", "Quote in motion", AnimationEdits.DesignStyle.EDITORIAL),
            motion("motion-new-post", "story-new-post", "New post in motion", AnimationEdits.DesignStyle.BOUNCY),
            motion("motion-product-drop", "story-product-drop", "Product drop in motion", AnimationEdits.DesignStyle.SNAPPY),
            motion("motion-question", "story-question", "Ask me in motion", AnimationEdits.DesignStyle.CALM) { loopBiggestText(it, "float") },
        )
    }

    // region Reels (Phase 7): video spots with motion, 10 s, ready for a clip and music

    /** The category Reel templates are listed under. */
    const val REEL = "Reel"

    private fun reel(slug: String, name: String, palette: TemplatePalette, fonts: TemplateFonts, style: AnimationEdits.DesignStyle, body: TemplateKit.() -> Unit) =
        BuiltInTemplate(ID_PREFIX + slug, name, REEL, ProjectKind.REEL, 1080, 1920, 1) {
            val base = TemplateKit(ProjectKind.REEL, 1080, 1920, 1, palette, fonts).apply(body).build(name)
            val moving = AnimationEdits.animateDesign(style).apply(base)
            moving.copy(timeline = moving.timeline.copy(durationMs = maxOf(moving.timeline.durationMs, REEL_LENGTH_MS)))
        }

    private const val REEL_LENGTH_MS = 10_000L

    private fun reels() = listOf(
        reel("reel-hook", "Hook + clip", TemplatePalette.Mono, TemplateFonts.Loud, AnimationEdits.DesignStyle.SNAPPY) {
            background = solid(TEXT)
            video(0, 0f, 0f, 1080f, 1920f)
            text(0, 90f, 260f, 900f, "Wait for it…", 96f, color = BACKGROUND, box = TEXT, boxPadding = 30f, boxCorner = 24f)
            text(0, 140f, 1600f, 800f, "Follow for part 2", 44f, heading = false, color = TEXT, box = BACKGROUND, boxPadding = 24f)
        },
        reel("reel-split", "Before / after", TemplatePalette.Ocean, TemplateFonts.Modern, AnimationEdits.DesignStyle.BOUNCY) {
            background = solid(BACKGROUND)
            video(0, 40f, 40f, 1000f, 900f, corner = 40f)
            video(0, 40f, 980f, 1000f, 900f, corner = 40f)
            text(0, 80f, 90f, 300f, "BEFORE", 40f, heading = false, color = BACKGROUND, box = TEXT, boxPadding = 20f)
            text(0, 80f, 1030f, 300f, "AFTER", 40f, heading = false, color = BACKGROUND, box = PRIMARY, boxPadding = 20f)
        },
        reel("reel-framed", "Framed clip", TemplatePalette.Sand, TemplateFonts.Editorial, AnimationEdits.DesignStyle.EDITORIAL) {
            background = gradient(BACKGROUND, ACCENT, 160f)
            text(0, 90f, 180f, 900f, "A day in the studio", 92f, color = TEXT, lineHeight = 1.05f)
            video(0, 140f, 520f, 800f, 1000f, corner = 48f)
            text(0, 140f, 1600f, 800f, "Save this for later", 40f, heading = false, color = PRIMARY)
        },
    )

    // endregion

    /** The category animated templates are listed under. */
    const val ANIMATED = "Animated"

    /** The largest text keeps moving gently once it has arrived. */
    private fun loopBiggestText(p: Project, preset: String): Project {
        val big = p.layers.filterIsInstance<com.insula.gramtools.core.model.TextNode>().maxByOrNull { it.style.size } ?: return p
        val loop = MotionCatalog.preset(preset)?.defaults ?: return p
        return AnimationEdits.set(listOf(big.id), MotionSlot.LOOP, loop.copy(strength = 0.6f)).apply(p)
    }

    // endregion

    // region Stories

    private fun stories() = listOf(
        story("story-announcement", "Announcement story", "Announcement", TemplatePalette.Sunset, TemplateFonts.Modern) {
            background = gradient(PRIMARY, SECONDARY, 160f)
            rect(0, 640f, -160f, 600f, 600f, solid(ACCENT, 90), ellipse = true)
            rect(0, -200f, 1500f, 620f, 620f, solid(SECONDARY, 120), ellipse = true)
            text(0, 340f, 640f, 400f, "IT'S HERE", 40f, heading = false, color = TEXT, box = BACKGROUND, letterSpacing = 0.2f)
            text(0, 90f, 760f, 900f, "Our new collection", 120f, color = BACKGROUND, lineHeight = 1.0f)
            text(0, 190f, 1100f, 700f, "Tap the link to shop first", 44f, heading = false, color = BACKGROUND)
        },
        story("story-question", "Ask me anything", "Personal", TemplatePalette.Pastel, TemplateFonts.Friendly) {
            background = gradient(PRIMARY, SECONDARY, 150f)
            photo(0, 390f, 420f, 300f, 300f, mask = MaskShape.ELLIPSE, border = outline(BACKGROUND, 12f))
            text(0, 90f, 790f, 900f, "Ask me anything", 110f, color = BACKGROUND)
            rect(0, 140f, 1050f, 800f, 300f, solid(BACKGROUND), corner = 40f, shadow = softShadow())
            text(0, 190f, 1160f, 700f, "Add the question sticker here", 38f, heading = false, color = SECONDARY)
        },
        story("story-countdown", "Countdown", "Event", TemplatePalette.Neon, TemplateFonts.Loud) {
            text(0, 90f, 360f, 900f, "LAUNCHING IN", 70f, heading = false, color = SECONDARY, letterSpacing = 0.25f)
            text(0, 40f, 520f, 1000f, "3 DAYS", 280f, color = PRIMARY)
            rect(0, 140f, 1000f, 800f, 260f, solid(SECONDARY, 30), corner = 40f, border = outline(SECONDARY, 4f))
            text(0, 190f, 1100f, 700f, "Add a countdown sticker", 38f, heading = false)
            text(0, 190f, 1500f, 700f, "Set a reminder ↓", 44f, heading = false, color = PRIMARY)
        },
        story("story-quote", "Quote story", "Quote", TemplatePalette.Forest, TemplateFonts.Editorial) {
            rect(0, 80f, 80f, 920f, 1760f, solid(BACKGROUND, 0), border = outline(PRIMARY, 4f))
            text(0, 140f, 520f, 200f, "“", 260f, color = SECONDARY, align = TextAlign.START, sample = false)
            text(0, 140f, 760f, 800f, "Nature does not hurry, yet everything is accomplished.", 88f, align = TextAlign.START, lineHeight = 1.15f)
            text(0, 140f, 1300f, 800f, "— Lao Tzu", 44f, heading = false, color = PRIMARY, align = TextAlign.START)
        },
        story("story-new-post", "New post alert", "Announcement", TemplatePalette.Berry, TemplateFonts.Clean) {
            background = gradient(SECONDARY, PRIMARY, 180f)
            text(0, 290f, 300f, 500f, "NEW POST", 44f, heading = false, color = TEXT, box = ACCENT, letterSpacing = 0.2f)
            photo(0, 170f, 460f, 740f, 925f, corner = 36f, border = outline(BACKGROUND, 16f), shadow = softShadow(0x50), rotation = 3f)
            text(0, 90f, 1520f, 900f, "Tap to see it →", 64f, color = BACKGROUND)
        },
        story("story-product-drop", "Product drop", "Product", TemplatePalette.Mono, TemplateFonts.Poster) {
            photo(0, 0f, 0f, 1080f, 1300f)
            rect(0, 0f, 1300f, 1080f, 620f, solid(TEXT))
            text(0, 90f, 1380f, 900f, "DROP 02", 160f, color = BACKGROUND, align = TextAlign.START)
            text(0, 90f, 1580f, 900f, "Limited run · Friday 6 PM", 44f, heading = false, color = BACKGROUND, align = TextAlign.START)
            text(0, 90f, 1720f, 360f, "SHOP", 40f, heading = false, color = TEXT, box = ACCENT, boxCorner = 8f, letterSpacing = 0.2f)
        },
        story("story-bts", "Behind the scenes", "Personal", TemplatePalette.Sand, TemplateFonts.Fashion) {
            photo(0, 110f, 220f, 860f, 1080f, corner = 8f, border = outline(BACKGROUND, 28f), shadow = softShadow(), rotation = -4f)
            text(0, 90f, 1420f, 900f, "Behind the scenes", 96f)
            text(0, 140f, 1600f, 800f, "A peek at how it all comes together", 42f, heading = false, color = SECONDARY)
        },
        story("story-this-or-that", "This or that story", "Other", TemplatePalette.Ocean, TemplateFonts.Modern) {
            text(0, 90f, 200f, 900f, "THIS OR THAT?", 96f, color = PRIMARY)
            photo(0, 90f, 420f, 900f, 620f, corner = 36f)
            photo(0, 90f, 1100f, 900f, 620f, corner = 36f)
            rect(0, 440f, 970f, 200f, 200f, solid(ACCENT), ellipse = true, shadow = softShadow())
            text(0, 440f, 1030f, 200f, "OR", 70f, sample = false)
        },
    )

    // endregion
}
