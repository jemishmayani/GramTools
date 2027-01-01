package com.insula.gramtools.core.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleasesTest {
    private fun answer(tag: String = "v1.2.0", more: String = "", apk: String = "https://github.com/o/r/releases/download/v1.2.0/GramTools-1.2.0.apk") =
        """{"tag_name":"$tag","name":"GramTools","html_url":"https://github.com/o/r/releases/tag/$tag","draft":false,"prerelease":false,"body":"## New\n- **Faster**\n* `Neat`","assets":[{"name":"notes.txt","browser_download_url":"https://github.com/o/r/notes.txt","size":4},{"name":"GramTools-1.2.0.apk","browser_download_url":"$apk","size":2048}]$more}"""

    @Test
    fun versionsCompareByTheirNumbers() {
        assertTrue(Releases.isNewer("1.10.0", "1.9.3"))
        assertTrue(Releases.isNewer("v1.0.1", "1.0.0"))
        assertTrue(Releases.isNewer("1.0.0", "0.1.336"), "the first release is newer than every build before it")
        assertTrue(Releases.isNewer("2.0", "1.9.9"))
        assertFalse(Releases.isNewer("1.0.0", "1.0.0"))
        assertFalse(Releases.isNewer("1.0", "1.0.0"))
        assertFalse(Releases.isNewer("0.9.9", "1.0.0"))
        assertFalse(Releases.isNewer("build-400", "1.0.0"))
        assertFalse(Releases.isNewer("99999999999.0", "1.0.0"), "a number too long to be one is no version")
    }

    @Test
    fun aReleaseIsReadWithItsAppFile() {
        val r = Releases.parse(answer())!!
        assertEquals("1.2.0", r.version)
        assertEquals("https://github.com/o/r/releases/download/v1.2.0/GramTools-1.2.0.apk", r.download)
        assertEquals(2048L, r.bytes)
        assertEquals("New\n\u2022 Faster\n\u2022 Neat", r.notes)
    }

    @Test
    fun testBuildsAndBrokenAnswersArentReleases() {
        assertNull(Releases.parse(answer(tag = "build-337")))
        assertNull(Releases.parse(answer(tag = "latest")))
        assertNull(Releases.parse(answer().replace("\"prerelease\":false", "\"prerelease\":true")))
        assertNull(Releases.parse("<html>sign in to this wifi</html>"))
        assertNull(Releases.parse("[]"))
        assertNull(Releases.parse(""))
    }

    @Test
    fun onlyAddressesOnGitHubAreOpened() {
        val page = Releases.parse(answer(apk = "https://example.com/GramTools.apk"))!!
        assertEquals("https://github.com/o/r/releases/tag/v1.2.0", page.download, "falls back to the release's own page")
        assertEquals(0L, page.bytes)
        assertNull(Releases.parse(answer(apk = "http://github.com/x.apk").replace("https://github.com/o/r/releases/tag", "intent://x")))
    }

    @Test
    fun longNotesAreCut() {
        assertTrue(Releases.plain("word ".repeat(5_000)).length <= 4_001)
    }
}

class UpdatesTest {
    private val found = """{"tag_name":"v1.1.0","html_url":"https://github.com/o/r/releases/tag/v1.1.0","body":"","assets":[]}"""
    private val day = Updates.DAY_MS

    private fun TestScope.settings(): AppSettings {
        val dir = kotlin.io.path.createTempDirectory("updates").toFile()
        return AppSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { java.io.File(dir, "s.preferences_pb") })
    }

    @Test
    fun theButtonSaysWhatItFound() = runTest {
        var reply: () -> Fetched = { Fetched(200, found) }
        val s = settings()
        val u = Updates(s, "1.0.0", this, now = { 5L }) { reply() }
        u.check()
        u.settled()
        assertEquals("1.1.0", assertIs<UpdateState.Found>(u.state.value).release.version)
        assertEquals("1.1.0", u.waiting.first()?.version, "Home mentions it too")

        s.putOffRelease("1.1.0")
        assertNull(u.waiting.first(), "Later keeps it off Home")
        u.check()
        u.settled()
        assertIs<UpdateState.Found>(u.state.value, "the button still says so")

        reply = { throw IOException("no connection") }
        u.check()
        u.settled()
        assertIs<UpdateState.Failed>(u.state.value)
        reply = { Fetched(404, "") }
        u.check()
        u.settled()
        assertIs<UpdateState.Failed>(u.state.value)
    }

    @Test
    fun onceUpdatedNothingIsWaiting() = runTest {
        val s = settings()
        s.markUpdateCheck(1L, AppRelease("1.1.0", "", "https://github.com/o/r"))
        assertNull(Updates(s, "1.1.0", this) { Fetched(500, "") }.waiting.first())
        val u = Updates(s, "1.1.0", this, now = { 9L }) { Fetched(200, found) }
        u.check()
        u.settled()
        assertEquals(UpdateState.UpToDate, u.state.value)
        assertNull(s.foundRelease.first())
    }

    @Test
    fun itLooksByItselfOnceADayUnlessSwitchedOff() = runTest {
        var asked = 0
        var clock = 100 * day
        val s = settings()
        val u = Updates(s, "1.0.0", this, now = { clock }) { asked++; Fetched(200, found) }
        suspend fun opened() { u.checkDaily(); u.settled() }
        opened()
        opened()
        assertEquals(1, asked)
        assertEquals(UpdateState.Idle, u.state.value, "a quiet look says nothing in Settings")
        clock += day
        opened()
        assertEquals(2, asked)
        clock -= 50 * day // the clock was set back
        opened()
        assertEquals(3, asked)
        s.setCheckUpdates(false)
        clock += 10 * day
        opened()
        assertEquals(3, asked)
    }

    @Test
    fun aConnectionThatIsJustWakingUpGetsASecondTry() = runTest {
        var asked = 0
        val u = Updates(settings(), "1.0.0", this, now = { 7L }) { if (++asked == 1) throw IOException() else Fetched(200, found) }
        u.check()
        u.settled()
        assertIs<UpdateState.Found>(u.state.value)
    }

    @Test
    fun aQuietFailureIsTriedAgainNextTime() = runTest {
        var asked = 0
        val u = Updates(settings(), "1.0.0", this, now = { 7L }) { asked++; throw IOException() }
        u.checkDaily()
        u.settled()
        u.checkDaily()
        u.settled()
        assertEquals(4, asked, "each look tries twice")
        assertEquals(UpdateState.Idle, u.state.value)
    }
}
