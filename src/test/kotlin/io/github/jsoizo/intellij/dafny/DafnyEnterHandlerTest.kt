package io.github.jsoizo.intellij.dafny

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class DafnyEnterHandlerTest : BasePlatformTestCase() {
    fun testEnterBeforeStatementOnSameLineClosesBraceAtLineEnd() {
        myFixture.configureByText("a.dfy", "if c {<caret>x := 1;")
        myFixture.type('\n')
        myFixture.checkResult("if c {\n<caret>x := 1;\n}")
    }

    fun testEnterAtLineEndInsertsClosingBraceOnItsOwnLine() {
        myFixture.configureByText("a.dfy", "method M() {<caret>")
        myFixture.type('\n')
        myFixture.checkResult("method M() {\n<caret>\n}")
    }

    // The attribute after the caret closes with "}", which would cancel the open "{" if "{:" were not a structural brace.
    fun testEnterClosesBraceInFileWithAttributes() {
        myFixture.configureByText("a.dfy", "method {:test} M() {<caret>\nmethod {:a} N()")
        myFixture.type('\n')
        myFixture.checkResult("method {:test} M() {\n<caret>\n}\nmethod {:a} N()")
    }
}
