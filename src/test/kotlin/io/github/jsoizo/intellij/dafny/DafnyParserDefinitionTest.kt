package io.github.jsoizo.intellij.dafny

import com.intellij.codeInspection.LocalInspectionEP
import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.psi.PsiComment
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.jsoizo.intellij.dafny.psi.DafnyFile

class DafnyParserDefinitionTest : BasePlatformTestCase() {
    fun testDfyFileIsADafnyFileWhoseCommentsArePsiComments() {
        val file = myFixture.configureByText("a.dfy", "// line\nmethod M() { /* a /* nested */ b */ }\n")
        assertInstanceOf(file, DafnyFile::class.java)
        val comments = PsiTreeUtil.collectElementsOfType(file, PsiComment::class.java).map { it.text }
        assertEquals(listOf("// line", "/* a /* nested */ b */"), comments)
    }

    fun testSpellcheckerFlagsOnlyComments() {
        val text = "method M(n: nat) {\n  var widht := \"recieve\";\n  for i := n downto 0 { }\n  // a mispeled word\n}\n"
        val spellChecking = LocalInspectionEP.LOCAL_INSPECTION.extensionList
            .single { it.shortName == "SpellCheckingInspection" }.instantiateTool()
        myFixture.enableInspections(spellChecking as LocalInspectionTool)
        fun typos(fileName: String): List<String> {
            myFixture.configureByText(fileName, text)
            return myFixture.doHighlighting().filter { it.severity.name == "TYPO" }.map { it.text }
        }
        // Plain text is spellchecked word by word: proves the inspection runs and would flag the keyword.
        assertContainsElements(typos("a.txt"), "widht", "recieve", "downto", "mispeled")
        assertEquals(listOf("mispeled"), typos("a.dfy"))
    }
}
