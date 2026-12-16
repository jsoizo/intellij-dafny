package io.github.jsoizo.intellij.dafny

import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.options.colors.ColorSettingsPage
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.EditorNotificationProvider
import io.github.jsoizo.intellij.dafny.highlighting.DafnyColorSettingsPage
import io.github.jsoizo.intellij.dafny.lexer.DafnyTokenTypes
import io.github.jsoizo.intellij.dafny.lsp.DafnyConfigurable
import io.github.jsoizo.intellij.dafny.lsp.DafnyEditorNotificationProvider
import io.github.jsoizo.intellij.dafny.lsp.DafnyLspIntegrationProvider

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

    fun testLanguageServerIntegrationIsRegistered() {
        val providers = ExtensionPointName<LspIntegrationProvider>("com.intellij.platform.lsp.integrationProvider").extensionList
        assertTrue(providers.any { it is DafnyLspIntegrationProvider })
    }

    fun testSettingsPageIsUnderLanguagesAndFrameworks() {
        val page = Configurable.PROJECT_CONFIGURABLE.getExtensions(project)
            .single { it.instanceClass == DafnyConfigurable::class.java.name }
        assertEquals("language", page.parentId)
    }

    fun testEditorBannerIsRegistered() {
        assertTrue(EditorNotificationProvider.EP_NAME.getExtensions(project).any { it is DafnyEditorNotificationProvider })
    }
}
