package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.BuiltInTemplates.carousel
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.ColorRole.ACCENT
import com.insula.gramtools.core.model.ColorRole.BACKGROUND
import com.insula.gramtools.core.model.ColorRole.PRIMARY
import com.insula.gramtools.core.model.ColorRole.SECONDARY
import com.insula.gramtools.core.model.ColorRole.TEXT
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.TextAlign
import com.insula.gramtools.core.model.Vec2

/** The built-in carousels (4:5). Several run shapes or photos across the swipe, so slides feel joined. */
internal object TemplateCarousels {
    fun all(): List<BuiltInTemplate> = teaching() + health() + showing()

    private const val W = 1080f
    private const val H = 1350f

    /** Which page this is, as a row of bars along the bottom. */
    private fun TemplateKit.pages(slide: Int, color: ColorRole) {
        val gap = 12f
        val w = 44f
        val start = 90f
        for (i in 0 until slideCount) rect(slide, start + i * (w + gap), height - 92f, w, 10f, solid(color, if (i == slide) 255 else 70), corner = 5f)
    }

    /** "Swipe" with a drawn arrow, bottom right of a cover. */
    private fun TemplateKit.swipe(slide: Int, color: ColorRole) {
        text(slide, 690f, height - 134f, 180f, "Swipe", 40f, heading = false, color = color, align = TextAlign.END, sample = false, weight = 600)
        arrow(slide, 892f, height - 127f, 98f, color, 8f)
    }

    /** The whole slide in one color. */
    private fun TemplateKit.fill(slide: Int, color: ColorRole) = rect(slide, 0f, 0f, W, H, solid(color))

    private fun teaching() = listOf(
        carousel("steps", "Step-by-step guide", "Tips", 6, TemplatePalette.Ocean, TemplateFonts.Modern) {
            fill(0, PRIMARY)
            fill(5, PRIMARY)
            // A ribbon that flows from the cover through every step.
            rect(0, 430f, 900f, 640f, 640f, solid(SECONDARY), ellipse = true)
            rect(0, 760f, -160f, 480f, 480f, solid(ACCENT), ellipse = true)
            eyebrow(0, 90f, 330f, 600f, "4 EASY STEPS", BACKGROUND)
            text(0, 90f, 400f, 900f, "How to plan a week of posts", 136f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.0f)
            swipe(0, BACKGROUND)
            listOf(
                "Pick three topics" to "Choose what you want to be known for, then stay with it.",
                "Batch your ideas" to "Set a timer for twenty minutes and write every idea down.",
                "Design them all" to "Use one layout for the whole week. It saves hours.",
                "Schedule and rest" to "Queue the posts, then close the app until tomorrow.",
            ).forEachIndexed { i, (step, how) ->
                val s = i + 1
                rect(s, 640f, -210f, 640f, 640f, solid(if (i % 2 == 0) ACCENT else PRIMARY), ellipse = true)
                text(s, 740f, 50f, 270f, "${i + 1}", 250f, color = if (i % 2 == 0) TEXT else BACKGROUND, lineHeight = 1.05f, sample = false)
                text(s, 90f, 560f, 900f, step, 112f, align = TextAlign.START, lineHeight = 1.02f)
                rect(s, 90f, 850f, 110f, 10f, solid(PRIMARY), corner = 5f)
                text(s, 90f, 900f, 860f, how, 50f, heading = false, align = TextAlign.START, lineHeight = 1.4f)
                pages(s, PRIMARY)
            }
            rect(5, 30f, 900f, 660f, 660f, solid(SECONDARY), ellipse = true)
            rect(5, 780f, -120f, 440f, 440f, solid(ACCENT), ellipse = true)
            text(5, 90f, 400f, 900f, "Which step will you try first?", 118f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.03f)
            pill(5, 90f, 840f, "Save this for Sunday", TEXT, ACCENT, size = 44f)
        },
        carousel("listicle", "Top 5 list", "Tips", 7, TemplatePalette.Sunset, TemplateFonts.Poster) {
            fill(0, ACCENT)
            photo(0, 480f, 620f, 520f, 600f, corner = 260f, border = outline(BACKGROUND, 16f))
            text(0, 80f, 90f, 920f, "5 TOOLS I USE EVERY DAY", 250f, color = PRIMARY, align = TextAlign.START, lineHeight = 0.88f)
            text(0, 86f, 980f, 360f, "And why each one stays", 46f, heading = false, align = TextAlign.START, lineHeight = 1.3f, weight = 500)
            arrow(0, 90f, 1190f, 150f, PRIMARY, 10f)
            listOf(
                "A PAPER NOTEBOOK" to "Ideas land faster without a screen.", "A PLAIN TIMER" to "Twenty-five minutes, then a real break.",
                "ONE GOOD LAMP" to "Soft light makes every photo easier.", "A SHARED CALENDAR" to "If it isn't on there, it isn't happening.",
                "A LONG WALK" to "The tool I skip most and need most.",
            ).forEachIndexed { i, (tool, why) ->
                val s = i + 1
                if (i % 2 == 1) fill(s, PRIMARY)
                val ink = if (i % 2 == 1) BACKGROUND else TEXT
                photo(s, 90f, 90f, 900f, 660f, corner = 44f)
                rect(s, 90f, 650f, 220f, 220f, solid(ACCENT), ellipse = true, border = outline(if (i % 2 == 1) PRIMARY else BACKGROUND, 14f))
                text(s, 90f, 675f, 220f, "${i + 1}", 160f, sample = false, lineHeight = 1.1f)
                text(s, 90f, 910f, 900f, tool, 140f, color = if (i % 2 == 1) BACKGROUND else PRIMARY, align = TextAlign.START, lineHeight = 0.95f)
                text(s, 90f, 1070f, 900f, why, 46f, heading = false, color = ink, align = TextAlign.START, lineHeight = 1.35f)
                pages(s, if (i % 2 == 1) BACKGROUND else PRIMARY)
            }
            fill(6, ACCENT)
            text(6, 80f, 330f, 920f, "WHICH ONE WOULD YOU KEEP?", 230f, color = PRIMARY, align = TextAlign.START, lineHeight = 0.9f)
            pill(6, 86f, 1010f, "Tell me in the comments", BACKGROUND, PRIMARY, size = 46f)
        },
        carousel("myth-fact", "Myth vs fact", "Tips", 5, TemplatePalette.Mono, TemplateFonts.Tech) {
            fill(0, TEXT)
            text(0, 90f, 230f, 900f, "3 myths", 220f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1f)
            stroke(0, 90f, 350f, 800f, 30f, ACCENT, 14f, listOf(Vec2(0f, 0.9f), Vec2(1f, 0.1f)))
            text(0, 90f, 530f, 900f, "about posting you can stop believing", 96f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.06f)
            swipe(0, BACKGROUND)
            listOf(
                "You need to post every single day" to "Three good posts a week beat seven rushed ones.",
                "Hashtags do all the work" to "A clear first line does far more than thirty tags.",
                "Only perfect photos do well" to "A real moment often beats a polished one.",
            ).forEachIndexed { i, (myth, fact) ->
                val s = i + 1
                rect(s, 0f, 0f, W, 610f, solid(ACCENT))
                cross(s, 92f, 112f, 62f, TEXT)
                text(s, 184f, 112f, 500f, "MYTH", 46f, heading = false, align = TextAlign.START, letterSpacing = 0.18f, weight = 700, sample = false)
                text(s, 90f, 230f, 900f, myth, 82f, align = TextAlign.START, lineHeight = 1.1f)
                tick(s, 90f, 712f, 72f, TEXT)
                text(s, 184f, 708f, 500f, "FACT", 46f, heading = false, align = TextAlign.START, letterSpacing = 0.18f, weight = 700, sample = false)
                text(s, 90f, 826f, 900f, fact, 82f, align = TextAlign.START, lineHeight = 1.1f)
                pages(s, TEXT)
            }
            fill(4, TEXT)
            text(4, 90f, 410f, 900f, "Which one surprised you?", 140f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.03f)
            pill(4, 90f, 920f, "Send this to a friend", TEXT, BACKGROUND, size = 44f)
        },
        carousel("checklist", "Checklist", "Tips", 3, TemplatePalette.Berry, TemplateFonts.Friendly) {
            fill(0, PRIMARY)
            rect(0, 620f, 760f, 760f, 760f, solid(ACCENT), corner = 90f, rotation = 12f)
            tick(0, 720f, 900f, 260f, PRIMARY)
            text(0, 90f, 200f, 900f, "Launch day checklist", 150f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.02f)
            text(0, 90f, 560f, 760f, "Five things before you press Post", 48f, heading = false, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.35f)
            fill(1, BACKGROUND)
            listOf("Teaser posted", "Link in bio updated", "Stories scheduled", "Email sent", "Thank-you post ready").forEachIndexed { i, item ->
                val top = 110f + i * 222f
                rect(1, 90f, top, 900f, 190f, if (i % 2 == 0) solid(ACCENT, 120) else solid(ACCENT, 50), corner = 44f)
                rect(1, 130f, top + 47f, 96f, 96f, solid(PRIMARY), corner = 30f)
                tick(1, 153f, top + 77f, 50f, BACKGROUND)
                text(1, 266f, top + 60f, 690f, item, 54f, heading = false, align = TextAlign.START, weight = 500)
            }
            pages(1, PRIMARY)
            fill(2, SECONDARY)
            rect(2, 560f, -200f, 760f, 760f, solid(ACCENT), ellipse = true)
            text(2, 90f, 640f, 900f, "You've got this!", 170f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.02f)
            pill(2, 90f, 1080f, "Save it for next time", TEXT, ACCENT, size = 44f)
        },
        carousel("quote-series", "Quote series", "Quote", 4, TemplatePalette.Sunset, TemplateFonts.Elegant) {
            listOf(
                "ON STARTING" to "Begin badly. You can fix a bad page.", "ON PATIENCE" to "Slow is still moving.",
                "ON THE WORK" to "Do the small thing well, again and again.", "ON REST" to "A field left alone comes back richer.",
            ).forEachIndexed { s, (topic, words) ->
                val back = listOf(TEXT, BACKGROUND, PRIMARY, ACCENT)[s]
                val light = s == 0 || s == 2
                fill(s, back)
                text(s, 80f, 170f, 300f, "“", 340f, color = if (light) ACCENT else PRIMARY, align = TextAlign.START, lineHeight = 1f, sample = false)
                text(s, 90f, 420f, 900f, words, 136f, color = if (light) BACKGROUND else TEXT, align = TextAlign.START, lineHeight = 1.05f)
                eyebrow(s, 90f, 1110f, 860f, topic, if (light) BACKGROUND else TEXT)
                pages(s, if (light) ACCENT else PRIMARY)
            }
        },
    )

    private fun health() = listOf(
        carousel("health-explainer", "Health explainer", HEALTH, 6, TemplatePalette.Clinic, TemplateFonts.Care) {
            fill(0, SECONDARY)
            rect(0, 380f, -230f, 690f, 690f, solid(PRIMARY), ellipse = true)
            photo(0, 560f, 90f, 440f, 440f, mask = MaskShape.ELLIPSE, border = outline(ACCENT, 14f))
            pill(0, 90f, 560f, "EXPLAINED SIMPLY", TEXT, ACCENT, size = 36f, letterSpacing = 0.1f, padding = 22f)
            text(0, 90f, 690f, 900f, "What is a migraine?", 148f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.0f)
            swipe(0, BACKGROUND)

            eyebrow(1, 90f, 150f, 900f, "THE SHORT ANSWER", PRIMARY)
            text(1, 90f, 220f, 900f, "More than a bad headache", 116f, align = TextAlign.START, lineHeight = 1.04f)
            text(1, 90f, 530f, 880f, "Migraine is a condition of the brain and nerves. The pain is one part of it, and it can last from hours to days.", 50f, heading = false, align = TextAlign.START, lineHeight = 1.45f)
            rect(1, 90f, 900f, 900f, 250f, solid(ACCENT), corner = 44f)
            text(1, 140f, 950f, 800f, "It is common, it is real, and it can be treated.", 54f, heading = false, align = TextAlign.START, lineHeight = 1.3f, weight = 600)
            pages(1, PRIMARY)

            eyebrow(2, 90f, 150f, 900f, "WHAT IT CAN FEEL LIKE", PRIMARY)
            text(2, 90f, 220f, 900f, "Common signs", 116f, align = TextAlign.START, lineHeight = 1.04f)
            listOf("Throbbing pain", "Feeling sick", "Light hurts", "Noise hurts").forEachIndexed { i, sign ->
                val x = 90f + (i % 2) * 462f
                val y = 430f + (i / 2) * 390f
                rect(2, x, y, 438f, 360f, solid(if (i == 0 || i == 3) PRIMARY else SECONDARY), corner = 44f)
                rect(2, x + 44f, y + 44f, 92f, 92f, solid(ACCENT), ellipse = true)
                text(2, x + 44f, y + 60f, 92f, "${i + 1}", 48f, sample = false)
                text(2, x + 44f, y + 182f, 360f, sign, 54f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.15f)
            }
            pages(2, PRIMARY)

            eyebrow(3, 90f, 150f, 900f, "WHAT CAN SET IT OFF", PRIMARY)
            text(3, 90f, 220f, 900f, "Triggers", 116f, align = TextAlign.START, lineHeight = 1.04f)
            listOf("Too little or too much sleep", "Skipping meals", "Stress, or the let-down after it", "Hormone changes", "Bright or flickering light").forEachIndexed { i, t ->
                val y = 450f + i * 142f
                tick(3, 92f, y + 12f, 50f, PRIMARY)
                text(3, 182f, y, 800f, t, 52f, heading = false, align = TextAlign.START, weight = 500)
                if (i < 4) rect(3, 182f, y + 98f, 808f, 3f, solid(ACCENT))
            }
            pages(3, PRIMARY)

            fill(4, PRIMARY)
            eyebrow(4, 90f, 150f, 900f, "DON'T WAIT", BACKGROUND)
            text(4, 90f, 220f, 900f, "Get help right away if", 116f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.04f)
            listOf("It is sudden and the worst of your life", "You have weakness, confusion or trouble speaking", "It comes with fever and a stiff neck").forEachIndexed { i, t ->
                rect(4, 90f, 540f + i * 212f, 900f, 188f, solid(BACKGROUND), corner = 40f)
                text(4, 140f, (if (i == 1) 574f else 604f) + i * 212f, 800f, t, 46f, heading = false, align = TextAlign.START, lineHeight = 1.3f, weight = 600)
            }
            pages(4, ACCENT)

            fill(5, SECONDARY)
            photo(5, 90f, 130f, 300f, 300f, mask = MaskShape.ELLIPSE, border = outline(ACCENT, 12f))
            text(5, 90f, 510f, 900f, "Questions? Ask below", 132f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.02f)
            text(5, 90f, 840f, 860f, "This is general information. It doesn't replace advice from your own doctor.", 44f, heading = false, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.4f)
            pill(5, 90f, 1080f, "Share with someone", TEXT, ACCENT, size = 44f)
        },
        carousel("first-aid", "Do and don't", HEALTH, 5, TemplatePalette.Coral, TemplateFonts.Care) {
            fill(0, PRIMARY)
            rect(0, 720f, 840f, 620f, 620f, solid(ACCENT), ellipse = true)
            eyebrow(0, 90f, 250f, 900f, "FIRST AID", BACKGROUND)
            text(0, 90f, 320f, 900f, "Someone is having a seizure", 136f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.02f)
            text(0, 90f, 800f, 620f, "What helps, and what to leave alone", 50f, heading = false, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.35f)
            arrow(0, 90f, 1180f, 150f, ACCENT, 10f)

            fill(1, BACKGROUND)
            rect(1, 0f, 0f, W, 330f, solid(SECONDARY))
            tick(1, 92f, 138f, 110f, ACCENT)
            text(1, 240f, 106f, 700f, "Do", 130f, color = BACKGROUND, align = TextAlign.START)
            listOf("Time it from the start", "Move hard things away", "Cushion their head", "Roll them on their side after").forEachIndexed { i, t ->
                rect(1, 90f, 400f + i * 200f, 900f, 172f, solid(ACCENT), corner = 40f)
                text(1, 140f, 456f + i * 200f, 800f, t, 52f, heading = false, align = TextAlign.START, weight = 600)
            }
            pages(1, SECONDARY)

            rect(2, 0f, 0f, W, 330f, solid(PRIMARY))
            cross(2, 100f, 120f, 94f, ACCENT)
            text(2, 240f, 106f, 700f, "Don't", 130f, color = BACKGROUND, align = TextAlign.START)
            listOf("Put anything in their mouth", "Hold them down", "Give food or water", "Leave them alone").forEachIndexed { i, t ->
                rect(2, 90f, 400f + i * 200f, 900f, 172f, solid(ACCENT), corner = 40f)
                text(2, 140f, 456f + i * 200f, 800f, t, 52f, heading = false, align = TextAlign.START, weight = 600)
            }
            pages(2, PRIMARY)

            fill(3, SECONDARY)
            eyebrow(3, 90f, 150f, 900f, "CALL AN AMBULANCE IF", ACCENT)
            text(3, 90f, 220f, 900f, "5 minutes", 190f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1f)
            text(3, 90f, 450f, 880f, "have passed and it hasn't stopped", 62f, heading = false, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.25f, weight = 500)
            listOf("It is their first one", "Another one follows", "They are hurt, pregnant or in water").forEachIndexed { i, t ->
                rect(3, 90f, 700f + i * 160f, 900f, 3f, solid(ACCENT))
                text(3, 90f, 742f + i * 160f, 900f, t, 50f, heading = false, color = BACKGROUND, align = TextAlign.START, weight = 500)
            }
            pages(3, ACCENT)

            fill(4, ACCENT)
            text(4, 90f, 280f, 900f, "Save this. You may need it one day.", 132f, align = TextAlign.START, lineHeight = 1.04f)
            pill(4, 90f, 900f, "Follow for more", BACKGROUND, PRIMARY, size = 46f)
            text(4, 90f, 1170f, 900f, "General information, not personal advice", 36f, heading = false, align = TextAlign.START)
        },
    )

    private fun showing() = listOf(
        carousel("features", "Product features", "Product", 5, TemplatePalette.Pastel, TemplateFonts.Clean) {
            background = solid(ACCENT)
            rect(0, 130f, 90f, 820f, 820f, solid(PRIMARY), ellipse = true)
            photo(0, 240f, 130f, 600f, 740f, corner = 60f, shadow = softShadow(0x40))
            text(0, 60f, 985f, 960f, "Why you'll love it", 112f, lineHeight = 1.02f)
            listOf(
                "Lightweight" to "Carry it all day and forget it's there.", "Water resistant" to "Rain, spills and kitchen sinks are fine.",
                "Lasts all week" to "One charge on Sunday takes you to Friday.",
            ).forEachIndexed { i, (f, why) ->
                val s = i + 1
                val color = if (i == 1) SECONDARY else PRIMARY
                rect(s, 60f, 60f, 960f, 1160f, solid(BACKGROUND), corner = 60f)
                photo(s, 110f, 110f, 860f, 560f, corner = 40f)
                rect(s, 110f, 750f, 96f, 96f, solid(color), corner = 30f)
                tick(s, 133f, 780f, 50f, BACKGROUND)
                text(s, 110f, 880f, 860f, f, 112f, color = color, align = TextAlign.START, lineHeight = 1.05f)
                text(s, 110f, 1020f, 820f, why, 48f, heading = false, align = TextAlign.START, lineHeight = 1.35f)
                pages(s, PRIMARY)
            }
            fill(4, PRIMARY)
            text(4, 90f, 380f, 900f, "Ready when you are", 160f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.0f)
            pill(4, 90f, 800f, "Order from the link in bio", TEXT, ACCENT, size = 46f)
        },
        carousel("case-study", "Case study", "Announcement", 5, TemplatePalette.Forest, TemplateFonts.Editorial) {
            fill(0, PRIMARY)
            photo(0, 0f, 0f, W, 620f)
            eyebrow(0, 90f, 700f, 600f, "CASE STUDY", BACKGROUND)
            text(0, 90f, 766f, 900f, "How a small bakery tripled its reach", 116f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.03f)
            swipe(0, BACKGROUND)
            listOf(
                "The challenge" to "Lovely bread, quiet page. Posts went up whenever someone had time.",
                "What we did" to "Two photo days a month, one clear story per post, replies within the hour.",
            ).forEachIndexed { i, (h, body) ->
                val s = i + 1
                text(s, 80f, 90f, 300f, "${i + 1}", 220f, color = SECONDARY, align = TextAlign.START, lineHeight = 1f, sample = false)
                text(s, 90f, 340f, 900f, h, 112f, color = PRIMARY, align = TextAlign.START, lineHeight = 1.05f)
                text(s, 90f, 490f, 880f, body, 48f, heading = false, align = TextAlign.START, lineHeight = 1.45f)
                pages(s, PRIMARY)
            }
            // One wide photo shared by slides 2 and 3.
            photo(1, 90f, 770f, 1980f, 430f, corner = 32f)
            fill(3, ACCENT)
            eyebrow(3, 90f, 190f, 900f, "THE RESULT", TEXT)
            text(3, 80f, 260f, 920f, "+212%", 300f, color = PRIMARY, align = TextAlign.START, lineHeight = 1f)
            text(3, 90f, 590f, 860f, "more profile visits in 60 days", 64f, heading = false, align = TextAlign.START, lineHeight = 1.3f)
            listOf(330f, 400f, 380f, 520f, 700f).forEachIndexed { i, h -> rect(3, 90f + i * 184f, 1210f - h * 0.62f, 160f, h * 0.62f, solid(if (i == 4) PRIMARY else BACKGROUND), corner = 20f) }
            fill(4, PRIMARY)
            text(4, 90f, 360f, 900f, "Want this for your page?", 144f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.03f)
            pill(4, 90f, 820f, "Work with us", TEXT, ACCENT, size = 46f)
        },
        carousel("photo-dump", "Photo dump", "Personal", 5, TemplatePalette.Sand, TemplateFonts.Fashion) {
            background = gradient(BACKGROUND, ACCENT, 0f)
            text(0, 80f, 100f, 920f, "September", 176f, color = PRIMARY, align = TextAlign.START, lineHeight = 1.05f)
            text(0, 86f, 310f, 500f, "in no real order", 50f, heading = false, align = TextAlign.START)
            photo(0, 90f, 470f, 560f, 720f, border = outline(BACKGROUND, 22f), shadow = softShadow(), rotation = -4f)
            // Prints that lie across the swipe.
            photo(0, 760f, 380f, 640f, 800f, border = outline(BACKGROUND, 22f), shadow = softShadow(), rotation = 3f)
            photo(1, 420f, 110f, 560f, 560f, border = outline(BACKGROUND, 22f), shadow = softShadow(), rotation = -2f)
            photo(1, 560f, 720f, 900f, 540f, border = outline(BACKGROUND, 22f), shadow = softShadow(), rotation = 2f)
            photo(2, 90f, 90f, 480f, 560f, border = outline(BACKGROUND, 22f), shadow = softShadow(), rotation = -3f)
            photo(2, 640f, 130f, 700f, 900f, border = outline(BACKGROUND, 22f), shadow = softShadow(), rotation = -1f)
            photo(3, 360f, 90f, 620f, 500f, border = outline(BACKGROUND, 22f), shadow = softShadow(), rotation = 3f)
            photo(3, 330f, 660f, 960f, 600f, border = outline(BACKGROUND, 22f), shadow = softShadow(), rotation = -2f)
            photo(4, 260f, 110f, 720f, 480f, border = outline(BACKGROUND, 22f), shadow = softShadow(), rotation = 2f)
            text(4, 330f, 800f, 680f, "Until next month", 120f, color = PRIMARY, align = TextAlign.START, lineHeight = 1.05f)
            wave(4, 334f, 1100f, 260f, PRIMARY, 10f)
        },
        carousel("schedule", "Weekly schedule", "Event", 3, TemplatePalette.Midnight, TemplateFonts.Tech) {
            rect(2, -540f, 660f, 900f, 900f, solid(ACCENT), ellipse = true)
            rect(0, 630f, 620f, 900f, 900f, solid(ACCENT), ellipse = true)
            rect(0, 700f, -120f, 420f, 420f, solid(SECONDARY), ellipse = true)
            text(0, 80f, 330f, 920f, "This week", 210f, color = PRIMARY, align = TextAlign.START, lineHeight = 0.98f)
            text(0, 90f, 800f, 520f, "Live sessions, drops and a giveaway", 50f, heading = false, align = TextAlign.START, lineHeight = 1.35f)
            swipe(0, TEXT)
            fill(1, BACKGROUND)
            listOf(listOf("MON", "Live Q&A", "6 PM"), listOf("WED", "New drop", "12 PM"), listOf("FRI", "Giveaway", "5 PM"), listOf("SUN", "Recap", "8 PM")).forEachIndexed { i, (day, what, time) ->
                val top = 110f + i * 272f
                rect(1, 90f, top, 900f, 240f, solid(if (i == 0) ACCENT else SECONDARY, if (i == 0) 255 else 38), corner = 44f)
                text(1, 140f, top + 78f, 220f, day, 76f, color = PRIMARY, align = TextAlign.START)
                text(1, 370f, top + 56f, 580f, what, 62f, align = TextAlign.START)
                text(1, 370f, top + 136f, 580f, time, 42f, heading = false, color = if (i == 0) TEXT else SECONDARY, align = TextAlign.START)
            }
            pages(1, PRIMARY)
            text(2, 90f, 320f, 900f, "Turn on reminders", 160f, color = PRIMARY, align = TextAlign.START, lineHeight = 1.0f)
            pill(2, 90f, 760f, "So you don't miss one", BACKGROUND, PRIMARY, size = 44f)
        },
        carousel("transformation", "Before / after story", "Before/after", 4, TemplatePalette.Ocean, TemplateFonts.Loud) {
            fill(0, TEXT)
            photo(0, 0f, 0f, 534f, 800f)
            photo(0, 546f, 0f, 534f, 800f)
            rect(0, 0f, 800f, W, 550f, solid(PRIMARY))
            text(0, 80f, 860f, 920f, "FROM THIS\nTO THAT", 200f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.0f)
            listOf("BEFORE" to "Where it all began", "DURING" to "The messy middle", "AFTER" to "Worth every hour").forEachIndexed { i, (label, line) ->
                val s = i + 1
                photo(s, 0f, 0f, W, H)
                rect(s, 0f, 1030f, W, 320f, solid(if (i == 2) PRIMARY else TEXT))
                text(s, 80f, 1074f, 640f, label, 130f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.15f)
                text(s, 84f, 1236f, 640f, line, 46f, heading = false, color = BACKGROUND, align = TextAlign.START)
                text(s, 790f, 1120f, 210f, "${i + 1}/3", 80f, color = ACCENT, align = TextAlign.END, sample = false)
            }
        },
        carousel("photo-story", "Photo story", "Personal", 5, TemplatePalette.Coral, TemplateFonts.Magazine) {
            // Each wide photo starts on one slide and ends on the next.
            photo(0, 90f, 90f, 1440f, 820f, corner = 36f)
            text(0, 90f, 960f, 900f, "Three days by the sea", 124f, align = TextAlign.START, lineHeight = 1.0f)
            eyebrow(1, 560f, 120f, 440f, "DAY ONE", PRIMARY)
            text(1, 560f, 180f, 440f, "We drove until the road ran out.", 76f, align = TextAlign.START, lineHeight = 1.12f)
            photo(1, 560f, 980f, 430f, 280f, corner = 36f)
            photo(1, 90f, 980f, 440f, 280f, corner = 36f)
            fill(2, SECONDARY)
            photo(2, 90f, 90f, 900f, 820f, corner = 36f)
            eyebrow(2, 90f, 970f, 800f, "DAY TWO", ACCENT)
            text(2, 90f, 1030f, 900f, "Nothing planned, and it was the best day.", 76f, color = BACKGROUND, align = TextAlign.START, lineHeight = 1.12f)
            photo(3, 90f, 440f, 1890f, 660f, corner = 36f)
            eyebrow(3, 90f, 120f, 800f, "DAY THREE", PRIMARY)
            text(3, 90f, 180f, 900f, "One last swim before home.", 96f, align = TextAlign.START, lineHeight = 1.06f)
            text(4, 90f, 130f, 900f, "Where should we go next?", 104f, color = PRIMARY, align = TextAlign.START, lineHeight = 1.03f)
            pill(4, 90f, 1150f, "Tell me below", TEXT, ACCENT, size = 42f)
        },
        carousel("recipe", "Recipe", "Tips", 4, TemplatePalette.Forest, TemplateFonts.Magazine) {
            photo(0, 0f, 0f, W, 820f)
            rect(0, 760f, 660f, 250f, 250f, solid(ACCENT), ellipse = true)
            text(0, 760f, 708f, 250f, "20", 104f, lineHeight = 1f)
            text(0, 760f, 812f, 250f, "minutes", 36f, heading = false, weight = 600)
            text(0, 90f, 940f, 900f, "One-pan lemon rice", 146f, color = PRIMARY, align = TextAlign.START, lineHeight = 0.98f)

            fill(1, PRIMARY)
            text(1, 90f, 110f, 900f, "You need", 130f, color = BACKGROUND, align = TextAlign.START)
            listOf("2 cups cooked rice", "1 lemon", "1 tsp mustard seeds", "A handful of peanuts", "10 curry leaves", "Salt and turmeric").forEachIndexed { i, x ->
                rect(1, 90f, 330f + i * 148f, 900f, 3f, solid(ACCENT, 140))
                text(1, 90f, 370f + i * 148f, 900f, x, 52f, heading = false, color = BACKGROUND, align = TextAlign.START, weight = 500)
            }

            text(2, 90f, 110f, 900f, "Then", 130f, color = PRIMARY, align = TextAlign.START)
            listOf("Warm oil, then add the seeds and peanuts.", "Add the leaves, turmeric and salt.", "Stir in the rice until it turns gold.", "Take it off the heat and squeeze the lemon.").forEachIndexed { i, x ->
                val y = 340f + i * 228f
                rect(2, 90f, y, 110f, 110f, solid(ACCENT), ellipse = true)
                text(2, 90f, y + 19f, 110f, "${i + 1}", 58f, sample = false)
                text(2, 240f, y + 4f, 750f, x, 50f, heading = false, align = TextAlign.START, lineHeight = 1.35f)
            }

            photo(3, 90f, 90f, 900f, 700f, corner = 44f)
            text(3, 90f, 825f, 900f, "Make it tonight", 136f, color = PRIMARY, align = TextAlign.START, lineHeight = 1.02f)
            pill(3, 90f, 1160f, "Save the recipe", BACKGROUND, PRIMARY, size = 44f)
        },
    )

    private const val HEALTH = BuiltInTemplates.HEALTH
}
