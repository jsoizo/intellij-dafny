package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.editor.impl.view.IterationState
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.VerificationEvent
import com.jsoizo.intellij.dafny.highlighting.DafnyColorSettingsPage
import com.jsoizo.intellij.dafny.highlighting.GHOST_CODE
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import java.awt.Font

class DafnyGhostHighlighterTest : BasePlatformTestCase() {
    private val highlighter get() = DafnyVerificationStatusService.getInstance(project)

    fun testRenamingParentDirectoryDropsGhostRanges() {
        val file = myFixture.addFileToProject("nested/a.dfy", GHOST_METHOD).virtualFile
        myFixture.openFileInEditor(file)
        highlighter.dispatch(ghosts(GHOST_VAR))
        assertEquals(listOf("ghost var g := x;"), ghostTexts())
        WriteCommandAction.runWriteCommandAction(project) { file.parent.rename(this, "renamed") }
        assertEmpty(ghostTexts())
    }

    fun testNewDiagnosticsReplaceOldRangesAndIgnoreInvalidPositions() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        highlighter.dispatch(ghosts(GHOST_VAR))

        assertEquals(listOf("ghost var g := x;"), ghostTexts())
        val descriptor = DafnyLspClientDescriptor(project)
        val client = DafnyLsp4jClient(IgnoringNotificationsHandler, descriptor)
        val ranges = listOf(
            Range(Position(-1, 0), Position(0, 0)),
            Range(Position(3, -1), Position(3, 2)),
            Range(Position(4, 0), Position(3, 2)),
            Range(Position(3, 3), Position(3, 2)),
            Range(Position(4, 2), Position(4, Int.MAX_VALUE)),
        )
        val uri = descriptor.getFileUri(myFixture.file.virtualFile)
        client.ghostDiagnostics(GhostDiagnosticsParams(uri, ranges.map(::GhostDiagnostic)))
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertEquals(listOf("y := x;"), ghostTexts())
    }

    fun testReopeningShowsGhostRangesThatArrivedWhileTheFileWasClosed() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        val file = myFixture.file.virtualFile
        val document = myFixture.editor.document
        highlighter.dispatch(ghosts(GHOST_VAR))
        FileEditorManager.getInstance(project).closeFile(file)
        highlighter.dispatch(ghosts(Range(Position(4, 2), Position(4, 9))))

        myFixture.openFileInEditor(file)

        assertEquals(listOf("y := x;"), ghostTexts(document))
    }

    fun testReopeningAfterDeletingTheGhostLineShowsNoGhostColor() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        val file = myFixture.file.virtualFile
        val document = myFixture.editor.document
        highlighter.dispatch(ghosts(GHOST_VAR))
        WriteCommandAction.runWriteCommandAction(project) { document.deleteString(document.getLineStartOffset(3), document.getLineStartOffset(4)) }

        FileEditorManager.getInstance(project).closeFile(file)
        myFixture.openFileInEditor(file)

        assertEmpty(ghostTexts(document))
    }

    fun testReopeningAnEditedFileKeepsTheGhostColorOnTheMovedCode() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        val file = myFixture.file.virtualFile
        val document = myFixture.editor.document
        highlighter.dispatch(ghosts(GHOST_VAR))
        WriteCommandAction.runWriteCommandAction(project) { document.insertString(document.text.indexOf("  ghost var"), "  y := x +\n") }

        FileEditorManager.getInstance(project).closeFile(file)
        myFixture.openFileInEditor(file)

        assertEquals(listOf("ghost var g := x;"), ghostTexts(document))
    }

    fun testReopeningUsesANewNotificationEvenWhenItsRangesAreTheSame() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        val file = myFixture.file.virtualFile
        val document = myFixture.editor.document
        val notification = ghosts(GHOST_VAR)
        highlighter.dispatch(notification)
        val ghostStart = document.text.indexOf("  ghost var")
        WriteCommandAction.runWriteCommandAction(project) { document.insertString(ghostStart, "  // refreshed here\n") }
        FileEditorManager.getInstance(project).closeFile(file)

        highlighter.dispatch(notification)
        myFixture.openFileInEditor(file)

        assertEquals(listOf("// refreshed here"), ghostTexts(document))
    }

    fun testStoppingTheServerRemovesTheGhostColor() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        highlighter.dispatch(ghosts(GHOST_VAR))

        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertEmpty(ghostTexts())
    }

    fun testReopeningAfterTheServerStopsShowsNoGhostColor() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        val file = myFixture.file.virtualFile
        val document = myFixture.editor.document
        highlighter.dispatch(ghosts(GHOST_VAR))
        FileEditorManager.getInstance(project).closeFile(file)
        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        myFixture.openFileInEditor(file)

        assertEmpty(ghostTexts(document))
    }

    fun testEverySchemeShowsGhostCodeInItalicsWithoutColors() {
        EditorColorsManager.getInstance().allSchemes.forEach { scheme ->
            val attributes = scheme.getAttributes(GHOST_CODE)
            assertEquals(scheme.name, Font.ITALIC, attributes.fontType)
            assertNull(scheme.name, attributes.foregroundColor)
            assertNull(scheme.name, attributes.backgroundColor)
            assertFalse(scheme.name, attributes.hasEffects())
        }
    }

    fun testGhostCodeKeepsItsSyntaxColor() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)

        highlighter.dispatch(ghosts(GHOST_VAR))

        val editor = myFixture.editor as EditorEx
        val ghostKeyword = editor.document.text.indexOf("ghost")
        val syntax = editor.highlighter.createIterator(ghostKeyword).textAttributes
        val rendered = IterationState(editor, ghostKeyword, ghostKeyword + 1, null, false, false, false, false).mergedAttributes
        assertEquals(syntax.foregroundColor, rendered.foregroundColor)
        assertTrue(rendered.fontType and Font.ITALIC != 0)
    }

    fun testTheColorSettingsPageShowsTheGhostCodeColor() {
        val page = DafnyColorSettingsPage()

        assertContainsElements(page.attributeDescriptors.map { it.key }, GHOST_CODE)
        val tag = page.additionalHighlightingTagToDescriptorMap.entries.single { it.value == GHOST_CODE }.key
        assertTrue(page.demoText, page.demoText.contains("<$tag>ghost "))
    }

    private fun ghosts(vararg ranges: Range) =
        VerificationEvent.Ghosts(
            DocumentUri(DafnyLspClientDescriptor(project).getFileUri(myFixture.file.virtualFile)),
            ranges.map { requireNotNull(it.toSourceRange()) },
        )

    private fun ghostTexts(document: Document = myFixture.editor.document): List<String> =
        DocumentMarkupModel.forDocument(document, project, true).allHighlighters
            .filter { it.isValid && it.textAttributesKey == GHOST_CODE }
            .map { document.getText(it.textRange) }

    private companion object {
        val GHOST_VAR = Range(Position(3, 2), Position(3, 19))

        val GHOST_METHOD = """
            method Good(x: int) returns (y: int)
              ensures y == x
            {
              ghost var g := x;
              y := x;
            }
        """.trimIndent()
    }
}
