package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.jsoizo.intellij.dafny.highlighting.DafnyColorSettingsPage
import io.github.jsoizo.intellij.dafny.highlighting.GHOST_CODE
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range

class DafnyGhostHighlighterTest : BasePlatformTestCase() {
    private val highlighter get() = DafnyGhostHighlighter.getInstance(project)

    fun testGhostRangesGetTheGhostCodeColor() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)

        highlighter.show(ghosts(version = null, GHOST_VAR)) { 1 }

        assertEquals(listOf("ghost var g := x;"), ghostTexts())
    }

    fun testANewerNotificationReplacesTheGhostRanges() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        highlighter.show(ghosts(version = 3, GHOST_VAR)) { 3 }

        highlighter.show(ghosts(version = 3, Range(Position(4, 2), Position(4, 9)))) { 3 }

        assertEquals(listOf("y := x;"), ghostTexts())
    }

    fun testGhostRangesForAnOlderDocumentVersionAreDropped() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)

        highlighter.show(ghosts(version = 4, GHOST_VAR)) { 5 }

        assertEmpty(ghostTexts())
    }

    fun testClosingTheFileRemovesTheGhostColor() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        val document = myFixture.editor.document
        highlighter.show(ghosts(version = null, GHOST_VAR)) { 1 }

        FileEditorManager.getInstance(project).closeFile(myFixture.file.virtualFile)

        assertEmpty(ghostTexts(document))
    }

    fun testStoppingTheServerRemovesTheGhostColor() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        highlighter.show(ghosts(version = null, GHOST_VAR)) { 1 }

        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertEmpty(ghostTexts())
    }

    fun testTheColorSettingsPageShowsTheGhostCodeColor() {
        val page = DafnyColorSettingsPage()

        assertContainsElements(page.attributeDescriptors.map { it.key }, GHOST_CODE)
        val tag = page.additionalHighlightingTagToDescriptorMap.entries.single { it.value == GHOST_CODE }.key
        assertTrue(page.demoText, page.demoText.contains("<$tag>ghost "))
    }

    private fun ghosts(version: Int?, vararg ranges: Range) =
        DafnyGhostRanges(DafnyLspClientDescriptor(project).getFileUri(myFixture.file.virtualFile), version, ranges.toList())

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
