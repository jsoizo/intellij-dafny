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

        highlighter.show(ghosts(GHOST_VAR))

        assertEquals(listOf("ghost var g := x;"), ghostTexts())
    }

    fun testALaterNotificationReplacesTheGhostRanges() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        highlighter.show(ghosts(GHOST_VAR))

        highlighter.show(ghosts(Range(Position(4, 2), Position(4, 9))))

        assertEquals(listOf("y := x;"), ghostTexts())
    }

    fun testReopeningTheFileShowsTheGhostColorOnce() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        val file = myFixture.file.virtualFile
        val document = myFixture.editor.document
        highlighter.show(ghosts(GHOST_VAR))

        FileEditorManager.getInstance(project).closeFile(file)
        myFixture.openFileInEditor(file)

        assertEquals(listOf("ghost var g := x;"), ghostTexts(document))
    }

    fun testStoppingTheServerRemovesTheGhostColor() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        highlighter.show(ghosts(GHOST_VAR))

        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        assertEmpty(ghostTexts())
    }

    fun testReopeningAfterTheServerStopsShowsNoGhostColor() {
        myFixture.configureByText("a.dfy", GHOST_METHOD)
        val file = myFixture.file.virtualFile
        val document = myFixture.editor.document
        highlighter.show(ghosts(GHOST_VAR))
        DafnyLspClientDescriptor(project).lspServerListener.serverStopped(true)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

        FileEditorManager.getInstance(project).closeFile(file)
        myFixture.openFileInEditor(file)

        assertEmpty(ghostTexts(document))
    }

    fun testTheColorSettingsPageShowsTheGhostCodeColor() {
        val page = DafnyColorSettingsPage()

        assertContainsElements(page.attributeDescriptors.map { it.key }, GHOST_CODE)
        val tag = page.additionalHighlightingTagToDescriptorMap.entries.single { it.value == GHOST_CODE }.key
        assertTrue(page.demoText, page.demoText.contains("<$tag>ghost "))
    }

    private fun ghosts(vararg ranges: Range) =
        DafnyGhostRanges(DafnyLspClientDescriptor(project).getFileUri(myFixture.file.virtualFile), ranges.toList())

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
