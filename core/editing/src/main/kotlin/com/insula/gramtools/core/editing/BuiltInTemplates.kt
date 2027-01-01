package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.ColorRole.ACCENT
import com.insula.gramtools.core.model.ColorRole.BACKGROUND
import com.insula.gramtools.core.model.ColorRole.PRIMARY
import com.insula.gramtools.core.model.ColorRole.SECONDARY
import com.insula.gramtools.core.model.ColorRole.TEXT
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
 * gradients, drawn lines, text and photo spots, every color and font tagged with a brand role, so a Brand Kit
 * restyles any of them. Sample text and photo spots are placeholders to replace.
 */
object BuiltInTemplates {
    const val ID_PREFIX = "builtin-"

    /** The category for health education designs. */
    const val HEALTH = "Health"

    val all: List<BuiltInTemplate> by lazy { TemplatePosts.all() + TemplateCarousels.all() + TemplateStories.all() + animated() + reels() }

    fun byId(id: String): BuiltInTemplate? = all.firstOrNull { it.id == id }

    fun isBuiltIn(id: String) = id.startsWith(ID_PREFIX)

    private fun template(
        slug: String, name: String, category: String, kind: ProjectKind, w: Int, h: Int, slides: Int,
        palette: TemplatePalette, fonts: TemplateFonts, body: TemplateKit.() -> Unit,
    ) = BuiltInTemplate(ID_PREFIX + slug, name, category, kind, w, h, slides) {
        TemplateKit(kind, w, h, slides, palette, fonts).apply(body).build(name)
    }

    internal fun post(slug: String, name: String, category: String, palette: TemplatePalette, fonts: TemplateFonts, tall: Boolean = false, body: TemplateKit.() -> Unit) =
        template(slug, name, category, ProjectKind.POST, 1080, if (tall) 1350 else 1080, 1, palette, fonts, body)

    internal fun carousel(slug: String, name: String, category: String, slides: Int, palette: TemplatePalette, fonts: TemplateFonts, body: TemplateKit.() -> Unit) =
        template(slug, name, category, ProjectKind.CAROUSEL, 1080, 1350, slides, palette, fonts, body)

    internal fun story(slug: String, name: String, category: String, palette: TemplatePalette, fonts: TemplateFonts, body: TemplateKit.() -> Unit) =
        template(slug, name, category, ProjectKind.STORY, 1080, 1920, 1, palette, fonts, body)

    // region Animated stories (Phase 6): story designs with motion added, ready to play

    private fun animated(): List<BuiltInTemplate> {
        val base = TemplateStories.all().associateBy { it.id.removePrefix(ID_PREFIX) }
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
            motion("motion-tip", "story-tip", "Tip of the day in motion", AnimationEdits.DesignStyle.BOUNCY),
            motion("motion-booking", "story-booking", "Booking open in motion", AnimationEdits.DesignStyle.CALM),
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

    // Words stay clear of what Instagram draws over a Reel: the top 250, the bottom 400, 120 on the right.
    private fun reels() = listOf(
        reel("reel-hook", "Hook + clip", TemplatePalette.Mono, TemplateFonts.Loud, AnimationEdits.DesignStyle.SNAPPY) {
            background = solid(TEXT)
            video(0, 0f, 0f, 1080f, 1920f)
            text(0, 130f, 330f, 760f, "Wait for it", 130f, color = BACKGROUND, box = TEXT, boxPadding = 34f, boxCorner = 28f, lineHeight = 1.1f)
            pill(0, 510f, 1370f, "Follow for part 2", TEXT, BACKGROUND, size = 42f, center = true)
        },
        reel("reel-split", "Before / after", TemplatePalette.Ocean, TemplateFonts.Modern, AnimationEdits.DesignStyle.BOUNCY) {
            background = solid(TEXT)
            video(0, 0f, 0f, 1080f, 954f)
            video(0, 0f, 966f, 1080f, 954f)
            pill(0, 80f, 820f, "BEFORE", TEXT, BACKGROUND, size = 42f, letterSpacing = 0.12f)
            pill(0, 80f, 1000f, "AFTER", BACKGROUND, PRIMARY, size = 42f, letterSpacing = 0.12f)
        },
        reel("reel-framed", "Framed clip", TemplatePalette.Sand, TemplateFonts.Editorial, AnimationEdits.DesignStyle.EDITORIAL) {
            background = gradient(BACKGROUND, ACCENT, 90f)
            text(0, 90f, 270f, 840f, "A day in the studio", 104f, lineHeight = 1.05f, align = TextAlign.START)
            video(0, 90f, 560f, 840f, 860f, corner = 48f)
            text(0, 90f, 1450f, 840f, "Save this for later", 42f, heading = false, color = PRIMARY, align = TextAlign.START)
        },
        reel("reel-top-three", "Top three", TemplatePalette.Midnight, TemplateFonts.Grotesque, AnimationEdits.DesignStyle.SNAPPY) {
            video(0, 0f, 0f, 1080f, 800f)
            text(0, 90f, 850f, 840f, "3 things I wish I knew sooner", 92f, color = PRIMARY, align = TextAlign.START, lineHeight = 1.05f)
            listOf("Start before it's perfect", "Keep what works", "Ask for help early").forEachIndexed { i, line ->
                val top = 1100f + i * 130f
                rect(0, 90f, top, 92f, 92f, solid(ACCENT), corner = 28f)
                text(0, 90f, top + 15f, 92f, "${i + 1}", 52f, sample = false)
                text(0, 220f, top + 19f, 710f, line, 46f, heading = false, align = TextAlign.START, weight = 600)
            }
        },
        reel("reel-explain", "Explain it", TemplatePalette.Clinic, TemplateFonts.Care, AnimationEdits.DesignStyle.CALM) {
            background = solid(SECONDARY)
            video(0, 0f, 0f, 1080f, 1920f)
            rect(0, 60f, 1050f, 880f, 450f, solid(BACKGROUND), corner = 44f, shadow = softShadow(0x50))
            pill(0, 110f, 1098f, "MYTH OR FACT?", BACKGROUND, PRIMARY, size = 32f, letterSpacing = 0.1f, padding = 18f)
            text(0, 110f, 1200f, 780f, "You need eight glasses of water a day", 68f, align = TextAlign.START, lineHeight = 1.12f)
            text(0, 110f, 1400f, 780f, "Watch to the end for the answer", 38f, heading = false, color = PRIMARY, align = TextAlign.START, weight = 600)
        },
        reel("reel-title", "Big title", TemplatePalette.Coral, TemplateFonts.Magazine, AnimationEdits.DesignStyle.EDITORIAL) {
            background = solid(TEXT)
            video(0, 0f, 0f, 1080f, 1920f)
            shade(0, 860f, 1060f)
            pill(0, 90f, 1010f, "Episode 1", TEXT, ACCENT, size = 36f, padding = 20f)
            text(0, 90f, 1120f, 840f, "The quiet hour before sunrise", 112f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.02f)
            text(0, 90f, 1400f, 840f, "A short film about mornings", 42f, heading = false, color = BACKGROUND, align = TextAlign.START)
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
}
