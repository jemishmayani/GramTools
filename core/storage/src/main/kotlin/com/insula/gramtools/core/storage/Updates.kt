package com.insula.gramtools.core.storage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A released version of GramTools: what's in it, and where to get it. */
@Serializable
data class AppRelease(
    val version: String,
    /** What's new, in plain lines. */
    val notes: String,
    /** The app file's own address, or the release's page when it has none. */
    val download: String,
    val bytes: Long = 0L,
)

/** Reading what the releases page says, and comparing versions. */
object Releases {
    private val VERSION = Regex("""v?(\d{1,6}(?:\.\d{1,6}){1,3})""")
    private val json = Json { ignoreUnknownKeys = true }

    /** True when version [candidate] came after [current] ("1.10.0" after "1.9.3"). */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate) ?: return false
        val b = numbers(current) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun numbers(version: String): List<Int>? =
        VERSION.matchEntire(version.trim())?.groupValues?.get(1)?.split('.')?.map { it.toInt() }

    /**
     * The release that [answer] (GitHub's answer about the newest release) describes. Null when it isn't a
     * version (a numbered test build), or has no address on GitHub: nothing else is ever opened.
     */
    fun parse(answer: String): AppRelease? {
        val o = runCatching { json.parseToJsonElement(answer) as? JsonObject }.getOrNull() ?: return null
        fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
        if ((o["draft"] as? JsonPrimitive)?.booleanOrNull == true || (o["prerelease"] as? JsonPrimitive)?.booleanOrNull == true) return null
        val version = o.text("tag_name")?.let { VERSION.matchEntire(it.trim()) }?.groupValues?.get(1) ?: return null
        val app = (o["assets"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .firstOrNull { it.text("name")?.endsWith(".apk", ignoreCase = true) == true && onGitHub(it.text("browser_download_url")) }
        val download = app?.text("browser_download_url") ?: o.text("html_url")?.takeIf(::onGitHub) ?: return null
        return AppRelease(version, plain(o.text("body").orEmpty()), download, (app?.get("size") as? JsonPrimitive)?.longOrNull?.coerceAtLeast(0L) ?: 0L)
    }

    private fun onGitHub(address: String?) = address != null && address.startsWith("https://github.com/") && address.none { it.isWhitespace() }

    /** Release notes without their marks: list dashes become dots, headings and bold are plain. */
    fun plain(notes: String): String = notes.lines()
        .map { line ->
            val t = line.trim()
            when {
                t.startsWith("#") -> t.trimStart('#').trim()
                t.startsWith("- ") || t.startsWith("* ") -> "• " + t.drop(2).trim()
                else -> t
            }.replace("**", "").replace("`", "")
        }
        .joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim().let { if (it.length > MAX_NOTES) it.take(MAX_NOTES).trimEnd() + "…" else it }

    private const val MAX_NOTES = 4_000
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    /** Nothing newer than what's on the phone. */
    data object UpToDate : UpdateState
    data class Found(val release: AppRelease) : UpdateState
    data class Failed(val why: String) : UpdateState
}

/** What came back from the releases page: [code] as web servers give it. */
class Fetched(val code: Int, val body: String)

/**
 * Asks the releases page whether there's a newer GramTools: when asked to, and once a day by itself
 * unless that's switched off. The question is the same for everyone and says nothing about the person,
 * the phone or the designs. Nothing is downloaded or installed here.
 */
class Updates(
    private val settings: AppSettings,
    /** The version on the phone. */
    val current: String,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val fetch: suspend () -> Fetched = { withContext(Dispatchers.IO) { get(LATEST) } },
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    private var job: Job? = null

    /** A newer version found earlier, for the note on Home: not one that was put off, or is on the phone by now. */
    val waiting: Flow<AppRelease?> = combine(settings.foundRelease, settings.releasePutOff) { found, putOff ->
        found?.takeIf { Releases.isNewer(it.version, current) && it.version != putOff }
    }

    /** The button: looks now, whatever was said before. */
    fun check() {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = UpdateState.Checking
            _state.value = look()
        }
    }

    /** Looks quietly when the last look was a day ago. A failure says nothing and is tried again next time. */
    fun checkDaily() {
        if (job?.isActive == true) return
        job = scope.launch {
            if (!settings.checkUpdates.first()) return@launch
            val last = settings.lastUpdateCheck.first()
            // A clock that was set back must not stop the checks for good.
            if (last != null && now() - last in 0 until DAY_MS) return@launch
            look()
        }
    }

    private suspend fun look(): UpdateState {
        val answer = try {
            // A phone whose connection is only just waking up fails the first time.
            try {
                fetch()
            } catch (e: IOException) {
                delay(RETRY_MS)
                fetch()
            }
        } catch (e: IOException) {
            return UpdateState.Failed("Couldn't reach the releases page. Check your connection and try again.")
        } catch (e: SecurityException) {
            return UpdateState.Failed("GramTools isn't allowed to use the internet on this phone.")
        }
        // No releases there (yet), or too many questions from this network in the last hour.
        if (answer.code == 404) return UpdateState.Failed("There's no release to compare with yet.")
        if (answer.code == 403 || answer.code == 429) return UpdateState.Failed("The releases page is busy. Try again in an hour.")
        if (answer.code != 200) return UpdateState.Failed("The releases page didn't answer. Try again later.")
        val release = Releases.parse(answer.body)?.takeIf { Releases.isNewer(it.version, current) }
        settings.markUpdateCheck(now(), release)
        return release?.let { UpdateState.Found(it) } ?: UpdateState.UpToDate
    }

    /** Waits for the look that's under way, if there is one. */
    suspend fun settled() {
        job?.join()
    }

    /** Forgets what the last look said, so Settings opens without it. */
    fun clear() {
        if (job?.isActive != true) _state.value = UpdateState.Idle
    }

    companion object {
        /** The newest full release. Test builds aren't it: they're marked as such on the page. */
        const val LATEST = "https://api.github.com/repos/jemishmayani/GramTools/releases/latest"
        const val DAY_MS = 24L * 60 * 60 * 1000
        private const val RETRY_MS = 2_000L
        private const val TIMEOUT_MS = 10_000
        private const val MAX_BYTES = 512 * 1024

        private fun get(address: String): Fetched {
            val c = URL(address).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = TIMEOUT_MS
                c.readTimeout = TIMEOUT_MS
                c.useCaches = false
                c.setRequestProperty("Accept", "application/vnd.github+json")
                // Instead of Android's own line, which names the phone.
                c.setRequestProperty("User-Agent", "GramTools")
                val code = c.responseCode
                if (code != 200) return Fetched(code, "")
                val out = ByteArrayOutputStream()
                c.inputStream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (out.size() + n > MAX_BYTES) throw IOException("The answer is too long")
                        out.write(buffer, 0, n)
                    }
                }
                return Fetched(code, out.toString("UTF-8"))
            } finally {
                c.disconnect()
            }
        }
    }
}
