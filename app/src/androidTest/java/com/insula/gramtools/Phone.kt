package com.insula.gramtools

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.insula.gramtools.core.media.ClipProbe
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.render.ImageDecoding
import com.insula.gramtools.core.storage.AssetStore
import com.insula.gramtools.core.render.Thumbnails
import java.io.File
import java.util.regex.Pattern

/**
 * GramTools driven from outside, as a person would, on a real or virtual phone: taps by the words on
 * screen, pictures of every screen kept in [pictures], and a check that no words are drawn on top of
 * each other. A step that fails is noted and the tour goes on; [finish] fails the test with all of them.
 */
class Phone(private val tour: String) {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context: Context = instrumentation.targetContext
    private val ownAssets = instrumentation.context.assets
    val device: UiDevice = UiDevice.getInstance(instrumentation)
    val container: AppContainer get() = (context.applicationContext as GramToolsApp).container
    val pictures = File(context.getExternalFilesDir(null), "phone-test").apply { mkdirs() }
    private val problems = mutableListOf<String>()
    private var shots = 0
    private val allInLog = InstrumentationRegistry.getArguments().getString("pictures") == "log"

    init {
        // A playing design never goes idle, so steps wait for what they need instead.
        Configurator.getInstance().waitForIdleTimeout = 300L
    }

    fun open() {
        val intent = requireNotNull(context.packageManager.getLaunchIntentForPackage(PACKAGE))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        check(device.wait(Until.hasObject(By.text("GramTools")), 30_000L)) { "GramTools didn't open" }
    }

    /** Everything the app has kept is removed, so each tour starts as on a new phone. */
    fun clear() {
        container.storage.list().forEach { container.storage.delete(it.id) }
        container.storage.emptyTrash()
    }

    // --- Finding and tapping ---

    /** The test's own copy of what's on screen can go stale after a design has played: it's asked for afresh. */
    private fun refresh() {
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
    }

    /** Everything the app reports in the bottom of the screen, seen or not, with where it is: for the log. */
    private fun bottom(): String {
        val from = device.displayHeight * 65 / 100
        val lines = mutableListOf<String>()
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?, deep: Int) {
            if (n == null || lines.size > 80) return
            val r = Rect().also { n.getBoundsInScreen(it) }
            if (r.bottom > from) {
                val said = (n.text ?: n.contentDescription ?: n.className)?.toString()?.replace('\n', ' ')?.takeLast(24)
                lines += "    " + ".".repeat(deep) + "$said ${r.toShortString()}" + (if (n.isVisibleToUser) "" else " unseen") + (if (n.isScrollable) " scrolls" else "") + " ${n.childCount}"
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), deep + 1)
        }
        walk(instrumentation.uiAutomation.rootInActiveWindow, 0)
        return lines.joinToString("\n")
    }

    fun find(words: String, waitMs: Long = 6_000L): UiObject2? {
        val end = System.currentTimeMillis() + waitMs
        while (true) {
            (device.findObject(By.text(words)) ?: device.findObject(By.desc(words)))?.let { return it }
            if (System.currentTimeMillis() > end) return null
            refresh()
            Thread.sleep(100)
        }
    }

    fun findStarting(words: String, waitMs: Long = 6_000L): UiObject2? {
        val p = Pattern.compile(Pattern.quote(words) + ".*", Pattern.DOTALL)
        val end = System.currentTimeMillis() + waitMs
        while (true) {
            (device.findObject(By.text(p)) ?: device.findObject(By.desc(p)))?.let { return it }
            if (System.currentTimeMillis() > end) return null
            refresh()
            Thread.sleep(100)
        }
    }

    /** Taps what says [words], scrolling down to it when it's further on. */
    fun tap(words: String, waitMs: Long = 4_000L): Boolean {
        repeat(4) { i ->
            val o = find(words, if (i == 0) waitMs else 700L)
            if (o != null && runCatching { !o.visibleBounds.isEmpty }.getOrDefault(false)) {
                val ok = runCatching { o.click() }.isSuccess
                Thread.sleep(700)
                if (ok) return true
            }
            scrollDown()
        }
        note("couldn't find \"$words\" to tap")
        return false
    }

    fun scrollDown() {
        device.swipe(device.displayWidth / 2, device.displayHeight * 7 / 10, device.displayWidth / 2, device.displayHeight * 3 / 10, 20)
        Thread.sleep(500)
    }

    /** Taps a tool in the editor's bottom toolbar, moving along it to find it. */
    fun tool(words: String): Boolean {
        fun along(from: Int, to: Int) {
            val y = device.displayHeight * 93 / 100
            // Slowly, so it doesn't keep rolling: a tap on a rolling toolbar only stops it.
            device.swipe(device.displayWidth * from / 10, y, device.displayWidth * to / 10, y, 50)
            Thread.sleep(700)
        }
        repeat(12) { i ->
            if (find(words, 400L) != null && press { find(words, 1_000L) }) {
                Thread.sleep(900)
                return true
            }
            // From wherever it is back to the start first, then along.
            if (i < 4) along(2, 9) else along(8, 3)
        }
        android.util.Log.w(TAG, "  at the bottom, ${device.displayWidth} by ${device.displayHeight}:")
        bottom().lines().forEach { android.util.Log.w(TAG, it) }
        note("couldn't find the tool \"$words\"")
        error("The toolbar can't be used")
    }

    /** Taps what [found] finds once it has stopped moving. */
    private fun press(found: () -> UiObject2?): Boolean {
        var last: Rect? = null
        repeat(10) {
            val at = runCatching { found()?.visibleBounds }.getOrNull()
            if (at != null && !at.isEmpty && at == last) {
                device.click(at.centerX(), at.centerY())
                return true
            }
            last = at
            Thread.sleep(250)
        }
        return false
    }

    /** Opens the design called [name] from Home, or holds it for its menu ([hold]), scrolling down to it. */
    fun home(name: String, hold: Boolean = false) {
        repeat(6) {
            if (findStarting(name, 700L) != null) {
                Thread.sleep(700)
                val at = runCatching { findStarting(name)?.visibleBounds }.getOrNull()
                if (at != null && !at.isEmpty) {
                    if (hold) device.swipe(at.centerX(), at.centerY(), at.centerX(), at.centerY(), 160) else device.click(at.centerX(), at.centerY())
                    Thread.sleep(700)
                    return
                }
            }
            scrollDown()
        }
        note("$name isn't on Home")
    }

    /** For the log: something measured, not a problem. */
    fun log(words: String) {
        android.util.Log.i(TAG, "$tour: $words")
    }

    fun longPress(o: UiObject2) {
        val c = o.visibleCenter
        device.swipe(c.x, c.y, c.x, c.y, 160)
        Thread.sleep(700)
    }

    fun back() {
        device.pressBack()
        Thread.sleep(800)
    }

    /** What a screen reader says about the state of what's called [words] ("In use", "Starts at 0:20.0"), or null. */
    fun state(words: String): String? {
        refresh()
        // A button's name can be on a node of its own inside it: the state is then the button's.
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?, over: CharSequence?): String? {
            if (n == null || android.os.Build.VERSION.SDK_INT < 30) return null
            val own = n.stateDescription
            if (n.contentDescription?.startsWith(words) == true) (own ?: over)?.let { return it.toString() }
            for (i in 0 until n.childCount) walk(n.getChild(i), own)?.let { return it }
            return null
        }
        return walk(instrumentation.uiAutomation.rootInActiveWindow, null)
    }

    /** One finger along [points] without lifting, [msEach] between one and the next. */
    fun slide(vararg points: Pair<Int, Int>, msEach: Int = 250) {
        device.swipe(points.map { (x, y) -> android.graphics.Point(x, y) }.toTypedArray(), msEach / 5)
        Thread.sleep(600)
    }

    fun expect(words: String, waitMs: Long = 6_000L): Boolean = (find(words, waitMs) != null).also { if (!it) note("\"$words\" isn't on screen") }

    // --- Pictures and checks ---

    /** A picture of the screen, with a check that it's still GramTools and nothing overlaps. */
    fun picture(name: String, overlaps: Boolean = true, shown: Boolean = false) {
        Thread.sleep(500)
        val file = "%s-%02d-%s".format(tour, ++shots, name)
        device.takeScreenshot(File(pictures, "$file.png"), 0.5f, 80)
        runCatching { device.dumpWindowHierarchy(File(pictures, "$file.xml")) }
        if (device.findObject(By.res("android", "aerr_close")) != null) note("GramTools stopped at $name")
        if (overlaps) overlapping().forEach { note("$name: $it") }
        if (allInLog && !shown) showNow(name)
    }

    /** [picture], and a small copy of it in the log too, in pieces: for where only the log can be read. */
    fun show(name: String) {
        picture(name, shown = true)
        small(name)
    }

    /** The small copy alone: for a question of the phone's own, over the app. */
    fun showNow(name: String) {
        runCatching { small(name) }
    }

    /** The small copy alone, [afterMs] from now, while something else goes on (a finger is down, say). */
    fun showLater(name: String, afterMs: Long): Thread = kotlin.concurrent.thread {
        Thread.sleep(afterMs)
        runCatching { small(name) }
    }

    private fun small(name: String) {
        val b = instrumentation.uiAutomation.takeScreenshot() ?: return
        val small = android.graphics.Bitmap.createScaledBitmap(b.copy(android.graphics.Bitmap.Config.ARGB_8888, false), 420, 420 * b.height / b.width, true)
        val bytes = java.io.ByteArrayOutputStream().also { small.compress(android.graphics.Bitmap.CompressFormat.WEBP_LOSSY, 45, it) }.toByteArray()
        val pieces = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP).chunked(3_000)
        pieces.forEachIndexed { i, p ->
            android.util.Log.i(TAG, "PICTURE $tour-$name ${i + 1}/${pieces.size} $p")
            Thread.sleep(15)
        }
    }

    /** Words drawn over other words, as "A over B". */
    private fun overlapping(): List<String> {
        val words = device.findObjects(By.pkg(PACKAGE).text(Pattern.compile(".+", Pattern.DOTALL))).mapNotNull { o ->
            runCatching { Triple(o.text.replace('\n', ' '), o.visibleBounds, o.className) }.getOrNull()
        }.filter { it.second.width() > 4 && it.second.height() > 4 }
        val found = mutableListOf<String>()
        for (i in words.indices) for (j in i + 1 until words.size) {
            val (a, ra) = words[i]
            val (b, rb) = words[j]
            // Home's button floats over the designs on purpose.
            if (a == "New design" || b == "New design") continue
            val both = Rect()
            if (!both.setIntersect(ra, rb)) continue
            // A row's own words lie inside it: only ones that cross each other's edges, or cover the same place.
            val small = minOf(ra.width() * ra.height(), rb.width() * rb.height())
            val share = both.width() * both.height() / small.toFloat()
            val nested = (ra.contains(rb) || rb.contains(ra)) && small * 1.6f < maxOf(ra.width() * ra.height(), rb.width() * rb.height())
            if (share > 0.3f && !nested) found += "\"${a.take(40)}\" is drawn over \"${b.take(40)}\""
        }
        return found
    }

    fun note(problem: String) {
        problems += problem
        android.util.Log.w(TAG, "$tour: $problem")
        // What was on screen then, for the log.
        // One by one: a word that has gone by the time it's read says nothing about the others.
        val words = runCatching {
            device.findObjects(By.pkg(PACKAGE).text(Pattern.compile(".+", Pattern.DOTALL))).mapNotNull { o -> runCatching { o.text.replace('\n', ' ').take(30) }.getOrNull() } +
                device.findObjects(By.pkg(PACKAGE).desc(Pattern.compile(".+", Pattern.DOTALL))).mapNotNull { o -> runCatching { "[" + o.contentDescription.take(24) + "]" }.getOrNull() }
        }
        words.exceptionOrNull()?.let { android.util.Log.w(TAG, "  the screen couldn't be read: $it") }
        val front = runCatching { device.currentPackageName }.getOrNull()
        if (front != PACKAGE) {
            val there = runCatching { device.findObjects(By.text(Pattern.compile(".+", Pattern.DOTALL))).map { it.text.take(30) }.take(20) }.getOrDefault(emptyList())
            android.util.Log.w(TAG, "  in front: $front: ${there.joinToString(" | ")}; windows: ${runCatching { instrumentation.uiAutomation.windows.joinToString { "${it.title}" } }.getOrNull()}")
        }
        // Nothing answers: what the app's main thread is busy with, three times, to tell a wait from a loop.
        if (words.getOrDefault(emptyList()).isEmpty()) repeat(3) {
            val at = android.os.Looper.getMainLooper().thread.stackTrace.take(45).joinToString("\n") { "    $it" }
            android.util.Log.w(TAG, "  main thread:\n$at")
            Thread.sleep(400)
        }
        // The rest of this step would only wait for an answer that doesn't come.
        if (words.getOrDefault(emptyList()).isEmpty()) error("GramTools stopped answering")
        android.util.Log.w(TAG, "  on screen: ${words.getOrDefault(emptyList()).distinct().take(70).joinToString(" | ")}")
        runCatching { device.takeScreenshot(File(pictures, "%s-%02d-problem-%d.png".format(tour, shots, problems.size)), 0.5f, 80) }
    }

    /** Runs [step], noting what it throws instead of stopping. */
    fun step(name: String, step: () -> Unit) {
        runCatching(step).onFailure {
            android.util.Log.e(TAG, "$tour: $name", it)
            problems += "$name: ${it.message}"
            if (it.message != "GramTools stopped answering") note("$name: ${it.javaClass.simpleName} ${it.message}")
        }
    }

    fun finish() {
        File(pictures, "$tour-problems.txt").writeText(problems.joinToString("\n"))
        if (problems.isNotEmpty()) throw AssertionError("$tour:\n" + problems.joinToString("\n"))
    }

    // --- Designs to look at ---

    /** One of the test's own photos, clips or its song, brought into [dir] as the app does. */
    fun asset(name: String, dir: File): Asset = ownAssets.open(name).use { input ->
        if (name.endsWith(".jpg")) {
            val s = AssetStore.import(input, dir)
            val i = requireNotNull(ImageDecoding.probe(File(dir, s.fileName)))
            Asset(id = s.sha256, type = AssetType.IMAGE, fileName = s.fileName, sha256 = s.sha256, width = i.width, height = i.height)
        } else {
            val f = AssetStore.importMedia(input, dir, name.substringAfterLast('.'))
            val i = requireNotNull(ClipProbe.probe(f)) { "This phone can't read $name" }
            Asset(
                id = f.nameWithoutExtension, type = if (i.hasVideo) AssetType.VIDEO else AssetType.AUDIO, fileName = f.name, sha256 = f.nameWithoutExtension,
                width = i.width, height = i.height, durationMs = i.durationMs, hasAudio = i.hasAudio,
            )
        }
    }

    /** Saves the design [make] makes from [names], with its files and picture. */
    fun design(vararg names: String, make: (List<Asset>) -> Project): Project {
        val dir = File(context.cacheDir, "phone-test-assets").apply { deleteRecursively(); mkdirs() }
        val project = make(names.map { asset(it, dir) })
        val to = container.storage.assetsDir(project.id).apply { mkdirs() }
        dir.listFiles().orEmpty().forEach { it.copyTo(File(to, it.name), overwrite = true) }
        val saved = container.storage.save(project)
        runCatching {
            Thumbnails.write(
                Thumbnails.render(
                    saved,
                    renderer = com.insula.gramtools.core.render.DocumentRenderer().apply {
                        fonts = container.typefaces
                        videos = com.insula.gramtools.core.media.SyncClipFrames(to)
                    },
                    images = com.insula.gramtools.core.render.SyncImageSource(to),
                ),
                container.storage.thumbnailFile(saved.id),
            )
        }.onFailure { note("No thumbnail for ${project.name}: $it") }
        return saved
    }

    fun ownFile(name: String): ByteArray = ownAssets.open(name).use { it.readBytes() }

    companion object {
        private const val TAG = "PhoneTest"
        const val PACKAGE = "com.insula.gramtools"
    }
}
