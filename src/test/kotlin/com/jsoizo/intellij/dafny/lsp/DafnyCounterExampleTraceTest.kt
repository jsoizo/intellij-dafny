package com.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonParser
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.domain.DafnyCounterExample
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
                  {"position":{"line":0,"character":0},"assumption":"  "},
                  null
                ]
            """.trimIndent(),
        )

        val item = parseCounterExampleResponse(response).single()
        assertEquals(SourcePosition(0, 2), item.position)
        assertEquals("x == 1", item.assumption)
        assertEmpty(parseCounterExampleResponse(JsonParser.parseString("{}")))
    }

    fun testLateResponseAfterEditingCannotReplaceANewRequest() {
        configureFile()
        val file = myFixture.file.virtualFile
        val future = CompletableFuture<List<DafnyCounterExample>>()
        service.show(file) { future }

        future.complete(listOf(trace("old")))
        editDocument()
        val retry = CompletableFuture<List<DafnyCounterExample>>()
        service.show(file) { retry }
        dispatchEvents()
        assertEmpty(counterExampleTexts())
        val items = mutableListOf(trace("new"), trace("outside", line = 20), trace("too far", character = 100))
        retry.complete(items)
        items.clear()
        dispatchEvents()

        assertEquals(listOf("new"), counterExampleTexts())

        editDocument()

        assertFalse(service.isShowing(file))
        assertEmpty(counterExampleTexts())
    }

    fun testHideDuringStartupDoesNotReplaceARetry() {
        configureFile()
        val file = myFixture.file.virtualFile
        val pending = CompletableFuture<List<DafnyCounterExample>>()
        service.show(file) {
            service.hide(file)
            service.show(file) { CompletableFuture.completedFuture(listOf(trace("retry"))) }
            pending
        }
        dispatchEvents()

        assertTrue(pending.isCancelled)
        assertEquals(listOf("retry"), counterExampleTexts())
    }

    fun testInvalidAndFailedRequestsAllowRetry() {
        configureFile()
        val file = myFixture.file.virtualFile

        show(file, listOf(trace("outside", line = 20), trace("too far", character = 100)))
        assertFalse(service.isShowing(file))
        service.show(file) { throw IllegalStateException("request failed") }
        assertFalse(service.isShowing(file))
        service.show(file) {
            CompletableFuture.failedFuture(IllegalStateException("request failed"))
        }
        dispatchEvents()
        assertFalse(service.isShowing(file))
        assertEmpty(counterExampleTexts())
    }

    fun testTracesArePerFileAndVisibleTraceReturnsWhenFileReopens() {
        configureFile()
        val firstFile = myFixture.file.virtualFile
        val secondFile = myFixture.addFileToProject("b.dfy", SOURCE).virtualFile

        val pending = CompletableFuture<List<DafnyCounterExample>>()
        service.show(firstFile) { pending }
        FileEditorManager.getInstance(project).closeFile(firstFile)
        dispatchEvents()
        assertTrue(pending.isCancelled)
        myFixture.openFileInEditor(firstFile)
        show(firstFile, listOf(trace("assume x == 1;"), trace("assume x != 0;")))
        myFixture.openFileInEditor(secondFile)
        show(secondFile, listOf(trace("assume second;")))
        val secondEditor = (FileEditorManager.getInstance(project).getEditors(secondFile).single() as TextEditor).editor
        assertEquals(listOf("assume second;"), counterExampleTexts(secondEditor))

        FileEditorManager.getInstance(project).closeFile(firstFile)
        myFixture.openFileInEditor(firstFile)
        val firstEditor = (FileEditorManager.getInstance(project).getEditors(firstFile).single() as TextEditor).editor
        assertEquals(listOf("assume x == 1;   assume x != 0;"), counterExampleTexts(firstEditor))
        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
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
        val file = myFixture.file.virtualFile
        show(file, listOf(trace("old")))
        WriteCommandAction.runWriteCommandAction(project) { file.rename(this, "renamed.dfy") }
        dispatchEvents()
        assertEmpty(counterExampleTexts())
        assertFalse(service.isShowing(file))
    }

    private fun configureFile() {
        myFixture.configureByText("a.dfy", SOURCE)
    }

    private fun trace(assumption: String, line: Int = 0, character: Int = 0) =
        requireNotNull(DafnyCounterExample.create(line, character, assumption))

    private fun show(file: VirtualFile, items: List<DafnyCounterExample>) {
        service.show(file) { CompletableFuture.completedFuture(items) }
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
