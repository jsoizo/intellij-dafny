package com.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonParser
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileEditorManager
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

    fun testResponseParsingKeepsTypedItemsAndSkipsMalformedValues() {
        val parsed = parseCounterExampleResponse(
            JsonParser.parseString(
                """
                [
                  {"position":{"line":1,"character":2},"assumption":"assume x == 3;"},
                  {"position":{"line":-1,"character":0},"assumption":"invalid line"},
                  {"position":{"line":0,"character":"bad"},"assumption":"invalid character"},
                  {"position":{"line":0,"character":0},"assumption":3}
                ]
                """.trimIndent(),
            ),
        )

        assertEquals(listOf(DafnyCounterExample(SourcePosition(1, 2), "assume x == 3;")), parsed)
        assertEquals(5, DafnyCounterExampleParams(TextDocumentIdentifier("file:///a.dfy")).counterExampleDepth)
    }

    fun testShowingIsIdempotentAndHidingRemovesDisplayedItems() {
        myFixture.configureByText("a.dfy", "method M() {\n  assert false;\n}\n")
        val future = CompletableFuture<List<DafnyCounterExample>>()
        var requests = 0

        service.show(uri(), myFixture.editor.document) { requests++; future }
        service.show(uri(), myFixture.editor.document) { requests++; future }

        assertEquals(1, requests)
        assertTrue(service.isShowing(uri()))
        assertEmpty(traceTexts(myFixture.editor))

        future.complete(listOf(item(line = 1, character = 2, assumption = "assume x == 3;")))
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertEquals(listOf("assume x == 3;"), traceTexts(myFixture.editor))

        service.hide(uri())

        assertFalse(service.isShowing(uri()))
        assertEmpty(traceTexts(myFixture.editor))
    }

    fun testEditingWhileLoadingRejectsTheLateResponse() {
        myFixture.configureByText("a.dfy", "method M() {\n  assert false;\n}\n")
        val future = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri(), myFixture.editor.document) { future }

        WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.insertString(0, "// edited\n") }
        future.complete(listOf(item(line = 1, character = 2, assumption = "stale trace")))
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertFalse(service.isShowing(uri()))
        assertEmpty(traceTexts(myFixture.editor))
    }

    fun testEditingAfterShowingRemovesTheDisplayedTrace() {
        myFixture.configureByText("a.dfy", "method M() {\n  assert false;\n}\n")
        completeTrace(uri(), myFixture.editor.document, "current trace")
        assertEquals(listOf("current trace"), traceTexts(myFixture.editor))

        WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.insertString(0, "// edited\n") }

        assertFalse(service.isShowing(uri()))
        assertEmpty(traceTexts(myFixture.editor))
    }

    fun testEmptyAndInvalidResponsesLeaveNoTraceActive() {
        myFixture.configureByText("a.dfy", "method M() {\n  assert false;\n}\n")
        val empty = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri(), myFixture.editor.document) { empty }
        empty.complete(emptyList())
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertFalse(service.isShowing(uri()))
        assertEmpty(traceTexts(myFixture.editor))

        val invalid = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri(), myFixture.editor.document) { invalid }
        invalid.complete(
            listOf(
                item(line = 20, character = 0, assumption = "outside document"),
                item(line = 1, character = 100, assumption = "outside line"),
            ),
        )
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertFalse(service.isShowing(uri()))
        assertEmpty(traceTexts(myFixture.editor))
    }

    fun testHidingBeforeAResponsePreventsThatResponseFromReturning() {
        myFixture.configureByText("a.dfy", "method M() {\n  assert false;\n}\n")
        val late = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri(), myFixture.editor.document) { late }
        service.hide(uri())

        late.complete(listOf(item(line = 1, character = 2, assumption = "hidden trace")))
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertFalse(service.isShowing(uri()))
        assertEmpty(traceTexts(myFixture.editor))
    }

    fun testTracesBelongToTheirFileAndServerShutdownClearsThem() {
        myFixture.configureByText("a.dfy", "method A() {\n  assert false;\n}\n")
        val firstEditor = myFixture.editor
        val firstFile = myFixture.file.virtualFile
        completeTrace(uri(), firstEditor.document, "trace for a")

        val secondFile = myFixture.addFileToProject("b.dfy", "method B() {\n  assert false;\n}\n").virtualFile
        val secondEditor = FileEditorManager.getInstance(project).openTextEditor(
            com.intellij.openapi.fileEditor.OpenFileDescriptor(project, secondFile),
            true,
        )!!
        completeTrace(DocumentUri(DafnyLspClientDescriptor(project).getFileUri(secondFile)), secondEditor.document, "trace for b")

        assertEquals(listOf("trace for a"), traceTexts(firstEditor))
        assertEquals(listOf("trace for b"), traceTexts(secondEditor))

        service.hide(DocumentUri(DafnyLspClientDescriptor(project).getFileUri(firstFile)))
        assertEmpty(traceTexts(firstEditor))
        assertEquals(listOf("trace for b"), traceTexts(secondEditor))

        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertFalse(service.isShowing(DocumentUri(DafnyLspClientDescriptor(project).getFileUri(secondFile))))
        assertEmpty(traceTexts(secondEditor))
    }

    fun testReopeningTheFileShowsItsVisibleTraceAgain() {
        myFixture.configureByText("a.dfy", "method M() {\n  assert false;\n}\n")
        val file = myFixture.file.virtualFile
        completeTrace(uri(), myFixture.editor.document, "current trace")

        FileEditorManager.getInstance(project).closeFile(file)
        myFixture.openFileInEditor(file)

        assertEquals(listOf("current trace"), traceTexts(myFixture.editor))
    }

    fun testSameLineItemsShareOneInlay() {
        myFixture.configureByText("a.dfy", "method M() {\n  assert false;\n}\n")
        completeTrace(
            uri(),
            myFixture.editor.document,
            "first",
            "second",
        )

        assertEquals(listOf("first   second"), traceTexts(myFixture.editor))
    }

    fun testShowAndHideActionsFollowTheTraceState() {
        myFixture.configureByText("a.dfy", "method M() {}\n")
        assertFalse(myFixture.testAction(DafnyHideCounterExampleTraceAction()).isEnabled)
        val pending = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri(), myFixture.editor.document) { pending }

        assertFalse(myFixture.testAction(DafnyShowCounterExampleTraceAction()).isEnabled)
        myFixture.testAction(DafnyHideCounterExampleTraceAction())

        assertFalse(service.isShowing(uri()))
        assertFalse(myFixture.testAction(DafnyHideCounterExampleTraceAction()).isEnabled)
    }

    fun testActionsAreInTheEditorPopupMenu() {
        val popup = ActionManager.getInstance().getAction(IdeActions.GROUP_EDITOR_POPUP) as DefaultActionGroup
        val ids = popup.getChildActionsOrStubs().mapNotNull { ActionManager.getInstance().getId(it) }
        assertContainsElements(ids, "Dafny.ShowCounterExampleTrace", "Dafny.HideCounterExampleTrace")
    }

    private fun completeTrace(uri: DocumentUri, document: Document, vararg assumptions: String) {
        val response = CompletableFuture<List<DafnyCounterExample>>()
        service.show(uri, document) { response }
        response.complete(assumptions.map { item(line = 1, character = 2, it) })
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
    }

    private fun traceTexts(editor: Editor): List<String> =
        editor.inlayModel.getAfterLineEndElementsInRange(0, editor.document.textLength)
            .map { it.renderer.toString() }

    private fun uri(): DocumentUri = DocumentUri(DafnyLspClientDescriptor(project).getFileUri(myFixture.file.virtualFile))

    private fun item(line: Int, character: Int, assumption: String) =
        DafnyCounterExample(SourcePosition(line, character), assumption)
}
