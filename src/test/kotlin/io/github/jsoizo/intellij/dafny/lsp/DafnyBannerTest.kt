package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.platform.lsp.api.LspServerState
import junit.framework.TestCase
import java.nio.file.Path

class DafnyBannerTest : TestCase() {
    private val dafny = Path.of("/opt/homebrew/bin/dafny")
    private val ready = DafnyToolchain.Ready(dafny, DafnyVersion(4, 11, 0))

    fun testNoBannerBeforeTheServerIsStarted() {
        assertNull(dafnyBanner(null, null))
    }

    fun testNoBannerWhileTheServerRuns() {
        for (state in listOf(null, LspServerState.Initializing, LspServerState.Running, LspServerState.ShutdownNormally)) {
            assertNull(state.toString(), dafnyBanner(ready, state))
        }
    }

    fun testMissingDafnyOffersToTryAgainAndPointsToTheSettings() {
        val banner = dafnyBanner(DafnyToolchain.NotFound, LspServerState.ShutdownUnexpectedly)

        assertEquals("Dafny was not found on PATH", banner?.message)
        assertEquals(listOf(DafnyBannerAction.TRY_AGAIN, DafnyBannerAction.OPEN_SETTINGS), banner?.actions)
    }

    fun testUnsupportedDafnyNamesTheVersion() {
        val banner = dafnyBanner(DafnyToolchain.Unsupported(dafny, DafnyVersion(3, 13, 1)), null)

        assertEquals("Dafny 3.13.1 at $dafny is not supported. The plugin requires Dafny 4", banner?.message)
        assertEquals(listOf(DafnyBannerAction.TRY_AGAIN, DafnyBannerAction.OPEN_SETTINGS), banner?.actions)
    }

    fun testUnusableDafnyGivesTheReason() {
        val banner = dafnyBanner(DafnyToolchain.Unusable(Path.of("/missing/dafny")), null)

        assertEquals("Dafny at /missing/dafny cannot be run", banner?.message)
        assertEquals(listOf(DafnyBannerAction.TRY_AGAIN, DafnyBannerAction.OPEN_SETTINGS), banner?.actions)
    }

    fun testCrashedServerOffersARestart() {
        val banner = dafnyBanner(ready, LspServerState.ShutdownUnexpectedly)

        assertEquals("The Dafny language server stopped unexpectedly", banner?.message)
        assertEquals(listOf(DafnyBannerAction.RESTART, DafnyBannerAction.OPEN_SETTINGS), banner?.actions)
    }
}
