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

class DafnyVerificationStatusTest : BasePlatformTestCase() {
    private val service get() = DafnyVerificationStatusService.getInstance(project)

    override fun tearDown() {
        try {
            service.dispatch(VerificationEvent.ServerStopped)
        } finally {
            super.tearDown()
        }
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

    fun testANewerStatusReplacesTheIcons() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(status(ABS to DafnyVerificationStatus.QUEUED, GOOD to DafnyVerificationStatus.QUEUED))

        service.dispatch(status(ABS to DafnyVerificationStatus.RUNNING))

        assertEquals(mapOf(0 to DafnyVerificationStatus.RUNNING.icon), gutterMarks().mapValues { it.value.icon })
    }

    fun testAStatusThatArrivesAfterAnEditStillReplacesTheOldOne() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(status(ABS to DafnyVerificationStatus.ERROR))
        WriteCommandAction.runWriteCommandAction(project) {
            val document = myFixture.editor.document
            document.insertString(document.text.indexOf("y := x;"), "// edited\n  ")
        }

        service.dispatch(status(ABS to DafnyVerificationStatus.STALE))

        assertEquals(mapOf(0 to DafnyVerificationStatus.STALE.icon), gutterMarks().mapValues { it.value.icon })
        assertEquals(listOf(DafnyVerificationStatus.STALE), service.verifiables(myFixture.file.virtualFile).map { it.status })
    }

    fun testEditingTheFileKeepsTheIconsAndTheStatus() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(status(ABS to DafnyVerificationStatus.CORRECT))

        WriteCommandAction.runWriteCommandAction(project) {
            val document = myFixture.editor.document
            document.insertString(document.text.indexOf("y := x;"), "// edited\n  ")
        }

        assertEquals(mapOf(0 to DafnyVerificationStatus.CORRECT.icon), gutterMarks().mapValues { it.value.icon })
        assertEquals(listOf(DafnyVerificationStatus.CORRECT), service.verifiables(myFixture.file.virtualFile).map { it.status })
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

    fun testAFailedCompilationShowsQueuedAndRunningMethodsAsStale() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(status(ABS to DafnyVerificationStatus.RUNNING, GOOD to DafnyVerificationStatus.CORRECT))

        service.dispatch(VerificationEvent.Compilation(DocumentUri(uri()), CompilationOutcome.FAILED))

        assertEquals(
            mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.CORRECT.icon),
            gutterMarks().mapValues { it.value.icon },
        )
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

    fun testASucceededCompilationShowsRunningMethodsAgain() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(status(ABS to DafnyVerificationStatus.RUNNING))
        service.dispatch(VerificationEvent.Compilation(DocumentUri(uri()), CompilationOutcome.FAILED))

        service.dispatch(VerificationEvent.Compilation(DocumentUri(uri()), CompilationOutcome.SUCCEEDED))

        assertEquals(mapOf(0 to DafnyVerificationStatus.RUNNING.icon), gutterMarks().mapValues { it.value.icon })
    }

    fun testStoppingTheServerForgetsAFailedCompilation() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(VerificationEvent.Compilation(DocumentUri(uri()), CompilationOutcome.FAILED))
        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        service.dispatch(status(ABS to DafnyVerificationStatus.RUNNING))

        assertEquals(mapOf(0 to DafnyVerificationStatus.RUNNING.icon), gutterMarks().mapValues { it.value.icon })
    }

    fun testStoppingTheServerRemovesTheIcons() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        service.dispatch(status(ABS to DafnyVerificationStatus.CORRECT))

        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertEmpty(gutterMarks().entries)
        assertEmpty(service.verifiables(myFixture.file.virtualFile))
    }

    private fun uri() = DafnyLspClientDescriptor(project).getFileUri(myFixture.file.virtualFile)

    private fun status(vararg verifiables: Pair<Position, DafnyVerificationStatus>) = VerificationEvent.Symbols(
        DocumentUri(uri()),
        verifiables.map { (start, status) -> DafnyVerifiable(start.toSourcePosition(), status) },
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
