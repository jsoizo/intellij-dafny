package com.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonParser
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.SourcePosition
import java.util.concurrent.CompletableFuture

class DafnyCounterExampleTraceTest : BasePlatformTestCase() {
    private val service get() = DafnyCounterExampleTraceService.getInstance(project)

    override fun tearDown() {
        try {
            service.clear()
        } finally {
            super.tearDown()
        }
    }

    fun testResponseParsingKeepsOnlyValidTypedItems() {
        val response = JsonParser.parseString(
            """
                [
                  {"position":{"line":0,"character":2},"assumption":"x == 1"},
                  {"position":{"line":-1,"character":2},"assumption":"negative line"},
                  {"position":{"line":1,"character":"bad"},"assumption":"bad character"},
                  {"position":{"line":1.5,"character":2},"assumption":"fractional line"},
                  {"position":{"line":1,"character":2},"assumption":3},
                  {"position":"bad","assumption":"bad position"},
                  null
                ]
            """.trimIndent(),
        )

        assertEquals(listOf(DafnyCounterExample(SourcePosition(0, 2), "x == 1")), parseCounterExampleResponse(response))
        assertEmpty(parseCounterExampleResponse(JsonParser.parseString("{}")))
    }

    fun testShowIsIdempotentAndDrawsSameLineAssumptionsInOneInlay() {
        configureFile()
        val uri = currentUri()
        val future = CompletableFuture<List<DafnyCounterExample>>()
        var requests = 0

        service.show(uri, myFixture.editor.document) { requests++; future }
        service.show(uri, myFixture.editor.document) { requests++; CompletableFuture.completedFuture(listOf(trace("ignored"))) }

        assertEquals(1, requests)
        assertTrue(service.isShowing(uri))
        assertEmpty(counterExampleTexts())

        future.complete(listOf(trace("assume x == 1;"), trace("assume x != 0;")))
        dispatchEvents()

        assertEquals(listOf("assume x == 1;   assume x != 0;"), counterExampleTexts())
        service.show(uri, myFixture.editor.document) { requests++; CompletableFuture.completedFuture(listOf(trace("ignored"))) }
        assertEquals(1, requests)
        assertEquals(listOf("assume x == 1;   assume x != 0;"), counterExampleTexts())
        service.hide(uri)
        assertFalse(service.isShowing(uri))
        assertEmpty(counterExampleTexts())
    }

    fun testLateResponseAfterEditingCannotReplaceANewRequest() {
        configureFile()
        val uri = currentUri()
        val future = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri, myFixture.editor.document) { future }

        editDocument()
        val retry = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri, myFixture.editor.document) { retry }
        future.complete(listOf(trace("old")))
        dispatchEvents()
        assertEmpty(counterExampleTexts())
        retry.complete(listOf(trace("new")))
        dispatchEvents()

        assertEquals(listOf("new"), counterExampleTexts())

        editDocument()

        assertFalse(service.isShowing(uri))
        assertEmpty(counterExampleTexts())
    }

    fun testEmptyInvalidAndFailedRequestsAllowRetry() {
        configureFile()
        val uri = currentUri()

        show(uri, emptyList())
        assertFalse(service.isShowing(uri))
        show(uri, listOf(trace("  "), trace("outside", line = 20), trace("too far", character = 100)))
        assertFalse(service.isShowing(uri))
        service.show(uri, myFixture.editor.document) { throw IllegalStateException("request failed") }
        assertFalse(service.isShowing(uri))
        service.show(uri, myFixture.editor.document) {
            CompletableFuture.failedFuture(IllegalStateException("request failed"))
        }
        dispatchEvents()
        assertFalse(service.isShowing(uri))
        assertEmpty(counterExampleTexts())
    }

    fun testTracesArePerFileAndVisibleTraceReturnsWhenFileReopens() {
        configureFile()
        val firstFile = myFixture.file.virtualFile
        val firstUri = currentUri()
        val secondFile = myFixture.addFileToProject("b.dfy", SOURCE).virtualFile
        val secondUri = DafnyEditorDocuments(project).uri(secondFile)

        show(firstUri, listOf(trace("assume first;")))
        myFixture.openFileInEditor(secondFile)
        show(secondUri, listOf(trace("assume second;")))
        val secondEditor = (FileEditorManager.getInstance(project).getEditors(secondFile).single() as TextEditor).editor
        assertEquals(listOf("assume second;"), counterExampleTexts(secondEditor))

        FileEditorManager.getInstance(project).closeFile(firstFile)
        myFixture.openFileInEditor(firstFile)
        val firstEditor = (FileEditorManager.getInstance(project).getEditors(firstFile).single() as TextEditor).editor
        assertEquals(listOf("assume first;"), counterExampleTexts(firstEditor))
        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertFalse(service.isShowing(firstUri))
        assertFalse(service.isShowing(secondUri))
        assertEmpty(counterExampleTexts(firstEditor))
        assertEmpty(counterExampleTexts(secondEditor))
    }

    fun testShowAndHideActionsFollowTraceStateAndAreInTheEditorPopupMenu() {
        configureFile()
        val hideBeforeShowing = myFixture.testAction(DafnyHideCounterExampleTraceAction())
        assertTrue(hideBeforeShowing.isVisible)
        assertFalse(hideBeforeShowing.isEnabled)

        val show = myFixture.testAction(DafnyShowCounterExampleTraceAction())
        assertTrue(show.isVisible)
        assertTrue(show.isEnabled)
        assertFalse(myFixture.testAction(DafnyShowCounterExampleTraceAction()).isEnabled)
        val hide = myFixture.testAction(DafnyHideCounterExampleTraceAction())
        assertTrue(hide.isVisible)
        assertTrue(hide.isEnabled)

        val actionManager = ActionManager.getInstance()
        val popup = actionManager.getAction(IdeActions.GROUP_EDITOR_POPUP) as DefaultActionGroup
        val ids = popup.getChildActionsOrStubs().mapNotNull { actionManager.getId(it) }
        assertContainsElements(ids, "Dafny.ShowCounterExampleTrace", "Dafny.HideCounterExampleTrace")
    }

    fun testRenameInvalidatesTrace() {
        configureFile()
        val uri = currentUri()
        show(uri, listOf(trace("old")))
        val file = myFixture.file.virtualFile
        WriteCommandAction.runWriteCommandAction(project) { file.rename(this, "renamed.dfy") }
        dispatchEvents()
        assertEmpty(counterExampleTexts())
        assertFalse(service.isShowing(uri))
    }

    private fun configureFile() {
        myFixture.configureByText("a.dfy", SOURCE)
    }

    private fun currentUri() = DafnyEditorDocuments(project).uri(myFixture.file.virtualFile)

    private fun trace(assumption: String, line: Int = 0, character: Int = 0) =
        DafnyCounterExample(SourcePosition(line, character), assumption)

    private fun show(uri: DocumentUri, items: List<DafnyCounterExample>) {
        service.show(uri, myFixture.editor.document) { CompletableFuture.completedFuture(items) }
        dispatchEvents()
    }

    private fun editDocument() {
        WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.insertString(0, "// edited\n") }
    }

    private fun counterExampleTexts(editor: Editor = myFixture.editor): List<String> =
        editor.inlayModel.getAfterLineEndElementsInRange(0, editor.document.textLength)
            .filter { it.isValid }
            .map { it.renderer.toString() }

    private fun dispatchEvents() = PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

    private companion object {
        val SOURCE = """
            method M(x: int) returns (y: int)
            {
              y := x;
            }
        """.trimIndent()
    }
}
