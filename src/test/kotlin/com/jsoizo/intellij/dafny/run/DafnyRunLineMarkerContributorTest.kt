package com.jsoizo.intellij.dafny.run

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class DafnyRunLineMarkerContributorTest : BasePlatformTestCase() {
    private val contributor = DafnyRunLineMarkerContributor()

    fun testInfoAppearsOnlyOnATestDeclarationNameLeaf() {
        val text = """
            module A {
              method {:test} T() {}
              method {:testFoo} NotTest() {}
              function {:test} F(): int { 1 }
              method Plain() {}
              class C {
                method {:test} InClass() {}
              }
            }
        """.trimIndent() + "\n"
        myFixture.configureByText("tests.dfy", text)

        val marked = leaves(myFixture.file).mapNotNull { element -> contributor.getInfo(element)?.let { element to it } }

        assertEquals(1, marked.size)
        val (element, info) = marked.single()
        assertEquals("T", element.text)
        assertEquals(text.indexOf("T()"), element.textRange.startOffset)
        assertNotNull(info.icon)
        assertEquals(1, info.actions.size)
        assertEquals("Run test A.T", info.tooltipProvider.apply(element))
    }

    fun testNestedModuleTestsUseQualifiedTooltips() {
        val text = "module A { module B { method {:test} T'?() {} } }\nmethod {:test} Top() {}\n"
        myFixture.configureByText("nested.dfy", text)

        val tooltips = leaves(myFixture.file).mapNotNull { element ->
            contributor.getInfo(element)?.let { element.text to it.tooltipProvider.apply(element) }
        }

        assertEquals(
            listOf("T'?" to "Run test A.B.T'?", "Top" to "Run test Top"),
            tooltips,
        )
    }

    fun testNonTestDafnyAndPlainTextFilesHaveNoMarkerInfo() {
        myFixture.configureByText("comments.dfy", "// method {:test} Fake() {}\nmethod Plain() {}\n")
        assertTrue(leaves(myFixture.file).flatMap { listOfNotNull(contributor.getInfo(it)) }.isEmpty())

        myFixture.configureByText("notes.txt", "method {:test} T() {}\n")
        assertTrue(leaves(myFixture.file).flatMap { listOfNotNull(contributor.getInfo(it)) }.isEmpty())
    }

    fun testCachedTestsUpdateAfterAnEdit() {
        myFixture.configureByText("edit.dfy", "method {:test} One() {}\n")
        assertEquals(1, markerCount())

        WriteCommandAction.runWriteCommandAction(project) {
            val document = myFixture.editor.document
            document.insertString(document.textLength, "method {:test} Two() {}\n")
        }
        PsiDocumentManager.getInstance(project).commitAllDocuments()

        assertEquals(2, markerCount())
    }

    private fun markerCount(): Int =
        leaves(myFixture.file).count { contributor.getInfo(it) != null }

    private fun leaves(file: PsiFile): List<PsiElement> =
        generateSequence(file.node.firstChildNode) { it.treeNext }
            .map { it.psi }
            .toList()
}
