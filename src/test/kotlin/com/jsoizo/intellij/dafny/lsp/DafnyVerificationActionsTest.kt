package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.domain.DafnyVerifiable
import com.jsoizo.intellij.dafny.domain.DafnyVerificationStatus
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.SourcePosition
import com.jsoizo.intellij.dafny.domain.VerificationEvent
import org.eclipse.lsp4j.Position

class DafnyVerificationActionsTest : BasePlatformTestCase() {
    fun testTheMethodWhoseNameStartsAtOrAboveTheCaretIsChosen() {
        myFixture.configureByText("a.dfy", TWO_METHODS)
        showStatus()
        val cases = mapOf(
            LogicalPosition(0, 0) to ABS,
            LogicalPosition(3, 7) to ABS,
            LogicalPosition(5, 0) to ABS,
            LogicalPosition(6, 0) to GOOD,
            LogicalPosition(9, 2) to GOOD,
        )

        for ((caret, expected) in cases) {
            myFixture.editor.caretModel.moveToLogicalPosition(caret)

            assertEquals(caret.toString(), expected?.toSourcePosition(), methodAtCaret(project, myFixture.editor, myFixture.file.virtualFile)?.nameStart)
        }
    }

    fun testActionsAreDisabledAboveTheFirstMethod() {
        myFixture.configureByText("a.dfy", "<caret>// header\n$TWO_METHODS")
        showStatus(lineOffset = 1)

        assertFalse(myFixture.testAction(DafnyVerifyMethodAction()).isEnabled)
        assertFalse(myFixture.testAction(DafnyCancelVerificationAction()).isEnabled)
    }

    fun testActionsAreEnabledInsideAMethod() {
        myFixture.configureByText("a.dfy", TWO_METHODS.replace("y := x;", "y := <caret>x;"))
        showStatus()

        assertTrue(myFixture.testAction(DafnyVerifyMethodAction()).isEnabledAndVisible)
        assertTrue(myFixture.testAction(DafnyCancelVerificationAction()).isEnabledAndVisible)
    }

    fun testActionsAreHiddenOutsideDafnyFiles() {
        myFixture.configureByText("a.txt", "method Abs")

        assertFalse(myFixture.testAction(DafnyVerifyMethodAction()).isVisible)
        assertFalse(myFixture.testAction(DafnyCancelVerificationAction()).isVisible)
    }

    fun testActionsAreInTheEditorPopupMenu() {
        val actionManager = ActionManager.getInstance()
        val popup = actionManager.getAction(IdeActions.GROUP_EDITOR_POPUP) as DefaultActionGroup
        val ids = popup.getChildActionsOrStubs().mapNotNull { actionManager.getId(it) }

        assertContainsElements(ids, "Dafny.VerifyMethodAtCaret", "Dafny.CancelVerification")
    }

    private fun showStatus(lineOffset: Int = 0) {
        val uri = DafnyLspClientDescriptor(project).getFileUri(myFixture.file.virtualFile)
        val verifiables = listOf(ABS, GOOD).map { DafnyVerifiable(SourcePosition(it.line + lineOffset, it.character), DafnyVerificationStatus.STALE) }
        DafnyVerificationStatusService.getInstance(project).dispatch(VerificationEvent.Symbols(DocumentUri(uri), verifiables))
    }

    private companion object {
        val ABS = Position(0, 7)
        val GOOD = Position(6, 7)

        val TWO_METHODS = """
            method Abs(x: int) returns (y: int)
              ensures y >= 0
            {
              y := x;
            }

            method Good(x: int) returns (y: int)
              ensures y == x
            {
              y := x;
            }
        """.trimIndent()
    }
}
