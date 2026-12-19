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
import org.eclipse.lsp4j.TextDocumentIdentifier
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

    fun testResponseParsingKeepsOnlyValidTypedItemsAndUsesDefaultDepth() {
        val response = JsonParser.parseString(
            """
                [
                  {"position":{"line":0,"character":2},"assumption":"x == 1"},
                  {"position":{"line":-1,"character":2},"assumption":"negative line"},
                  {"position":{"line":1,"character":"bad"},"assumption":"bad character"},
                  {"position":{"line":1.5,"character":2},"assumption":"fractional line"},
                  {"position":{"line":1,"character":2.1},"assumption":"fractional character"},
                  {"position":{"line":1,"character":2},"assumption":3},
                  {"position":"bad","assumption":"bad position"},
                  {"assumption":"missing position"},
                  null,
                  7
                ]
            """.trimIndent(),
        )

        assertEquals(listOf(DafnyCounterExample(SourcePosition(0, 2), "x == 1")), parseCounterExampleResponse(response))
        assertEmpty(parseCounterExampleResponse(JsonParser.parseString("{}")))
        assertEquals(5, DafnyCounterExampleParams(TextDocumentIdentifier("file:///a.dfy")).counterExampleDepth)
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

    fun testEditingWhileLoadingRejectsTheLateResponse() {
        configureFile()
        val uri = currentUri()
        val future = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri, myFixture.editor.document) { future }

        editDocument()
        future.complete(listOf(trace("assume x == 1;")))
        dispatchEvents()

        assertFalse(service.isShowing(uri))
        assertEmpty(counterExampleTexts())
    }

    fun testEditingAfterShowingRemovesTheTrace() {
        configureFile()
        val uri = currentUri()
        show(uri, listOf(trace("assume x == 1;")))

        editDocument()

        assertFalse(service.isShowing(uri))
        assertEmpty(counterExampleTexts())
    }

    fun testHidingBeforeTheResponsePreventsItFromAppearing() {
        configureFile()
        val uri = currentUri()
        val future = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri, myFixture.editor.document) { future }
        service.hide(uri)

        future.complete(listOf(trace("assume x == 1;")))
        dispatchEvents()

        assertFalse(service.isShowing(uri))
        assertEmpty(counterExampleTexts())
    }

    fun testEmptyInvalidAndSynchronousFailureLeaveNoTraceActive() {
        configureFile()
        val uri = currentUri()

        show(uri, emptyList())
        assertFalse(service.isShowing(uri))
        show(uri, listOf(trace("outside", line = 20), trace("too far", character = 100)))
        assertFalse(service.isShowing(uri))
        service.show(uri, myFixture.editor.document) { throw IllegalStateException("request failed") }
        assertFalse(service.isShowing(uri))
        service.show(uri, myFixture.editor.document) {
            CompletableFuture<List<DafnyCounterExample>>().also { it.completeExceptionally(IllegalStateException("request failed")) }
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
        show(secondUri, listOf(trace("assume second;")))
        assertTrue(service.isShowing(firstUri))
        assertTrue(service.isShowing(secondUri))
        myFixture.openFileInEditor(secondFile)
        val secondEditor = (FileEditorManager.getInstance(project).getEditors(secondFile).single() as TextEditor).editor
        assertEquals(listOf("assume second;"), counterExampleTexts(secondEditor))

        FileEditorManager.getInstance(project).closeFile(firstFile)
        myFixture.openFileInEditor(firstFile)
        val firstEditor = (FileEditorManager.getInstance(project).getEditors(firstFile).single() as TextEditor).editor
        assertEquals(listOf("assume first;"), counterExampleTexts(firstEditor))
        service.hide(firstUri)
        assertFalse(service.isShowing(firstUri))
        assertTrue(service.isShowing(secondUri))
        assertEquals(listOf("assume second;"), counterExampleTexts(secondEditor))

        service.show(firstUri, firstEditor.document) { CompletableFuture.completedFuture(listOf(trace("assume first;"))) }
        dispatchEvents()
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
