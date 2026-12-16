package io.github.jsoizo.intellij.dafny

import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class DafnyCommenterTest : BasePlatformTestCase() {
    fun testCommentLine() = check("<caret>var x := 1;", IdeActions.ACTION_COMMENT_LINE, "//var x := 1;")

    fun testUncommentLine() = check("<caret>//var x := 1;", IdeActions.ACTION_COMMENT_LINE, "var x := 1;")

    fun testCommentBlock() =
        check("var x := <selection>1 + 2</selection>;", IdeActions.ACTION_COMMENT_BLOCK, "var x := /*1 + 2*/;")

    fun testUncommentBlock() = check("var x := /*1 <caret>+ 2*/;", IdeActions.ACTION_COMMENT_BLOCK, "var x := 1 + 2;")

    private fun check(before: String, action: String, after: String) {
        myFixture.configureByText("a.dfy", before)
        myFixture.performEditorAction(action)
        myFixture.checkResult(after)
    }
}
