package com.jsoizo.intellij.dafny.lsp

import com.intellij.icons.AllIcons
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.domain.CompilationOutcome
import com.jsoizo.intellij.dafny.domain.DafnyVerifiable
import com.jsoizo.intellij.dafny.domain.DafnyVerificationStatus
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.VerificationEvent
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range

class DafnyVerificationStatusTest : BasePlatformTestCase() {
    private val service get() = DafnyVerificationStatusService.getInstance(project)

    override fun tearDown() {
        try {
            service.clear()
        } finally {
            super.tearDown()
        }
    }

    fun testRenameDropsOldIconsAndStatusEvenIfTheNameIsReused() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        val file = myFixture.file.virtualFile
        service.dispatch(status(ABS to DafnyVerificationStatus.RUNNING))
        val client = DafnyLsp4jClient(IgnoringNotificationsHandler, DafnyLspClientDescriptor(project))
        client.symbolStatus(SymbolStatusParams(uri(), listOf(NamedVerifiable(Range(ABS, Position(0, 10)), 2))))

        WriteCommandAction.runWriteCommandAction(project) { file.rename(this, "renamed.dfy") }
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertEmpty(gutterMarks().entries)
        WriteCommandAction.runWriteCommandAction(project) { file.rename(this, "a.dfy") }
        assertEmpty(service.verifiables(file))
    }

    fun testDeletionDropsCachedStatus() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        val file = myFixture.file.virtualFile
        service.dispatch(status(ABS to DafnyVerificationStatus.RUNNING))
        FileEditorManager.getInstance(project).closeFile(file)
        WriteCommandAction.runWriteCommandAction(project) { file.delete(this) }
        myFixture.configureByText("a.dfy", TWO_METHODS)
        assertEmpty(service.verifiables(myFixture.file.virtualFile))
    }

    fun testEachMethodGetsTheIconAndTooltipOfItsStatusOnItsNameLine() {
        myFixture.configureByText("a.dfy", TWO_METHODS)

        service.dispatch(status(ABS to DafnyVerificationStatus.ERROR, GOOD to DafnyVerificationStatus.CORRECT))

        assertEquals(
            mapOf(
                0 to (AllIcons.RunConfigurations.TestState.Red2 to "Verification failed"),
                6 to (AllIcons.RunConfigurations.TestState.Green2 to "Verified"),
            ),
            gutterMarks().mapValues { (_, mark) -> mark.icon to mark.tooltipText },
        )
    }

    fun testEveryStatusHasItsOwnIconAndTooltip() {
        val statuses = DafnyVerificationStatus.entries

        assertEquals(statuses.size, statuses.map { it.icon }.distinct().size)
        assertEquals(statuses.size, statuses.map { it.tooltip }.distinct().size)
    }

    fun testEditKeepsIconsUntilTheNextStatusReplacesThem() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(status(ABS to DafnyVerificationStatus.CORRECT, GOOD to DafnyVerificationStatus.QUEUED))
        WriteCommandAction.runWriteCommandAction(project) {
            val document = myFixture.editor.document
            document.insertString(document.text.indexOf("y := x;"), "// edited\n  ")
        }

        assertEquals(DafnyVerificationStatus.CORRECT.icon, gutterMarks().getValue(0).icon)
        assertEquals(DafnyVerificationStatus.CORRECT, service.verifiables(myFixture.file.virtualFile).first().status)

        service.dispatch(status(ABS to DafnyVerificationStatus.STALE))

        assertEquals(mapOf(0 to DafnyVerificationStatus.STALE.icon), gutterMarks().mapValues { it.value.icon })
        assertEquals(DafnyVerificationStatus.STALE, service.verifiables(myFixture.file.virtualFile).single().status)
    }

    fun testReopeningTheFileShowsItsIconsOnce() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        val file = myFixture.file.virtualFile
        val document = myFixture.editor.document
        service.dispatch(status(ABS to DafnyVerificationStatus.CORRECT))

        FileEditorManager.getInstance(project).closeFile(file)
        myFixture.openFileInEditor(file)

        val icons = DocumentMarkupModel.forDocument(document, project, true).allHighlighters
            .filter { it.isValid && it.gutterIconRenderer is DafnyStatusIcon }
            .map { document.getLineNumber(it.startOffset) to it.gutterIconRenderer!!.icon }
        assertEquals(listOf(0 to DafnyVerificationStatus.CORRECT.icon), icons)
    }

    fun testRunningStatusIsStaleOnlyWhileCompilationFails() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(status(ABS to DafnyVerificationStatus.RUNNING, GOOD to DafnyVerificationStatus.CORRECT))

        service.dispatch(VerificationEvent.Compilation(DocumentUri(uri()), CompilationOutcome.FAILED))

        assertEquals(
            mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.CORRECT.icon),
            gutterMarks().mapValues { it.value.icon },
        )

        service.dispatch(VerificationEvent.Compilation(DocumentUri(uri()), CompilationOutcome.SUCCEEDED))
        assertEquals(DafnyVerificationStatus.RUNNING.icon, gutterMarks().getValue(0).icon)
    }

    fun testAStatusThatArrivesAfterAFailedCompilationShowsQueuedAndRunningMethodsAsStale() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(VerificationEvent.Compilation(DocumentUri(uri()), CompilationOutcome.FAILED))

        service.dispatch(status(ABS to DafnyVerificationStatus.QUEUED, GOOD to DafnyVerificationStatus.ERROR))

        assertEquals(
            mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.ERROR.icon),
            gutterMarks().mapValues { it.value.icon },
        )
    }

    fun testStoppingTheServerClearsIconsAndCompilationFailures() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(status(ABS to DafnyVerificationStatus.RUNNING))
        service.dispatch(VerificationEvent.Compilation(DocumentUri(uri()), CompilationOutcome.FAILED))

        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertEmpty(gutterMarks().entries)
        assertEmpty(service.verifiables(myFixture.file.virtualFile))
        service.dispatch(status(ABS to DafnyVerificationStatus.RUNNING))
        assertEquals(DafnyVerificationStatus.RUNNING.icon, gutterMarks().getValue(0).icon)
    }

    private fun uri() = DafnyLspClientDescriptor(project).getFileUri(myFixture.file.virtualFile)

    private fun status(vararg verifiables: Pair<Position, DafnyVerificationStatus>) = VerificationEvent.Symbols(
        DocumentUri(uri()),
        verifiables.map { (start, status) -> DafnyVerifiable(requireNotNull(start.toSourcePosition()), status) },
    )

    private fun gutterMarks(document: com.intellij.openapi.editor.Document = myFixture.editor.document) =
        gutterMarksByLine(project, document)

    private companion object {
        val ABS = Position(0, 7)
        val GOOD = Position(6, 7)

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
