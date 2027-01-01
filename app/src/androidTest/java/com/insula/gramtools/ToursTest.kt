package com.insula.gramtools

import android.content.ContentValues
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.insula.gramtools.core.editing.BuiltInTemplates
import com.insula.gramtools.core.editing.CarouselMaker
import com.insula.gramtools.core.export.Destination
import com.insula.gramtools.core.export.ExportState
import com.insula.gramtools.core.export.MixedRequest
import com.insula.gramtools.core.export.PhotoFormat
import com.insula.gramtools.core.export.PhotoRequest
import com.insula.gramtools.core.export.VideoRequest
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.Project
import java.io.File
import java.util.regex.Pattern
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

private const val SCRIPT = """5 signs your headache is a migraine

1. Light hurts
Bright rooms and screens make it worse, so you look for somewhere dark.

2. One side throbs
The pain often sits on one side and beats with your pulse.

3. Your stomach turns
Nausea is part of the attack. It isn't something you ate, and it can start before the pain does. Eating a little and lying down often helps while you wait for the medicine to work.

Save this post for the next bad day

Caption: Which of these do you get?
#migraine #headache"""

/** Tours of the whole app on a phone, with a picture of each screen (see [Phone]). */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ToursTest {
    private val now = System.currentTimeMillis()

    private fun Phone.dump() = design("photo_1.jpg", "photo_2.jpg", "clip_a.mp4", "photo_3.jpg") {
        CarouselMaker.photoDump(it, CarouselAspect.PORTRAIT, 1, now, name = "Holiday")
    }

    private fun Phone.reel(vararg names: String = arrayOf("photo_1.jpg", "clip_a.mp4", "clip_b.mp4", "photo_2.jpg", "song.m4a")) = design(*names) { a ->
        val song = a.lastOrNull { it.type == com.insula.gramtools.core.model.AssetType.AUDIO }
        CarouselMaker.photosToReel(a - setOfNotNull(song), song, now + 1, name = "Trip reel")
    }

    @Test
    fun a_home() = Phone("home").run {
        clear()
        open()
        picture("empty")
        scrollDown()
        picture("empty-scrolled")
        step("designs") {
            dump()
            reel()
            design { BuiltInTemplates.all.first { it.id.contains("carousel") || it.build().slides.size > 1 }.build().copy(id = com.insula.gramtools.core.model.newId(), name = "From a template") }
        }
        open()
        picture("designs")
        scrollDown()
        picture("designs-scrolled")
        step("search") {
            open()
            if (find("Search designs", 1_500L) == null) scrollDown()
            tap("Search designs")
            device.findObject(androidx.test.uiautomator.By.clazz("android.widget.EditText"))?.let { it.text = "reel" } ?: note("No search field")
            Thread.sleep(700)
            picture("search")
            if (findStarting("Holiday", 300L) != null) note("Search for reel still shows Holiday")
            tap("Close search")
            tap("Sort designs")
            picture("sort")
            tap("Name, A to Z")
            picture("sorted")
        }
        open()
        step("menu") {
            home("Holiday", hold = true)
            picture("design-menu")
            tap("Delete")
            picture("delete")
            tap("Delete")
            picture("deleted")
            scrollDown()
            scrollDown()
            findStarting("Recently deleted")?.click() ?: note("No Recently deleted")
            Thread.sleep(900)
            picture("recently-deleted")
            tap("Delete all permanently")
            picture("delete-permanently")
            tap("Cancel")
            tap("Put back")
            Thread.sleep(900)
            picture("put-back")
            back()
        }
        step("new") {
            open()
            tap("New design")
            picture("new-design")
            scrollDown()
            picture("new-design-scrolled")
            back()
        }
        finish()
    }

    /** Every built-in template in the list, drawn by the phone itself, and a few opened. */
    @Test
    fun t_templates() = Phone("templates").run {
        clear()
        open()
        Thread.sleep(2_500)
        if (find("New design", 4_000L) == null) {
            log("An empty Home doesn't report New design. It reports: " + bottom())
            design { BuiltInTemplates.all.first().build().copy(id = com.insula.gramtools.core.model.newId(), name = "First") }
            open()
        }
        tap("New design", 8_000L)
        scrollDown()
        (findStarting("See all") ?: run { scrollDown(); findStarting("See all") })?.click() ?: note("No See all")
        // The previews are drawn a few at a time.
        Thread.sleep(9_000)
        picture("all-1")
        repeat(10) { i ->
            device.swipe(device.displayWidth / 2, device.displayHeight * 85 / 100, device.displayWidth / 2, device.displayHeight * 35 / 100, 60)
            Thread.sleep(700)
            picture("all-${i + 2}")
        }
        for (name in listOf("health-explainer", "warning-signs", "checklist", "reel-explain", "story-ticket")) step(name) {
            val t = BuiltInTemplates.all.first { it.id.endsWith(name) }
            design { t.build().copy(id = com.insula.gramtools.core.model.newId(), name = t.name) }
            open()
            home(t.name)
            Thread.sleep(2_500)
            picture(name)
            back()
        }
        finish()
    }

    @Test
    fun b_settings() = Phone("settings").run {
        open()
        tap("Settings")
        picture("top")
        repeat(3) {
            scrollDown()
            picture("scrolled")
        }
        step("updates") {
            // What GitHub answers isn't up to the app: any of its lines will do, as long as one comes.
            // For the log: how the page answers from here, without the app in between.
            for (address in listOf(com.insula.gramtools.core.storage.Updates.LATEST, "https://api.github.com/zen", "https://www.google.com/generate_204")) {
                log("$address: " + runCatching { (java.net.URL(address).openConnection() as java.net.HttpURLConnection).run { connectTimeout = 10_000; readTimeout = 10_000; responseCode.toString() } }.getOrElse { it.toString() })
            }
            tap("Check for updates")
            val said = listOf("You have the newest version", "There's no release to compare with yet.", "is out. Tap to see", "Couldn't reach the releases page", "The releases page")
            val end = System.currentTimeMillis() + 15_000L
            while (said.none { device.hasObject(androidx.test.uiautomator.By.textContains(it)) } && System.currentTimeMillis() < end) Thread.sleep(300)
            if (said.none { device.hasObject(androidx.test.uiautomator.By.textContains(it)) }) note("Check for updates said nothing")
            picture("checked")
            if (find("Not now", 800L) != null) tap("Not now")
            kotlinx.coroutines.runBlocking {
                container.settings.markUpdateCheck(
                    System.currentTimeMillis(),
                    com.insula.gramtools.core.storage.AppRelease("9.0.0", "\u2022 A new thing\n\u2022 Another, with a longer line that has to wrap onto the next one", "https://github.com/jemishmayani/GramTools/releases", 27_000_000L),
                )
            }
            open()
            expect("GramTools 9.0.0 is out")
            picture("home-note")
            tap("See what's new")
            picture("whats-new")
            tap("Not now")
            tap("Later")
            Thread.sleep(900)
            if (find("GramTools 9.0.0 is out", 800L) != null) note("Later leaves the update note on Home")
            kotlinx.coroutines.runBlocking { container.settings.markUpdateCheck(System.currentTimeMillis(), null) }
            tap("Settings")
        }
        listOf("Back up and restore", "Fonts", "Toolbar order", "Performance").forEach { page ->
            step(page) {
                repeat(4) { device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 10, device.displayWidth / 2, device.displayHeight * 8 / 10, 15) }
                // A tap on a page that's still rolling only stops it.
                Thread.sleep(1_200)
                val row = findStarting(page, 1_500L) ?: run { scrollDown(); findStarting(page, 1_500L) } ?: run { scrollDown(); findStarting(page, 1_500L) }
                if (row == null) note("No $page in Settings") else {
                    row.click()
                    Thread.sleep(900)
                    picture(page.lowercase().replace(' ', '-'))
                    back()
                }
            }
        }
        step("dark") {
            open()
            tap("Settings")
            tap("Dark")
            picture("dark")
            open()
            picture("dark-home")
            tap("Settings")
            tap("Light")
        }
        step("brand kits") {
            open()
            tap("Brand Kits")
            picture("brand-kits")
            back()
        }
        finish()
    }

    @Test
    fun c_editor() = Phone("editor").run {
        clear()
        val holiday = dump()
        reel()
        open()
        step("carousel") {
            home("Holiday")
            Thread.sleep(2_500)
            picture("carousel")
            device.click(device.displayWidth * 15 / 100, device.displayHeight * 42 / 100)
            Thread.sleep(800)
            show("photo-picked")
            // Always there, wherever the tools have been slid to.
            listOf("Deselect", "Duplicate", "Delete").forEach { expect(it, 1_000L) }
            tap("Place tools")
            show("photo-place")
            if (find("Layer order", 1_500L)?.visibleBounds?.isEmpty != false) note("The Place tab didn't slide to its tools")
            tap("Photo tools")
            tool("Filters")
            show("photo-filters")
            tap("Vivid")
            show("photo-vivid")
            val vivid = saved(holiday.id) { p -> p.layers.any { (it as? com.insula.gramtools.core.model.ImageNode)?.filter?.id == "vivid" } }
            log("${vivid.layers.count { (it as? com.insula.gramtools.core.model.ImageNode)?.filter != null }} photo has the filter")
            tap("Use on every photo and clip")
            saved(holiday.id) { p -> p.layers.all { (it as? com.insula.gramtools.core.model.ImageNode)?.filter?.id == "vivid" } }
            show("photo-vivid-all")
            listOf("Looks", "Adjust", "Mask", "Animate", "Border", "Shadow", "Position", "Pin").forEach { tool -> if (tool(tool)) picture("photo-" + tool.lowercase()) }
            if (tool("Crop")) {
                picture("photo-crop")
                tap("Cancel")
            }
            // A clip has its own tools first.
            device.click(device.displayWidth * 60 / 100, device.displayHeight * 42 / 100)
            Thread.sleep(800)
            show("clip-picked")
            tap("Deselect")
            show("nothing-picked")
            tool("Text")
            Thread.sleep(1_200)
            back()
            show("text-picked")
            tap("Effects tools")
            show("text-effects")
            back()
            back()
            back()
        }
        step("reel") {
            open()
            home("Trip reel")
            Thread.sleep(2_500)
            picture("reel")
            tap("Timeline")
            show("timeline")
            device.click(device.displayWidth / 2, device.displayHeight * 25 / 100)
            Thread.sleep(800)
            show("timeline-picked")
        }
        finish()
    }

    @Test
    fun d_makers() = Phone("makers").run {
        open()
        listOf("Photo dump", "Panorama", "Reel from photos").forEach { m ->
            step(m) {
                find(m)?.click() ?: note("No $m on Home")
                Thread.sleep(2_000)
                picture(m.lowercase().replace(' ', '-'))
                back()
                back()
                open()
            }
        }
        step("from text") {
            tap("Carousel from text")
            picture("text-empty")
            val field = device.findObject(androidx.test.uiautomator.By.clazz("android.widget.EditText"))
            if (field == null) note("No script field") else {
                field.text = SCRIPT
                Thread.sleep(2_500)
                if ("mInputShown=true" in device.executeShellCommand("dumpsys input_method")) back() // the keyboard
                picture("text-script")
                scrollDown()
                picture("text-slides")
                tap("Bold")
                Thread.sleep(1_200)
                picture("text-bold")
                tap("Create")
                Thread.sleep(3_500)
                picture("text-made")
            }
            open()
        }
        step("shared") {
            val uris = listOf("photo_3.jpg" to "image/jpeg", "photo_4.jpg" to "image/jpeg", "clip_b.mp4" to "video/mp4").map { (n, mime) -> inGallery(n, mime) }
            context.startActivity(
                Intent(Intent.ACTION_SEND_MULTIPLE).setPackage(Phone.PACKAGE).setType("*/*")
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
            Thread.sleep(2_500)
            picture("shared")
            tap("Carousel")
            Thread.sleep(3_000)
            picture("shared-carousel")
            // Back asks before the picked ones go.
            back()
            expect("Leave without making the carousel?")
            picture("shared-leaving")
            tap("Stay")
            scrollDown()
            picture("shared-carousel-scrolled")
        }
        finish()
    }

    /** What the exporter really makes on this phone: kept beside the pictures, to look at and listen to. */
    @Test
    fun e_exports() = Phone("export").run {
        clear()
        val dump = dump()
        val reel = reel()
        step("photos") { made("photos", dump) { container.exporter.exportPhotos(dump, PhotoRequest(listOf(0, 1), PhotoFormat.entries.first(), 0L), Destination.SHARE) } }
        step("mixed") { made("mixed", dump) { container.exporter.exportMixed(dump, MixedRequest(dump.slides.indices.toList(), PhotoFormat.entries.first()), Destination.SHARE) } }
        step("reel") {
            made("reel", reel) { container.exporter.exportVideo(reel, VideoRequest(listOf(0)), Destination.SHARE) }.forEach { f ->
                val r = MediaMetadataRetriever()
                r.setDataSource(f.path)
                val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
                if (kotlin.math.abs(ms - reel.timeline.durationMs) > 200L) note("The Reel is $ms ms long, not ${reel.timeline.durationMs}")
                if (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes") note("The Reel has no sound")
                else loudness(f).let { loud ->
                    log("Loudness of the Reel: $loud")
                    if (loud < 200) note("The Reel is silent")
                }
                r.release()
            }
        }
        // A song at another rate than the video's, and clips faster than they were filmed: both go through the resampler.
        step("other sounds") {
            val other = reel("clip_a.mp4", "clip_b.mp4", "song48.m4a").let { r ->
                r.copy(layers = r.layers.map { n -> (n as? com.insula.gramtools.core.model.ImageNode)?.video?.let { v -> n.copy(video = v.copy(speed = 1.5f)) } ?: n })
            }
            made("other-sounds", other) { container.exporter.exportVideo(other, VideoRequest(listOf(0), options = quick), Destination.SHARE) }.forEach { f ->
                val loud = loudness(f)
                log("Loudness with a 48 kHz song and faster clips: $loud")
                if (loud < 200) note("That video is silent")
            }
        }
        step("cover") {
            // With its cover as a picture beside it.
            val files = made("cover", reel) { container.exporter.exportVideo(reel, VideoRequest(listOf(0), coverMs = 1_000L), Destination.SHARE) }
            val covers = files.mapNotNull { android.graphics.BitmapFactory.decodeFile(it.path) }
            if (covers.size != 1) note("${covers.size} covers were made with the video")
            covers.firstOrNull()?.let { if (it.width != 1080 || it.height != 1920) note("The cover is ${it.width} by ${it.height}") }
        }
        step("sheet") {
            open()
            home("Holiday", hold = true)
            tap("Export\u2026")
            Thread.sleep(2_500)
            picture("sheet")
            scrollDown()
            picture("sheet-scrolled")
        }
        finish()
    }

    /** The carousels Carousel from text makes, in each style, as files. */
    @Test
    fun f_textStyles() = Phone("styles").run {
        val measurer = com.insula.gramtools.core.render.TextMeasurer(container.typefaces)
        com.insula.gramtools.core.editing.TextCarouselStyle.entries.forEach { style ->
            step(style.name) {
                val made = com.insula.gramtools.core.editing.CarouselText.make(
                    com.insula.gramtools.core.editing.CarouselText.read(SCRIPT), style, CarouselAspect.PORTRAIT, now,
                ) { measurer.height(it) }.project.copy(name = style.label)
                container.storage.save(made)
                made(style.name.lowercase(), made) { container.exporter.exportPhotos(made, PhotoRequest(made.slides.indices.toList(), PhotoFormat.JPEG, 0L), Destination.SHARE) }
            }
        }
        finish()
    }

    private val quick = com.insula.gramtools.core.export.VideoOptions(com.insula.gramtools.core.export.VideoResolution.HD)

    /** A video with each kind of transition in it, one after another. */
    private fun Phone.transitions(): Project {
        val kinds = com.insula.gramtools.core.model.TransitionKind.entries
        val names = (0..kinds.size).map { i -> if (i == 3) "clip_a.mp4" else if (i == 4) "clip_b.mp4" else "photo_${i % 4 + 1}.jpg" }
        return design(*names.distinct().toTypedArray()) { a ->
            val each = 1_500L
            val byName = names.distinct().zip(a).toMap()
            val base = CarouselMaker.photosToReel(listOf(a.first()), null, now + 5, name = "Transitions")
            val layers = names.mapIndexed { i, n ->
                val asset = byName.getValue(n)
                (CarouselMaker.photosToReel(listOf(asset), null, now).layers.single() as com.insula.gramtools.core.model.ImageNode).let { node ->
                    node.copy(
                        id = "part-$i", name = "Part ${i + 1}",
                        video = node.video?.copy(trimEndMs = each),
                        animation = com.insula.gramtools.core.model.LayerAnimation(startMs = i * each, endMs = if (i == names.lastIndex) null else (i + 1) * each),
                        transition = if (i == 0) null else com.insula.gramtools.core.model.Transition(kinds[i - 1], 800L),
                    )
                }
            }
            base.copy(layers = layers, timeline = base.timeline.copy(durationMs = each * names.size), assets = a.associateBy { it.id })
        }
    }

    @Test
    fun g_transitions() = Phone("transitions").run {
        clear()
        val kinds = com.insula.gramtools.core.model.TransitionKind.entries
        val run = transitions()
        step("transitions video") {
            made("transitions", run) { container.exporter.exportVideo(run, VideoRequest(listOf(0), options = quick), Destination.SHARE) }.firstOrNull()?.let { file ->
                val r = MediaMetadataRetriever()
                r.setDataSource(file.path)
                // Each moment as a small picture: just before a transition, halfway through it, and after it.
                fun at(ms: Long): IntArray {
                    val b = requireNotNull(r.getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST))
                    val small = android.graphics.Bitmap.createScaledBitmap(b.copy(android.graphics.Bitmap.Config.ARGB_8888, false), 18, 32, true)
                    return IntArray(18 * 32).also { small.getPixels(it, 0, 18, 0, 0, 18, 32) }
                }
                fun apart(a: IntArray, b: IntArray, c: IntArray = b): Int = a.indices.sumOf { i ->
                    listOf(16, 8, 0).sumOf { s -> kotlin.math.abs((a[i] shr s and 0xFF) - ((b[i] shr s and 0xFF) + (c[i] shr s and 0xFF)) / 2) }
                } / (a.size * 3)
                kinds.forEachIndexed { i, kind ->
                    val cut = (i + 1) * 1_500L
                    val before = at(cut - 500L)
                    val middle = at(if (kind == com.insula.gramtools.core.model.TransitionKind.DIP) cut else cut + 400L)
                    val after = at(cut + 950L)
                    val moving = i in 2..4 // to, between and from the videos, whose own pictures move
                    log("$kind: ${apart(middle, before)} from the one before, ${apart(middle, after)} from the next, ${apart(middle, before, after)} from halfway")
                    if (apart(before, after) < 12) note("$kind: the parts look the same")
                    if (apart(middle, before) < 6 || apart(middle, after) < 6) note("$kind doesn't show in the video")
                    if (kind == com.insula.gramtools.core.model.TransitionKind.FADE && !moving && apart(middle, before, after) > 6) note("$kind isn't halfway in its middle")
                }
                r.release()
            }
        }
        step("transition panel") {
            open()
            home("Transitions")
            Thread.sleep(2_500)
            tap("Timeline")
            picture("timeline")
            // The photos and clips share a row: its name picks the one at the playhead, here the seventh, at 9 s.
            repeat(com.insula.gramtools.core.editing.TimelineEdits.editPoints(run).count { it in 1L..9_000L }) { tap("Next edit point") }
            expect("0:09.00")
            tap("Photos and clips (9)")
            Thread.sleep(600)
            if (tool("Transition")) {
                Thread.sleep(600)
                picture("transition")
                tap("Slide over")
                saved(run.id) { p -> p.layers.any { it.id == "part-6" && (it as? com.insula.gramtools.core.model.ImageNode)?.transition?.kind == com.insula.gramtools.core.model.TransitionKind.SLIDE } }
                picture("transition-slide")
                Thread.sleep(2_500)
                tap("None")
                saved(run.id) { p -> p.layers.any { it.id == "part-6" && (it as? com.insula.gramtools.core.model.ImageNode)?.transition == null } }
                picture("transition-none")
            }
            find("Transition", 500L)?.click()
        }
        finish()
    }

    @Test
    fun h_voice() = Phone("voice").run {
        clear()
        val run = transitions()
        step("voice") {
            open()
            home("Transitions")
            Thread.sleep(2_500)
            tap("Timeline")
            if (tool("Voice")) {
                picture("voice")
                tap("Record")
                Thread.sleep(3_000)
                picture("voice-recording")
                tap("Stop")
                Thread.sleep(2_000)
                show("voice-made")
                val spoken = saved(run.id) { it.voice.isNotEmpty() }
                val ms = spoken.assets[spoken.voice.first().assetId]?.durationMs ?: 0L
                if (ms !in 2_000L..40_000L) note("The recording is $ms ms long")
                made("voice", spoken) { container.exporter.exportVideo(spoken, VideoRequest(listOf(0), options = quick), Destination.SHARE) }
            }
        }
        finish()
    }

    @Test
    fun i_background() = Phone("background").run {
        clear()
        step("background") {
            val dump = design("photo_1.jpg", "person.jpg") { CarouselMaker.photoDump(it, CarouselAspect.SQUARE, 1, now + 9, name = "Cut out") }
            open()
            home("Cut out")
            Thread.sleep(2_500)
            device.click(device.displayWidth / 2, device.displayHeight * 4 / 10)
            Thread.sleep(800)
            if (tool("Remove background")) {
                Thread.sleep(2_500)
                picture("background")
                val photo = find("The photo. Tap what to keep.")
                if (photo == null) note("No photo to tap") else {
                    val c = photo.visibleBounds
                    val began = System.currentTimeMillis()
                    device.click(c.centerX() - c.width() / 20, c.centerY())
                    find("Tap anything else you want to keep too.", 20_000L) ?: note("Nothing was found")
                    log("Found in ${System.currentTimeMillis() - began} ms")
                    picture("background-found")
                    tap("Done")
                    Thread.sleep(3_000)
                    picture("background-removed")
                    val without = saved(dump.id) { p -> p.layers.any { (it as? com.insula.gramtools.core.model.ImageNode)?.cutFrom != null } }
                    // With a shadow too: it should fall from the person, not from the photo's frame.
                    val shaded = without.copy(
                        background = com.insula.gramtools.core.model.Fill.Solid(com.insula.gramtools.core.model.Color(0xFFFFE58F.toInt())),
                        layers = without.layers.map { (it as? com.insula.gramtools.core.model.ImageNode)?.takeIf { n -> n.cutFrom != null }?.copy(shadow = com.insula.gramtools.core.model.Shadow(com.insula.gramtools.core.model.Color.Black)) ?: it },
                    )
                    val file = made("cut", shaded) { container.exporter.exportPhotos(shaded, PhotoRequest(listOf(1), PhotoFormat.JPEG, 0L), Destination.SHARE) }.firstOrNull()
                    file?.let { f ->
                        val b = requireNotNull(android.graphics.BitmapFactory.decodeFile(f.path))
                        fun butter(x: Float, y: Float): Boolean = b.getPixel((x * (b.width - 1)).toInt(), (y * (b.height - 1)).toInt()).let { p ->
                            kotlin.math.abs((p shr 16 and 0xFF) - 0xFF) < 16 && kotlin.math.abs((p shr 8 and 0xFF) - 0xE5) < 16 && kotlin.math.abs((p and 0xFF) - 0x8F) < 16
                        }
                        val points = (0 until 40).flatMap { y -> (0 until 40).map { x -> butter(x / 39f, y / 39f) } }
                        log("Without its background, ${points.count { it } * 100 / points.size}% of the picture shows what's behind")
                        if (!butter(0.02f, 0.02f) || !butter(0.98f, 0.02f)) note("The background is still there in the corners")
                        if (points.count { it } * 100 / points.size !in 25..80) note("Too much or too little of the photo was removed")
                    }
                    tool("Put background back")
                    picture("background-back")
                }
            }
        }
        finish()
    }
    /** Types [words] into the field on screen. */
    private fun Phone.type(words: String) {
        device.findObject(androidx.test.uiautomator.By.clazz("android.widget.EditText"))?.let { it.text = words } ?: note("No field to type in")
        Thread.sleep(500)
    }

    @Test
    fun j_subtitles() = Phone("subtitles").run {
        clear()
        // Longer than it needs: with a design playing, what's on screen takes this phone seconds to report.
        val run = reel().let { r -> container.storage.save(r.copy(timeline = r.timeline.copy(durationMs = 45_000L))) }
        step("words") {
            open()
            home("Trip reel")
            Thread.sleep(2_500)
            tap("Timeline")
            tool("Subtitles")
            picture("empty")
            tap("Add the words")
            type("We left before the sun came up. The road was empty all the way to the sea, and nobody said a word. Then somebody laughed.")
            picture("words")
            tap("Make subtitles")
            Thread.sleep(1_500)
            show("lines")
            val made = saved(run.id) { it.subtitles != null }.subtitles!!
            made.lines.forEach { log("${it.startMs} to ${it.endMs}: ${it.text}") }
            if (made.lines.size < 3) note("${made.lines.size} lines were made")
            if (made.lines.last().endMs > run.timeline.durationMs) note("The last line ends after the video does")
            tap("Dark box")
            picture("dark")
        }
        step("tapping along") {
            tap("Tap along")
            // The large button, seen on the screen itself: most of a row in the lower half is its yellow.
            val began = System.currentTimeMillis()
            val yellow = com.insula.gramtools.core.ui.Pop.Butter.let { c -> intArrayOf((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()) }
            fun row(): Int? {
                val b = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return null
                return (b.height / 2 until b.height step 6).filter { y ->
                    (0 until b.width step 12).count { x -> b.getPixel(x, y).let { p -> kotlin.math.abs((p shr 16 and 0xFF) - yellow[0]) + kotlin.math.abs((p shr 8 and 0xFF) - yellow[1]) + kotlin.math.abs((p and 0xFF) - yellow[2]) < 24 } } > b.width / 12 / 2
                }.takeIf { it.size > 10 }?.let { it[it.size / 2] }
            }
            var large = row()
            while (large == null && System.currentTimeMillis() - began < 8_000L) large = row()
            log("The large button was on screen ${System.currentTimeMillis() - began} ms after Tap along, at $large")
            val under = find("Stop and keep", 25_000L)?.visibleBounds ?: error("Tapping along didn't begin")
            repeat(2) {
                Thread.sleep(800)
                device.click(device.displayWidth / 2, large ?: (under.top - under.height()))
            }
            Thread.sleep(300)
            device.click(under.centerX(), under.centerY())
            Thread.sleep(1_500)
            picture("tapped")
            val lines = saved(run.id) { p -> p.subtitles!!.lines.first().startMs > 0L }.subtitles!!.lines
            log("Tapped: ${lines.map { "${it.startMs} to ${it.endMs}" }}")
            if (lines.last().endMs > run.timeline.durationMs) note("The last line ends after the video does")
            if (lines[1].startMs - lines[0].startMs !in 500L..3_000L) note("The second tap didn't count")
        }
        step("in the video") {
            val done = saved(run.id) { it.subtitles != null }
            val line = done.subtitles!!.lines.first()
            val at = (line.startMs + line.endMs) / 2
            fun small(b: android.graphics.Bitmap): IntArray {
                val top = (b.height * (done.subtitles!!.place - 0.06f)).toInt()
                val band = android.graphics.Bitmap.createBitmap(b.copy(android.graphics.Bitmap.Config.ARGB_8888, false), 0, top, b.width, b.height * 12 / 100)
                return IntArray(72 * 16).also { android.graphics.Bitmap.createScaledBitmap(band, 72, 16, true).getPixels(it, 0, 72, 0, 0, 72, 16) }
            }
            fun apart(a: IntArray, b: IntArray) = a.indices.sumOf { i -> listOf(16, 8, 0).sumOf { s -> kotlin.math.abs((a[i] shr s and 0xFF) - (b[i] shr s and 0xFF)) } } / (a.size * 3)
            val with = small(requireNotNull(runBlocking { container.exporter.previews(done, at, 540) }.first()))
            val without = small(requireNotNull(runBlocking { container.exporter.previews(done.copy(subtitles = null), at, 540) }.first()))
            val short = done.copy(timeline = done.timeline.copy(durationMs = at + 1_500L))
            made("subtitles", short) { container.exporter.exportVideo(short, VideoRequest(listOf(0), options = quick), Destination.SHARE) }.firstOrNull()?.let { file ->
                val r = MediaMetadataRetriever()
                r.setDataSource(file.path)
                val frame = small(requireNotNull(r.getFrameAtTime(at * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)))
                r.release()
                log("The frame at $at ms is ${apart(frame, with)} from the one with subtitles, ${apart(frame, without)} from the one without")
                if (apart(with, without) < 5) note("The subtitles hardly show")
                if (apart(frame, with) * 2 > apart(frame, without)) note("The subtitles aren't in the video")
            }
        }
        finish()
    }

    @Test
    fun k_beats() = Phone("beats").run {
        clear()
        // Two beats a second, the first at 0.32 s.
        val run = reel("photo_1.jpg", "photo_2.jpg", "clip_a.mp4", "photo_3.jpg", "song_beat.m4a")
        step("beats") {
            open()
            home("Trip reel")
            Thread.sleep(2_500)
            tap("Timeline")
            tool("Music")
            show("music")
            tap("Find the beat")
            val found = saved(run.id) { it.audio.firstOrNull()?.beats.orEmpty().isNotEmpty() }
            val beats = found.audio.first().beats
            val apart = beats.zipWithNext { a, b -> b - a }
            log("${beats.size} beats, the first at ${beats.first()} ms, ${apart.average().toInt()} ms apart; cuts at ${com.insula.gramtools.core.editing.MusicEdits.cuts(found).map { it.at }}")
            if (kotlin.math.abs(apart.average() - 500.0) > 15.0) note("The beats are ${apart.average()} ms apart, not 500")
            picture("found")
            tap("Cut on the beat")
            Thread.sleep(2_500)
            picture("cut")
            val cut = saved(run.id) { com.insula.gramtools.core.editing.MusicEdits.cuts(it) != com.insula.gramtools.core.editing.MusicEdits.cuts(found) }
            val on = com.insula.gramtools.core.editing.MusicEdits.beats(cut)
            com.insula.gramtools.core.editing.MusicEdits.cuts(cut).forEach { c ->
                val off = on.minOf { kotlin.math.abs(it - c.at) }
                log("A cut at ${c.at} ms is $off ms from a beat")
                if (off > 20L) note("The cut at ${c.at} ms isn't on a beat")
            }
        }
        finish()
    }

    @Test
    fun l_folders() = Phone("folders").run {
        clear()
        dump()
        reel()
        step("folders") {
            open()
            home("Holiday", hold = true)
            tap("Move to folder\u2026")
            type("Summer")
            picture("move")
            tap("Move")
            Thread.sleep(1_000)
            scrollDown()
            picture("folders")
            tap("Summer (1)")
            picture("inside")
            if (findStarting("Trip reel", 300L) != null) note("Summer shows a design that isn't in it")
            expect("Rename folder")
            tap("Rename folder")
            type("Beach")
            picture("rename")
            tap("Save")
            Thread.sleep(1_000)
            expect("Beach (1)")
            tap("Remove folder")
            Thread.sleep(1_000)
            picture("removed")
            if (container.storage.list().any { it.folder.isNotEmpty() }) note("The folder is still there")
            if (container.storage.list().size != 2) note("Removing the folder removed a design")
        }
        finish()
    }

    @Test
    fun m_behind() = Phone("behind").run {
        clear()
        reel()
        fun shown() = ExportService.notifications(context)?.activeNotifications.orEmpty().associate { it.id to it.notification.extras.getCharSequence("android.title")?.toString() }
        step("behind another app") {
            open()
            home("Trip reel", hold = true)
            tap("Export\u2026")
            Thread.sleep(2_000)
            tap("Save to Gallery")
            device.pressHome()
            Thread.sleep(1_500)
            if (container.exporter.state.value !is ExportState.Working) note("The export isn't running: ${container.exporter.state.value}")
            log("Notifications while it's made: ${shown()}")
            if (1 !in shown()) note("No notification shows the progress")
            device.openNotification()
            Thread.sleep(1_500)
            picture("progress", overlaps = false)
            device.pressBack()
            // With the screen off too.
            device.sleep()
            val end = runBlocking { withTimeout(300_000L) { container.exporter.state.first { it !is ExportState.Working } } }
            Thread.sleep(2_500)
            log("Ended with $end; notifications: ${shown()}")
            if (end !is ExportState.Finished) note("The export ended with $end")
            if (shown().keys != setOf(ExportService.ENDED)) note("The notifications afterwards are ${shown()}")
            device.wakeUp()
            device.executeShellCommand("wm dismiss-keyguard")
            Thread.sleep(1_000)
            device.openNotification()
            Thread.sleep(1_500)
            picture("ended", overlaps = false)
            findStarting("Saved 1 video")?.click() ?: note("The notification can't be found")
            Thread.sleep(2_000)
            picture("back")
            if (shown().isNotEmpty()) note("The notification is still there: ${shown()}")
        }
        finish()
    }

    /**
     * The colour charts: one scene as an ordinary video, and filmed in HDR: HLG in HEVC, then HLG and PQ in
     * ten bits. The ten-bit ones are AV1, since a virtual phone has no ten-bit HEVC as real ones do.
     */
    private val charts = listOf("chart_sdr.mp4", "chart_hlg.mp4", "chart_hlg10.mp4", "chart_pq10.mp4")
    private val patches = listOf(0x303030, 0x808080, 0xC0C0C0, 0xC89880, 0xC81E28, 0x3C8C32, 0x148C96, 0x2850B4)

    /** The colour in the middle of each patch of the chart drawn at [box] (left, top, width, height as shares of [b]). */
    private fun chartIn(b: android.graphics.Bitmap, box: List<Float>): List<Int> = patches.indices.map { i ->
        val x = ((box[0] + box[2] * (0.25f + 0.5f * (i % 2))) * b.width).toInt()
        val y = ((box[1] + box[3] * (0.125f + 0.25f * (i / 2))) * b.height).toInt()
        val near = (-3..3).flatMap { dy -> (-3..3).map { dx -> b.getPixel(x + dx, y + dy) } }
        listOf(16, 8, 0).fold(0) { c, s -> c shl 8 or near.sumOf { it shr s and 0xFF } / near.size }
    }

    private fun furthest(a: Int, b: Int) = listOf(16, 8, 0).maxOf { kotlin.math.abs((a shr it and 0xFF) - (b shr it and 0xFF)) }

    private fun Phone.compare(what: String, got: List<Int>, by: Int = 12) {
        val off = got.zip(patches) { g, p -> furthest(g, p) }
        log("$what: ${got.joinToString(" ") { "%06x".format(it) }}, furthest off ${off.max()}")
        if (off.max() > by) note("$what has the wrong colours: off by $off")
    }

    @Test
    fun o_song() = Phone("song").run {
        clear()
        // 24 s of photos over a song of a minute: there's a part to choose.
        val run = reel("photo_1.jpg", "photo_2.jpg", "photo_3.jpg", "song_long.m4a")
        step("choose the part") {
            open()
            home("Trip reel")
            Thread.sleep(2_500)
            tool("Music")
            tap("Choose the part")
            expect("Choose the part that plays")
            // The best parts are worked out from the song.
            if (findStarting("\u2605 Best part", 40_000L) == null) note("No best part was found")
            findStarting("Long test song", 2_000L) ?: note("The song's name isn't shown")
            picture("sheet")
            val close = findStarting("Song, up close")?.visibleBounds ?: error("No song to slide")
            val whole = findStarting("Whole song.")?.visibleBounds ?: error("No whole song")
            fun starts() = state("Song, up close")
            val first = starts()
            // As a thumb does it: to the side, sinking, then straight down before it lifts.
            slide(close.right * 8 / 10 to close.centerY(), close.right * 3 / 10 to close.centerY() + 60, close.right * 3 / 10 to close.centerY() + 500)
            if (find("Use this part", 1_500L) == null) error("A slanted slide closed the sheet")
            val slid = starts()
            log("Slid from $first to $slid")
            if (slid == first) note("Sliding the song did nothing")
            picture("slid")
            // On the whole song: a tap puts the part there, and a slide that begins on it keeps its length.
            device.click(whole.left + whole.width() * 6 / 10, whole.centerY())
            Thread.sleep(800)
            val tapped = state("Whole song.")
            slide(whole.left + whole.width() * 6 / 10 to whole.centerY(), whole.left + whole.width() * 4 / 10 to whole.centerY() + 40)
            val moved = state("Whole song.")
            log("On the whole song: $tapped, then $moved")
            if (tapped == moved) note("Sliding on the whole song did nothing")
            tap("Use this part")
            val used = saved(run.id) { (it.audio.firstOrNull()?.trimStartMs ?: 0L) > 0L }.audio.first()
            log("Used ${used.trimStartMs} to ${used.trimEndMs}")
            if (kotlin.math.abs((used.trimEndMs ?: 60_000L) - used.trimStartMs - 24_000L) > 200L) note("The part is no longer 24 s: ${used.trimStartMs} to ${used.trimEndMs}")
            // Leaving with another part asks first.
            tap("Choose the part")
            tap("Beginning")
            Thread.sleep(1_000)
            tap("Close")
            expect("Use the part you chose?")
            picture("leaving")
            tap("Don't use it")
            Thread.sleep(1_500)
            val kept = saved(run.id) { true }.audio.first()
            if (kept.trimStartMs != used.trimStartMs) note("A part that wasn't used was kept: ${kept.trimStartMs}")
        }
        finish()
    }

    @Test
    fun p_timeline() = Phone("timeline").run {
        clear()
        val run = design("photo_1.jpg", "photo_2.jpg", "photo_3.jpg", "photo_4.jpg", "song_long.m4a") { a ->
            val photos = a.dropLast(1)
            CarouselMaker.photosToReel(photos + photos, a.last(), now + 1, name = "Long reel", part = com.insula.gramtools.core.model.SongPart(20_000, 52_000))
        }
        fun times(p: Project) = p.layers.map { (it.animation?.startMs ?: 0L) to it.animation?.endMs }
        step("marks") {
            open()
            home("Long reel")
            Thread.sleep(2_500)
            show("marks")
            listOf("Animate" to true, "Music" to true, "Background" to false).forEach { (t, on) ->
                if (find(t, 1_000L) != null && (state(t) == "In use") != on) note("$t says \"${state(t)}\"")
            }
        }
        /** The moment shown, in ms: the tracks' own clock, still ("0:04.33") or running ("0:04.3"). */
        fun at(): Long? = device.findObjects(By.text(Pattern.compile("\\d+:\\d\\d\\.\\d+"))).firstNotNullOfOrNull { o -> runCatching { o.text }.getOrNull() }?.let { t -> Math.round(t.substringBefore(':').toLong() * 60_000.0 + t.substringAfter(':').toDouble() * 1000) }
        step("scroll") {
            tap("Timeline")
            Thread.sleep(2_000)
            show("opened")
            expect("Photos (8)")
            findStarting("Slide the tracks") ?: note("The tip isn't shown")
            repeat(4) { find("Dismiss tip", 800L)?.let { o -> runCatching { o.click() }; Thread.sleep(500) } }
            val track = findStarting("Track: Photos")?.visibleBounds ?: error("No row of photos")
            val before = at()
            val was = times(saved(run.id) { true })
            repeat(2) { slide(track.right * 8 / 10 to track.centerY(), track.right * 4 / 10 to track.centerY() + 25) }
            Thread.sleep(1_500)
            val on = at()
            log("Sliding the tracks went from $before to $on")
            if (before == null || on == null || on < before + 5_000L) note("The tracks don't slide: $before to $on")
            if (times(saved(run.id) { true }) != was) note("Sliding moved a photo: ${times(saved(run.id) { true })}")
            show("scrolled")
            // A frame at a time, there and back, and many while it's held.
            tap("Forward one frame")
            val next = at()
            tap("Back one frame")
            log("A frame on from $on is $next, and back ${at()}")
            if (next == null || on == null || next - on !in 10L..50L) note("A frame on from $on is $next")
            find("Forward one frame")?.let { longPress(it) }
            val far = at()
            if (far == null || on == null || far - on < 100L) note("Holding it goes from $on to $far")
            // The small one of the whole design: a tap goes there.
            val map = findStarting("The whole design")?.visibleBounds ?: error("The whole design isn't shown")
            device.click(map.left + map.width() * 3 / 4, map.centerY())
            Thread.sleep(800)
            log("Three quarters along is ${at()}")
            if (at()?.let { it in 23_000L..25_000L } != true) note("Three quarters of 32 s along is ${at()}")
            tap("Zoom out")
            tap("Zoom out")
            show("all")
            tap("Zoom in")
            tap("Zoom in")
            repeat(5) { slide(track.right * 4 / 10 to track.centerY(), track.right * 9 / 10 to track.centerY()) }
            Thread.sleep(1_000)
            if (at() != 0L) note("It doesn't slide back to the start: ${at()}")
        }
        step("trim and move") {
            val track = findStarting("Track: Photos")?.visibleBounds ?: error("No row of photos")
            val was = times(saved(run.id) { true })
            val order = saved(run.id) { true }.layers.map { it.id }
            // At the start, with 0 s in the middle of the track and 17.6 s from side to side (four photos of 4.4 s).
            val x = { ms: Long -> track.centerX() + (track.width() * ms / 17_600L).toInt() }
            device.click(x(2_000), track.centerY())
            Thread.sleep(800)
            show("picked")
            slide(x(4_300) to track.centerY(), x(3_000) to track.centerY())
            val trimmed = times(saved(run.id) { times(it) != was })
            log("Trimmed: $was to $trimmed")
            val by = (was[0].second ?: 0L) - (trimmed[0].second ?: 0L)
            if (by !in 600L..2_200L) note("The first photo is $by ms shorter")
            if (trimmed.zip(was).drop(1).any { (a, b) -> kotlin.math.abs(b.first - a.first - by) > 5L }) note("The photos after it didn't move along")
            show("trimmed")
            // Held, then dragged onto the one before it: the second photo becomes the first, and the times stay whole.
            val during = showLater("held", 1_500L)
            device.drag(x(5_500), track.centerY(), x(1_200), track.centerY(), 400)
            during.join()
            Thread.sleep(800)
            val after = saved(run.id) { p -> p.layers.map { it.id } != order }
            log("Held and dragged: ${after.layers.map { order.indexOf(it.id) }}, ${times(after)}")
            if (after.layers.map { order.indexOf(it.id) } != listOf(1, 0, 2, 3, 4, 5, 6, 7)) note("The order is ${after.layers.map { order.indexOf(it.id) }}")
            if (times(after).zipWithNext().any { (a, b) -> (a.second ?: 0L) - b.first !in 0L..500L }) note("There's a gap: ${times(after)}")
            expect("Photos (8)")
            show("moved")
            tap("Undo")
            tap("Undo")
            Thread.sleep(1_500)
            if (times(saved(run.id) { times(it) == was }) != was) note("Undo didn't put it back")
        }
        step("the sound plays on") {
            // The playhead goes with the sound, which is never put back while it plays.
            fun play(name: String, seconds: Int, lengthMs: Long) {
                val whole = "%02d.%d total".format(lengthMs / 1000, lengthMs / 100 % 10)
                val before = com.insula.gramtools.core.media.MediaPlayback.corrections
                val from = at()
                tap("Play")
                val t0 = System.currentTimeMillis()
                Thread.sleep(2_000)
                val a = at()
                val ta = System.currentTimeMillis()
                Thread.sleep(seconds * 1000L)
                val b = at()
                val tb = System.currentTimeMillis()
                // What's beside the time stays where it is, whatever the digits.
                val beside = (0 until 8).mapNotNull { Thread.sleep(130); runCatching { findStarting("0:$whole", 300L)?.visibleBounds?.left }.getOrNull() }.distinct()
                if (beside.size > 1) note("$name: the row moves with the time: $beside")
                tap("Pause")
                val put = com.insula.gramtools.core.media.MediaPlayback.corrections - before
                log("$name: from $from, at $a after ${ta - t0} ms, then ${if (a != null && b != null) Math.floorMod(b - a, lengthMs) else null} ms in ${tb - ta} ms; put back $put times")
                if (put > 2) note("$name: the sound was put back $put times in $seconds s")
                // Going round to the start waits for the song each time.
                if (a != null && b != null && b > a && kotlin.math.abs((b - a) - (tb - ta)) > 900L) note("$name: the playhead went ${b - a} ms in ${tb - ta} ms")
            }
            play("Photos and a song", 9, 32_000L)
            back()
            back()
            reel()
            open()
            home("Trip reel")
            Thread.sleep(2_500)
            tap("Timeline")
            Thread.sleep(1_000)
            play("Clips and a song", 6, 12_000L)
        }
        finish()
    }

    /** Photos to Reel from shared photos: they show, go to another place, and the Reel plays them in that order. */
    @Test
    fun q_photos() = Phone("photos").run {
        clear()
        open()
        val names = listOf("photo_1.jpg", "photo_2.jpg", "photo_3.jpg", "photo_4.jpg")
        val files = names.map { n -> java.security.MessageDigest.getInstance("SHA-256").digest(ownFile(n)).joinToString("") { "%02x".format(it) } }
        step("order") {
            val uris = names.map { inGallery(it, "image/jpeg") }
            context.startActivity(
                Intent(Intent.ACTION_SEND_MULTIPLE).setPackage(Phone.PACKAGE).setType("*/*")
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
            Thread.sleep(2_500)
            tap("Reel")
            Thread.sleep(2_500)
            expect("4 photos")
            expect("Add a song")
            show("picked")
            val first = find("Photo 1 of 4")?.visibleBounds ?: error("The photos don't show")
            val third = find("Photo 3 of 4")?.visibleBounds ?: error("The third photo doesn't show")
            // Held, then dragged: the first goes to the third's place.
            val during = showLater("held", 1_500L)
            device.drag(first.centerX(), first.centerY(), third.centerX(), third.centerY(), 400)
            during.join()
            Thread.sleep(1_000)
            show("moved")
            tap("Photo 4 of 4")
            expect("4 of 4")
            show("big")
            tap("Move earlier")
            expect("3 of 4")
            // One filter on all, and another on just this one.
            tap("Bright")
            show("big-bright")
            tap("Close")
            tap("Remove photo 1")
            expect("3 photos")
            scrollDown()
            show("mixed-filters")
            tap("Warm")
            Thread.sleep(800)
            show("all-warm")
            // A song from the phone's own, heard first; its chorus is the part suggested.
            songOnPhone("song_chorus.m4a")
            tap("Add a song")
            expect("Pick a song")
            show("songs-ask")
            tap("Show my songs")
            // The phone's own question: nothing else is touched while it's up, since that would close it.
            val yes = device.wait(androidx.test.uiautomator.Until.findObject(By.res(Pattern.compile(".*permission_allow_button"))), 20_000L)
            showNow("songs-question")
            if (yes == null) note("The phone didn't ask about its songs") else yes.click()
            Thread.sleep(1_000)
            expect("Song with a chorus", 10_000L)
            show("songs")
            tap("Play")
            Thread.sleep(1_500)
            if (find("Pause", 3_000L) == null) note("The song isn't heard in the list")
            show("songs-playing")
            tap("Song with a chorus")
            expect("Choose the part that plays", 15_000L)
            if (findStarting("\u2605 Best part", 40_000L) == null) note("No best part was found")
            Thread.sleep(1_500)
            show("suggested")
            log("Suggested: ${state("Song, up close")}")
            tap("Use this part")
            show("with-song")
            tap("Create Reel")
            Thread.sleep(4_000)
            show("reel")
            // 2 3 1 4, then 2 3 4 1, then without the first: 3 4 1.
            val made = container.storage.list().mapNotNull { (container.storage.load(it.id) as? com.insula.gramtools.core.storage.LoadResult.Loaded)?.project }.singleOrNull() ?: error("No Reel was made")
            val order = made.layers.filterIsInstance<com.insula.gramtools.core.model.ImageNode>().map { files.indexOf(it.assetId) + 1 }
            log("The Reel plays photos $order")
            if (order != listOf(3, 4, 1)) note("The Reel plays photos $order, not 3, 4, 1")
            val filters = made.layers.filterIsInstance<com.insula.gramtools.core.model.ImageNode>().map { it.filter?.id }
            if (filters != listOf("warm", "warm", "warm")) note("The photos have the filters $filters, not Warm")
            // The chorus comes in at 16 s and again at 48 s.
            val from = made.audio.firstOrNull()?.trimStartMs ?: -1L
            log("The song plays from $from ms")
            if (kotlin.math.abs(from - 16_000L) > 400L && kotlin.math.abs(from - 48_000L) > 400L) note("The song starts at $from ms, not with its chorus")
            // Another design can use it again without looking for it.
            tool("Music")
            tap("Change song")
            expect("Used before")
            show("songs-used")
            tap("Close")
        }
        finish()
    }

    /**
     * How long the app's own work on each frame takes while things glide: a frame that takes over
     * 16 ms can't be on time at 60 a second. The graphics part isn't counted (this phone draws with
     * its processor), so the numbers compare one version with another rather than tell how a real one
     * feels. The design is a full one: ten photos, each with a shadow, most with words over them.
     */
    @Test
    fun r_motion() = Phone("motion").run {
        clear()
        design("photo_1.jpg", "photo_2.jpg", "photo_3.jpg", "photo_4.jpg") { a ->
            val many = List(10) { i -> a[i % a.size] }
            val p = CarouselMaker.photoDump(many, CarouselAspect.PORTRAIT, 1, now, name = "Holiday")
            val words = BuiltInTemplates.all.first { it.build().slides.size > 1 }.build().layers.filterIsInstance<com.insula.gramtools.core.model.TextNode>()
            p.copy(
                timeline = p.timeline.copy(durationMs = 10_000L),
                layers = p.layers.map { n -> (n as? com.insula.gramtools.core.model.ImageNode)?.copy(shadow = com.insula.gramtools.core.model.Shadow(com.insula.gramtools.core.model.Color.fromHex("#FF000000"))) ?: n } +
                    ((0 until 4) + (6 until 10)).flatMap { s -> words.take(3).mapIndexed { i, w -> w.copy(id = com.insula.gramtools.core.model.newId(), transform = com.insula.gramtools.core.model.Transform(com.insula.gramtools.core.model.Animatable(com.insula.gramtools.core.model.Vec2(540f + s * 1080f, 300f + i * 300f)))) } },
            )
        }
        open()
        val times = java.util.Collections.synchronizedList(mutableListOf<List<Double>>())
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, m, _ ->
            times += listOf(
                android.view.FrameMetrics.INPUT_HANDLING_DURATION, android.view.FrameMetrics.ANIMATION_DURATION,
                android.view.FrameMetrics.LAYOUT_MEASURE_DURATION, android.view.FrameMetrics.DRAW_DURATION, android.view.FrameMetrics.SYNC_DURATION,
            ).map { m.getMetric(it) / 1_000_000.0 }
        }
        val worker = android.os.HandlerThread("frames").apply { start() }
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync {
            androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).first().window.addOnFrameMetricsAvailableListener(listener, android.os.Handler(worker.looper))
        }
        fun during(name: String, act: () -> Unit) {
            Thread.sleep(700)
            times.clear()
            act()
            Thread.sleep(900)
            val all = times.toList()
            val t = all.map { it.sum() }.sorted()
            if (t.isEmpty()) note("Nothing moved during $name")
            else {
                log("MOTION %-16s %3d frames, half under %5.1f ms, 9 in 10 under %5.1f, longest %5.1f, %d over 16".format(name, t.size, t[t.size / 2], t[t.size * 9 / 10], t.last(), t.count { it > 16 }))
                // Each frame's composing, placing and drawing, in the order they came.
                log("FRAMES $name: " + all.take(40).joinToString(" ") { "%.0f/%.0f/%.0f".format(it[1], it[2], it[3]) })
            }
        }
        step("glide") {
            during("open a design") { home("Holiday") }
            Thread.sleep(2_000)
            device.click(device.displayWidth / 2, device.displayHeight * 42 / 100)
            Thread.sleep(800)
            repeat(4) { i ->
                during("open a panel $i") { tool("Adjust") }
                during("close it $i") { tool("Adjust") }
            }
            repeat(3) { i ->
                during("timeline in $i") { tap("Timeline") }
                during("timeline out $i") { tap("Timeline") }
            }
            during("back home") { back(); back() }
        }
        // What the app's main thread is doing meanwhile, looked at every other millisecond.
        step("why") {
            open()
            home("Holiday")
            Thread.sleep(2_500)
            device.click(device.displayWidth / 2, device.displayHeight * 42 / 100)
            Thread.sleep(800)
            tool("Adjust")
            tool("Adjust")
            val main = android.os.Looper.getMainLooper().thread
            fun watch(name: String, act: () -> Unit) {
                val seen = HashMap<String, Int>()
                val inside = HashMap<String, Int>()
                var on = true
                var busy = 0
                val watcher = Thread {
                    while (on) {
                        val st = main.stackTrace
                        if (st.isNotEmpty() && st[0].methodName != "nativePollOnce") {
                            busy++
                            fun name(e: StackTraceElement) = e.className.substringAfterLast('.') + "." + e.methodName + ":" + e.lineNumber
                            st.filter { it.className.startsWith("com.insula") }.take(2).joinToString(" < ") { name(it) }.ifEmpty { "-" }.let { seen[it] = (seen[it] ?: 0) + 1 }
                            st.map { it.className.substringAfterLast('.').substringBefore('$') + "." + it.methodName }.distinct().forEach { inside[it] = (inside[it] ?: 0) + 1 }
                        }
                        Thread.sleep(2)
                    }
                }.apply { start() }
                repeat(4) { act(); Thread.sleep(700) }
                on = false
                watcher.join()
                log("WHY $name: $busy looks")
                seen.entries.sortedByDescending { it.value }.take(22).forEach { log("WHY   ${it.value} ${it.key}") }
                inside.entries.sortedByDescending { it.value }.take(70).chunked(7).forEach { c -> log("WHY   in: " + c.joinToString(" ") { "${it.key}=${it.value}" }) }
            }
            watch("panel") { tool("Adjust") }
            watch("timeline") { tap("Timeline") }
        }
        finish()
    }

    /** Back closes what's open before it leaves, hidden clips are silent, a still design's layer copies from Timeline, and a long row of clips plays. */
    @Test
    fun s_steady() = Phone("steady").run {
        clear()
        dump()
        fun editor(after: String) {
            if (find("Timeline", 3_000L) == null) error("Back left the design with $after open")
        }
        step("back") {
            open()
            home("Holiday")
            Thread.sleep(2_500)
            device.click(device.displayWidth * 15 / 100, device.displayHeight * 42 / 100)
            Thread.sleep(800)
            tool("Adjust")
            expect("Brightness")
            back()
            editor("Adjust")
            // A slow phone takes a moment to say that it has gone.
            Thread.sleep(1_500)
            if (find("Brightness", 500L) != null) note("Back didn't close Adjust")
            show("back-panel")
            tool("Crop")
            back()
            editor("Crop")
            if (find("Cancel", 500L) != null) note("Back didn't leave Crop")
            tap("Timeline")
            back()
            editor("Timeline")
            show("back-timeline")
            back()
            if (find("Photo dump", 6_000L) == null) note("Back doesn't leave the design once nothing is open")
        }
        step("copy in Timeline") {
            val still = design("photo_1.jpg", "photo_3.jpg") { CarouselMaker.photoDump(it, CarouselAspect.PORTRAIT, 1, now + 3, name = "Stills") }
            if (still.timeline.durationMs != 0L) note("Photos alone have a length: ${still.timeline.durationMs}")
            open()
            home("Stills")
            Thread.sleep(2_500)
            device.click(device.displayWidth * 15 / 100, device.displayHeight * 42 / 100)
            Thread.sleep(800)
            tap("Timeline")
            tap("Duplicate")
            saved(still.id) { it.layers.size == still.layers.size + 1 }
            show("copied")
        }
        step("the photo you see") {
            val trip = reel("photo_1.jpg", "photo_2.jpg", "photo_3.jpg")
            open()
            home("Trip reel")
            Thread.sleep(2_500)
            show("reel-opened")
            device.click(device.displayWidth / 2, device.displayHeight * 42 / 100)
            Thread.sleep(800)
            tool("Filters")
            tap("Vivid")
            val now = saved(trip.id) { p -> p.layers.any { (it as? com.insula.gramtools.core.model.ImageNode)?.filter != null } }
            val which = now.layers.indexOfFirst { (it as? com.insula.gramtools.core.model.ImageNode)?.filter != null }
            show("reel-first-vivid")
            if (which != 0) note("The filter went on photo ${which + 1}, not the first one that's seen")
        }
        step("hidden clips") {
            val hidden = reel("clip_a.mp4", "photo_1.jpg", "clip_b.mp4").let { r ->
                r.copy(layers = r.layers.map { n -> (n as? com.insula.gramtools.core.model.ImageNode)?.takeIf { it.video != null }?.copy(hidden = true) ?: n })
            }
            made("hidden", hidden) { container.exporter.exportVideo(hidden, VideoRequest(listOf(0), options = quick), Destination.SHARE) }.forEach { f ->
                val loud = loudness(f)
                log("Loudness with its clips hidden: $loud")
                if (loud > 5) note("Hidden clips are heard in the video")
            }
        }
        step("many clips") {
            val many = reel(*Array(16) { if (it % 2 == 0) "clip_a.mp4" else "clip_b.mp4" }).let { container.storage.save(it.copy(name = "Many clips")) }
            log("${many.layers.size} clips, ${many.timeline.durationMs} ms")
            open()
            home("Many clips")
            Thread.sleep(2_500)
            tap("Play")
            var empty = 0
            var looks = 0
            repeat(4) { i ->
                // Every half second: a clip that isn't ready in time would show as an empty grey box.
                repeat(8) {
                    Thread.sleep(300)
                    val b = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return@repeat
                    val seen = (2..8).map { k -> b.getPixel(b.width * k / 10, b.height * 45 / 100) }.distinct()
                    val grey = seen.singleOrNull()?.let { p -> listOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF).let { it.max() - it.min() < 12 } } == true
                    if (grey) empty++
                    looks++
                }
                showNow("many-$i")
            }
            log("$empty of $looks looks at the playing clips were empty")
            if (empty > 0) note("A clip showed as an empty box in $empty of $looks looks")
            picture("many-playing")
        }
        finish()
    }

    @Test
    fun n_hdr() = Phone("hdr").run {
        clear()
        open()
        val list = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
        val each = 1_000L
        lateinit var clips: List<com.insula.gramtools.core.model.ImageNode>
        val row = design(*charts.toTypedArray()) { a ->
            val base = CarouselMaker.photosToReel(listOf(a.first()), null, now + 11, name = "HDR one by one")
            clips = a.mapIndexed { i, asset ->
                (CarouselMaker.photosToReel(listOf(asset), null, now).layers.single() as com.insula.gramtools.core.model.ImageNode).let { n ->
                    n.copy(id = "part-$i", animation = com.insula.gramtools.core.model.LayerAnimation(startMs = i * each, endMs = if (i == a.lastIndex) null else (i + 1) * each))
                }
            }
            base.copy(layers = clips, timeline = base.timeline.copy(durationMs = each * a.size), assets = a.associateBy { it.id })
        }
        row.assets.values.forEach { a ->
            val x = android.media.MediaExtractor().apply { setDataSource(File(container.storage.assetsDir(row.id), a.fileName).path) }
            val f = x.getTrackFormat(0)
            log("${f.getString("mime")} transfer ${runCatching { f.getInteger("color-transfer") }.getOrNull()}: ${list.findDecoderForFormat(f)}")
            x.release()
        }
        fun frame(file: File, ms: Long): android.graphics.Bitmap = MediaMetadataRetriever().run {
            setDataSource(file.path)
            requireNotNull(getFrameAtTime(ms * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)).copy(android.graphics.Bitmap.Config.ARGB_8888, false).also { release() }
        }
        val full = listOf(0f, 0f, 1f, 1f)
        // This phone's decoder rounds ten bits to eight, which is coarse for PQ.
        fun near(chart: String) = if ("pq" in chart) 18 else 12
        step("one after another") {
            made("hdr-row", row) { container.exporter.exportVideo(row, VideoRequest(listOf(0), options = quick), Destination.SHARE) }.firstOrNull()?.let { f ->
                charts.forEachIndexed { i, n -> compare("$n on its own", chartIn(frame(f, i * each + each / 2), full), near(n)) }
            }
        }
        step("together") {
            // All four at once, one in each quarter.
            val (w, h) = row.slideSize.width / 2f to row.slideSize.height / 2f
            val grid = row.copy(
                timeline = row.timeline.copy(durationMs = 1_500L),
                layers = clips.mapIndexed { i, n ->
                    n.copy(
                        animation = null, size = com.insula.gramtools.core.model.Size(w, h),
                        transform = com.insula.gramtools.core.model.Transform(position = com.insula.gramtools.core.model.Animatable(com.insula.gramtools.core.model.Vec2(w * (0.5f + i % 2), h * (0.5f + i / 2)))),
                    )
                },
            )
            val began = System.currentTimeMillis()
            made("hdr-collage", grid) { container.exporter.exportVideo(grid, VideoRequest(listOf(0), options = quick), Destination.SHARE) }.firstOrNull()?.let { f ->
                log("The collage took ${System.currentTimeMillis() - began} ms")
                val b = frame(f, 700L)
                charts.forEachIndexed { i, n -> compare("$n in a collage", chartIn(b, listOf(0.5f * (i % 2), 0.5f * (i / 2), 0.5f, 0.5f)), near(n)) }
            }
        }
        step("a clip this phone can't read") {
            val none = design("chart_hevc10.mp4") { a -> CarouselMaker.photosToReel(a, null, now + 12, name = "Unreadable") }
            val before = container.exporter.state.value
            container.exporter.exportVideo(none, VideoRequest(listOf(0), options = quick), Destination.SHARE)
            val end = runBlocking { withTimeout(120_000L) { container.exporter.state.first { it !== before && (it is ExportState.Finished || it is ExportState.Failed) } } }
            log("Ten-bit HEVC, which this phone can't read: $end")
            if (list.findDecoderForFormat(android.media.MediaExtractor().run { setDataSource(File(container.storage.assetsDir(none.id), none.assets.values.first().fileName).path); getTrackFormat(0) }) == null && end !is ExportState.Failed) note("It was saved as an empty box")
        }
        step("photo") {
            // Covers and photos of a moment have the video's colours.
            charts.forEachIndexed { i, n ->
                val b = requireNotNull(runBlocking { container.exporter.previews(row, i * each + each / 2, 540) }.first())
                compare("$n as a photo", chartIn(b, full), near(n))
            }
        }
        finish()
    }

    /** Design [id] as it's saved, once [ready] is true of it. */
    private fun Phone.saved(id: String, ready: (Project) -> Boolean): Project {
        repeat(50) {
            (container.storage.load(id) as? com.insula.gramtools.core.storage.LoadResult.Loaded)?.project?.takeIf(ready)?.let { return it }
            Thread.sleep(300)
        }
        error("The change wasn't saved")
    }

    /** How loud [file]'s sound is on average, 0 to 32767. */
    private fun loudness(file: File): Int {
        val from = android.media.MediaExtractor()
        from.setDataSource(file.path)
        val track = (0 until from.trackCount).firstOrNull { from.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return 0
        from.selectTrack(track)
        val format = from.getTrackFormat(track)
        val codec = android.media.MediaCodec.createDecoderByType(requireNotNull(format.getString(android.media.MediaFormat.KEY_MIME)))
        codec.configure(format, null, null, 0)
        codec.start()
        val info = android.media.MediaCodec.BufferInfo()
        var sum = 0L
        var count = 0L
        var fed = false
        var idle = 0
        while (idle < 300) {
            if (!fed) codec.dequeueInputBuffer(10_000L).takeIf { it >= 0 }?.let { i ->
                val n = from.readSampleData(requireNotNull(codec.getInputBuffer(i)), 0)
                fed = n < 0
                codec.queueInputBuffer(i, 0, n.coerceAtLeast(0), from.sampleTime.coerceAtLeast(0L), if (fed) android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                if (!fed) from.advance()
            }
            val o = codec.dequeueOutputBuffer(info, 10_000L)
            if (o < 0) {
                idle++
                continue
            }
            idle = 0
            val heard = requireNotNull(codec.getOutputBuffer(o)).order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
            repeat(info.size / 2) { sum += kotlin.math.abs(heard.get(it).toInt()) }
            count += info.size / 2
            codec.releaseOutputBuffer(o, false)
            if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        codec.stop()
        codec.release()
        from.release()
        return if (count == 0L) 0 else (sum / count).toInt()
    }

    private fun Phone.made(name: String, project: Project, start: () -> Unit): List<File> {
        val before = container.exporter.state.value
        start()
        val end = runBlocking { withTimeout(300_000L) { container.exporter.state.first { it !== before && (it is ExportState.Finished || it is ExportState.Failed) } } }
        if (end is ExportState.Failed) {
            note("$name failed: ${end.message}")
            return emptyList()
        }
        end as ExportState.Finished
        end.warning?.let { note("$name: $it") }
        return end.files.map { f -> f.copyTo(File(pictures, "export-$name-${f.name.replace(' ', '_')}"), overwrite = true) }
    }

    /** Puts one of the test's songs among the phone's own, as a download would. */
    private fun Phone.songOnPhone(name: String) {
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "phone-test-$now-$name")
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
        }))
        requireNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(ownFile(name)) }
        Thread.sleep(2_000)
    }

    private fun Phone.inGallery(name: String, mime: String): Uri {
        val video = mime.startsWith("video")
        val to = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val uri = requireNotNull(context.contentResolver.insert(to, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "phone-test-$now-$name")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
        }))
        requireNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(ownFile(name)) }
        return uri
    }
}
