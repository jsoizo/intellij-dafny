package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClient
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.platform.lsp.api.LspServerState
import com.intellij.testFramework.EdtTestUtil
import com.intellij.testFramework.builders.EmptyModuleFixtureBuilder
import com.intellij.testFramework.fixtures.CodeInsightFixtureTestCase
import com.jsoizo.intellij.dafny.domain.DafnyVerifiable
import com.jsoizo.intellij.dafny.domain.DafnyVerificationStatus
import com.jsoizo.intellij.dafny.highlighting.GHOST_CODE
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.swing.Icon

// Drives IntelliJ's own LSP client, which serves only local files inside the project content.
class DafnyVerificationEndToEndTest : CodeInsightFixtureTestCase<EmptyModuleFixtureBuilder<*>>() {
    override fun runInDispatchThread(): Boolean = false

    override fun setUp() {
        super.setUp()
        Files.createDirectories(Path.of(project.basePath!!))
        DafnySettings.getInstance(project).loadState(DafnySettingsState(executablePath = testDafny.toString()))
    }

    override fun tearDown() {
        try {
            LspClientManager.getInstance(project).stopClients(DafnyLspIntegrationProvider::class.java)
            DafnySettings.getInstance(project).loadState(DafnySettingsState())
        } finally {
            super.tearDown()
        }
    }

    fun testVerifyActionVerifiesOnlyTheMethodAtTheCaret() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("abs.dfy", TWO_METHODS) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }

        EdtTestUtil.runInEdtAndWait<Throwable> {
            myFixture.editor.caretModel.moveToLogicalPosition(LogicalPosition(3, 2))
            myFixture.testAction(DafnyVerifyMethodAction())
        }

        await("Abs to fail while Good stays stale") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.ERROR.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }
    }

    fun testShowingACounterExampleDisplaysTheDafnyServerTraceBesideItsSource() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("abs.dfy", TWO_METHODS) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }
        EdtTestUtil.runInEdtAndWait<Throwable> {
            myFixture.editor.caretModel.moveToLogicalPosition(LogicalPosition(3, 2))
            myFixture.testAction(DafnyVerifyMethodAction())
        }
        await("Abs to fail") { gutterIcons()[0]?.takeIf { it == DafnyVerificationStatus.ERROR.icon } }

        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.testAction(DafnyShowCounterExampleTraceAction()) }
        val texts = await("Dafny counterexample assumptions") {
            counterExampleTexts().takeIf { it.isNotEmpty() && it.any { text -> text.contains("x") } }
        }
        assertTrue(texts.any { it.contains("x") })

        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.testAction(DafnyHideCounterExampleTraceAction()) }
        await("counterexample inlays to be removed") { counterExampleTexts().takeIf { it.isEmpty() } }
    }

    fun testVerifyActionWorksAfterAnUnsavedEdit() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("abs.dfy", TWO_METHODS) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }

        EdtTestUtil.runInEdtAndWait<Throwable> {
            WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.insertString(0, "// edited\n") }
        }
        await("every method to be stale again on its new line") {
            gutterIcons().takeIf { it == mapOf(1 to DafnyVerificationStatus.STALE.icon, 7 to DafnyVerificationStatus.STALE.icon) }
        }
        EdtTestUtil.runInEdtAndWait<Throwable> {
            myFixture.editor.caretModel.moveToLogicalPosition(LogicalPosition(4, 2))
            myFixture.testAction(DafnyVerifyMethodAction())
        }

        await("Abs to fail while Good stays stale") {
            gutterIcons().takeIf { it == mapOf(1 to DafnyVerificationStatus.ERROR.icon, 7 to DafnyVerificationStatus.STALE.icon) }
        }
    }

    fun testClickingAGutterIconVerifiesThatMethod() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("my abs (1).dfy", TWO_METHODS) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }

        EdtTestUtil.runInEdtAndWait<Throwable> {
            myFixture.testAction(gutterMarksByLine(project, myFixture.editor.document).getValue(6).clickAction!!)
        }

        await("Good to pass while Abs stays stale") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.CORRECT.icon) }
        }
    }

    fun testEditingAMethodBodyKeepsTheIconsAndTheVerifyAction() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("abs.dfy", TWO_METHODS) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }

        EdtTestUtil.runInEdtAndWait<Throwable> {
            WriteCommandAction.runWriteCommandAction(project) {
                val document = myFixture.editor.document
                val body = document.text.indexOf("y := x;")
                document.replaceString(body, body + "y := x;".length, "y := x + 0;")
            }
            myFixture.editor.caretModel.moveToLogicalPosition(LogicalPosition(3, 2))
        }

        assertEquals(mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon), gutterIcons())
        val verify = EdtTestUtil.runInEdtAndGet<Presentation, Throwable> { myFixture.testAction(DafnyVerifyMethodAction()) }
        assertTrue("Verify Dafny Method at Caret is disabled after the edit", verify.isEnabled)
        await("Abs to fail while Good stays stale") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.ERROR.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }
    }

    fun testOpeningTheSecondFileOfAProjectShowsItsIconsAndGhostCode() {
        val second = EdtTestUtil.runInEdtAndGet<VirtualFile, Throwable> {
            myFixture.addFileToProject("dfyconfig.toml", "includes = [\"*.dfy\"]\n")
            val first = myFixture.addFileToProject("a.dfy", TWO_METHODS).virtualFile
            val second = myFixture.addFileToProject("b.dfy", GHOST).virtualFile
            FileDocumentManager.getInstance().saveAllDocuments()
            myFixture.openFileInEditor(first)
            second
        }
        await("the status of b.dfy to arrive while only a.dfy is open") {
            EdtTestUtil.runInEdtAndGet<List<DafnyVerifiable>, Throwable> {
                DafnyVerificationStatusService.getInstance(project).verifiables(second)
            }.takeIf { it.isNotEmpty() }
        }

        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.openFileInEditor(second) }

        await("b.dfy to show its icon and ghost code") {
            (gutterIcons() to ghostTexts()).takeIf { it == (mapOf(0 to DafnyVerificationStatus.STALE.icon) to listOf("ghost var g := x;")) }
        }
    }

    fun testReopeningAnUnsavedFileShowsItsIconsAgain() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("abs.dfy", TWO_METHODS) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }
        EdtTestUtil.runInEdtAndWait<Throwable> {
            WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.insertString(0, "// edited\n") }
        }
        await("every method to be stale again on its new line") {
            gutterIcons().takeIf { it == mapOf(1 to DafnyVerificationStatus.STALE.icon, 7 to DafnyVerificationStatus.STALE.icon) }
        }

        EdtTestUtil.runInEdtAndWait<Throwable> {
            val file = myFixture.file.virtualFile
            FileEditorManager.getInstance(project).closeFile(file)
            myFixture.openFileInEditor(file)
        }

        await("the icons to come back after reopening") {
            gutterIcons().takeIf { it == mapOf(1 to DafnyVerificationStatus.STALE.icon, 7 to DafnyVerificationStatus.STALE.icon) }
        }
    }

    fun testGhostCodeIsHighlightedAfterEditsAndAServerRestart() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("g.dfy", GHOST) }
        await("the ghost variable to be highlighted") { ghostTexts().takeIf { it == listOf("ghost var g := x;") } }
        addGhostVariable("h1")
        addGhostVariable("h2")
        await("the added ghost variables to be highlighted") {
            ghostTexts().takeIf { it == listOf("ghost var g := x;", "ghost var h1 := x;", "ghost var h2 := x;") }
        }
        val before = runningClient()
        EdtTestUtil.runInEdtAndWait<Throwable> { DafnyToolchainService.getInstance(project).reload() }
        await("a new server") { runningClient()?.takeIf { it !== before } }

        addGhostVariable("h3")

        await("every ghost variable to be highlighted by the new server") {
            ghostTexts().takeIf { it == listOf("ghost var g := x;", "ghost var h1 := x;", "ghost var h2 := x;", "ghost var h3 := x;") }
        }
    }

    fun testABrokenEditOnTheSameLineStopsTheRunningIcon() =
        assertABrokenEditStopsTheRunningIcon { it.insertString(it.getLineStartOffset(4), "^") }

    fun testABrokenEditThatMovesTheMethodsBelowStopsTheRunningIcon() =
        assertABrokenEditStopsTheRunningIcon { it.insertString(it.getLineStartOffset(5), "^\n") }

    private fun assertABrokenEditStopsTheRunningIcon(edit: (Document) -> Unit) {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("slow.dfy", SLOW_AND_GOOD) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }
        EdtTestUtil.runInEdtAndWait<Throwable> {
            myFixture.editor.caretModel.moveToLogicalPosition(LogicalPosition(3, 0))
            myFixture.testAction(DafnyVerifyMethodAction())
        }
        await("NoCubeSum to be verified") { gutterIcons()[0]?.takeIf { it == DafnyVerificationStatus.RUNNING.icon } }

        EdtTestUtil.runInEdtAndWait<Throwable> {
            WriteCommandAction.runWriteCommandAction(project) { edit(myFixture.editor.document) }
        }

        await("NoCubeSum to stop being verified", seconds = 10) { gutterIcons()[0]?.takeIf { it == DafnyVerificationStatus.STALE.icon } }
        Thread.sleep(1500)
        assertEquals(DafnyVerificationStatus.STALE.icon, gutterIcons()[0])
    }

    private fun addGhostVariable(name: String) = EdtTestUtil.runInEdtAndWait<Throwable> {
        WriteCommandAction.runWriteCommandAction(project) {
            val document = myFixture.editor.document
            document.insertString(document.text.indexOf("y := x;"), "ghost var $name := x;\n  ")
        }
    }

    private fun runningClient(): LspClient? =
        LspClientManager.getInstance(project).getClients(DafnyLspIntegrationProvider::class.java)
            .firstOrNull { it.state == LspServerState.Running }

    private fun counterExampleTexts(): List<String> = EdtTestUtil.runInEdtAndGet<List<String>, Throwable> {
        val editor = myFixture.editor
        editor.inlayModel.getAfterLineEndElementsInRange(0, editor.document.textLength)
            .filter { it.isValid }
            .map { it.renderer.toString() }
    }

    private fun ghostTexts(): List<String> = EdtTestUtil.runInEdtAndGet<List<String>, Throwable> {
        val document = myFixture.editor.document
        DocumentMarkupModel.forDocument(document, project, true).allHighlighters
            .filter { it.isValid && it.textAttributesKey == GHOST_CODE }
            .map { document.getText(it.textRange) }
            .sorted()
    }

    private fun gutterIcons(): Map<Int, Icon> = EdtTestUtil.runInEdtAndGet<Map<Int, Icon>, Throwable> {
        gutterMarksByLine(project, myFixture.editor.document).mapValues { it.value.icon }
    }

    private fun <T : Any> await(what: String, seconds: Long = 120, probe: () -> T?): T {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (System.nanoTime() < deadline) {
            probe()?.let { return it }
            Thread.sleep(50)
        }
        throw AssertionError("Timed out waiting for $what. Gutter icons: ${gutterIcons()}")
    }

    private companion object {
        val GHOST = """
            method M(x: int) returns (y: int)
            {
              ghost var g := x;
              y := x;
            }
        """.trimIndent()

        val SLOW_AND_GOOD = """
            method NoCubeSum(x: int, y: int, z: int)
              requires x > 0 && y > 0 && z > 0
              ensures x*x*x + y*y*y != z*z*z
            {
            }

            method Good(x: int) returns (y: int)
              ensures y == x
            {
              y := x;
            }
        """.trimIndent()

        val TWO_METHODS = """
            method Abs(x: int) returns (y: int)
              ensures y >= 0
            {
              y := x;
            }

            method Good(x: int) returns (y: int)
              ensures y == x
            {
              y := x;
            }
        """.trimIndent()
    }
}
