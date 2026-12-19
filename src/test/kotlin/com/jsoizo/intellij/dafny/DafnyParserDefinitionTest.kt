package com.jsoizo.intellij.dafny

import com.intellij.codeInspection.LocalInspectionEP
import com.intellij.codeInspection.ex.LocalInspectionToolWrapper
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.psi.PsiComment
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.ExtensionTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.psi.DafnyFile

class DafnyParserDefinitionTest : BasePlatformTestCase() {
    fun testDfyFileIsADafnyFileWhoseCommentsArePsiComments() {
        val file = myFixture.configureByText("a.dfy", "// line\nmethod M() { /* a /* nested */ b */ }\n")
        assertInstanceOf(file, DafnyFile::class.java)
        val comments = PsiTreeUtil.collectElementsOfType(file, PsiComment::class.java).map { it.text }
        assertEquals(listOf("// line", "/* a /* nested */ b */"), comments)
    }

    fun testSpellcheckerFlagsOnlyComments() {
        val text = "method M(n: nat) {\n  var widht := \"recieve\";\n  for i := n downto 0 { }\n  // a mispeled word\n}\n"
        ExtensionTestUtil.maskExtensions(LspIntegrationProvider.EP_NAME, emptyList(), testRootDisposable)
        val spellChecking = LocalInspectionEP.LOCAL_INSPECTION.extensionList
            .single { it.shortName == "SpellCheckingInspection" }
        myFixture.enableInspections(LocalInspectionToolWrapper(spellChecking).tool)
        fun typos(fileName: String): List<String> {
            myFixture.configureByText(fileName, text)
            return myFixture.doHighlighting().filter { it.severity.name == "TYPO" }.map { it.text }
        }
        // Plain text is spellchecked word by word: proves the inspection runs and would flag the keyword.
        assertContainsElements(typos("a.txt"), "widht", "recieve", "downto", "mispeled")
        assertEquals(listOf("mispeled"), typos("spellcheck.dfy"))
    }
}
