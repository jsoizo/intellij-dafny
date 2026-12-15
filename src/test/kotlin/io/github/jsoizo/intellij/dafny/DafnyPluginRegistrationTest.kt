package io.github.jsoizo.intellij.dafny

import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.options.colors.ColorSettingsPage
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.jsoizo.intellij.dafny.highlighting.DafnyColorSettingsPage
import io.github.jsoizo.intellij.dafny.lexer.DafnyTokenTypes

class DafnyPluginRegistrationTest : BasePlatformTestCase() {
    fun testDfyFileIsHighlightedByTheDafnyLexer() {
        myFixture.configureByText("a.dfy", "method")
        assertEquals(DafnyFileType, myFixture.file.virtualFile.fileType)
        val iterator = (myFixture.editor as EditorEx).highlighter.createIterator(0)
        assertEquals(DafnyTokenTypes.KEYWORD, iterator.tokenType)
    }

    fun testColorSettingsPageIsRegistered() {
        assertTrue(ColorSettingsPage.EP_NAME.extensionList.any { it is DafnyColorSettingsPage })
    }
}
