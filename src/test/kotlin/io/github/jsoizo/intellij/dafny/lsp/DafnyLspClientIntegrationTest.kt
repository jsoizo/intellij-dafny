package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.platform.lsp.api.LspServerState
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.builders.EmptyModuleFixtureBuilder
import com.intellij.testFramework.fixtures.CodeInsightFixtureTestCase
import com.intellij.testFramework.fixtures.impl.CodeInsightTestFixtureImpl
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotifications
import com.intellij.ui.EditorNotificationsImpl
import java.nio.file.Files
import java.nio.file.Path

class DafnyLspClientIntegrationTest : CodeInsightFixtureTestCase<EmptyModuleFixtureBuilder<*>>() {
    override fun setUp() {
        super.setUp()
        // The fixture does not create the project directory, and the server process runs in it.
        Files.createDirectories(Path.of(project.basePath!!))
        DafnySettings.getInstance(project).loadState(DafnySettingsState(executablePath = testDafny.toString()))
    }

    override fun tearDown() {
        try {
            LspClientManager.getInstance(project).stopClients(DafnyLspIntegrationProvider::class.java)
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    fun testOpeningADafnyFileHighlightsTheServerErrors() {
        openFileWithUndeclaredName()

        var errors = emptyList<String>()
        PlatformTestUtil.waitWithEventsDispatching(
            { "No error highlight arrived. Clients: ${clientStates()}" },
            {
                // The LSP client restarts the daemon when the server registers features, which doHighlighting() rejects.
                errors = CodeInsightTestFixtureImpl.instantiateAndRun(myFixture.file, myFixture.editor, IntArray(0), true)
                    .filter { it.severity == HighlightSeverity.ERROR }
                    .map { it.description }
                errors.isNotEmpty()
            },
            90,
        )

        assertTrue(errors.toString(), errors.any { "undeclaredName" in it })
    }

    fun testMissingDafnyShowsABannerUntilDafnyIsFoundAgain() {
        openFileWithUndeclaredName()
        PlatformTestUtil.waitWithEventsDispatching(
            { "The Dafny client did not start. Clients: ${clientStates()}" },
            { LspServerState.Running in clientStates() },
            90,
        )

        DafnySettings.getInstance(project).loadState(DafnySettingsState(executablePath = "/missing/dafny"))
        DafnyToolchainService.getInstance(project).reload()
        PlatformTestUtil.waitWithEventsDispatching(
            { "Dafny was not resolved again. Clients: ${clientStates()}" },
            { DafnyToolchainService.getInstance(project).current is DafnyToolchain.Problem },
            60,
        )

        waitForBanner("Dafny at /missing/dafny cannot be used: no file exists at this path")

        DafnySettings.getInstance(project).loadState(DafnySettingsState(executablePath = testDafny.toString()))
        DafnyToolchainService.getInstance(project).reload()
        PlatformTestUtil.waitWithEventsDispatching(
            { "The Dafny client did not start again. Clients: ${clientStates()}" },
            { LspServerState.Running in clientStates() },
            90,
        )
        waitForBanner(null)
    }

    private fun waitForBanner(expected: String?) {
        val fileEditor = FileEditorManager.getInstance(project).getSelectedEditor(myFixture.file.virtualFile)!!
        val notifications = EditorNotifications.getInstance(project) as EditorNotificationsImpl
        var shown: String? = null
        PlatformTestUtil.waitWithEventsDispatching(
            { "The editor shows the banner \"$shown\", not \"$expected\"" },
            {
                notifications.completeAsyncTasks()
                shown = notifications.getNotificationPanels(fileEditor).entries
                    .firstOrNull { it.key == DafnyEditorNotificationProvider::class.java }
                    ?.let { (it.value as EditorNotificationPanel).text }
                shown == expected
            },
            30,
        )
    }

    private fun openFileWithUndeclaredName() {
        myFixture.configureByText("a.dfy", "method M() {\n  var x := undeclaredName;\n}\n")
    }

    private fun clientStates(): List<LspServerState> =
        LspClientManager.getInstance(project).getClients(DafnyLspIntegrationProvider::class.java).map { it.state }
}
