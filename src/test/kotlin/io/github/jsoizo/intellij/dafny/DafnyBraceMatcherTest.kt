package io.github.jsoizo.intellij.dafny

import com.intellij.codeInsight.highlighting.BraceMatchingUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.jsoizo.intellij.dafny.lexer.DafnyLexer
import io.github.jsoizo.intellij.dafny.lexer.DafnyTokenTypes as T

class DafnyBraceMatcherTest : BasePlatformTestCase() {
    fun testParenthesesAndBrackets() {
        val text = "a[(i)]"
        assertMatch(text, 1, 5)
        assertMatch(text, 2, 4)
    }

    fun testAttribute() = assertMatch("{:attr}", 0, 6)

    fun testAttributeBetweenMethodKeywordAndName() {
        val text = "method {:test} M() { }"
        assertMatch(text, text.indexOf("{:"), text.indexOf("}"))
        assertMatch(text, text.indexOf("("), text.indexOf(")"))
        assertMatch(text, text.lastIndexOf("{"), text.lastIndexOf("}"))
    }

    fun testAttributeInsideBlock() {
        val text = "{ {:a} }"
        assertMatch(text, 0, 7)
        assertMatch(text, 2, 5)
    }

    fun testAtAttributeIsNotABrace() {
        val text = "class C {\n  @IsolateAssertions\n  method M() { }\n}"
        assertMatch(text, text.indexOf("{"), text.lastIndexOf("}"))
        myFixture.configureByText("a.dfy", text)
        myFixture.editor.caretModel.moveToOffset(text.indexOf("@"))
        assertNull(BraceMatchingUtil.computeHighlightingAndNavigationContext(myFixture.editor, myFixture.file))
    }

    fun testTypedParenIsClosedOnlyBeforeWhitespaceOrClosers() {
        myFixture.configureByText("a.dfy", "f<caret> x")
        myFixture.type('(')
        myFixture.checkResult("f(<caret>) x")
        myFixture.configureByText("a.dfy", "f<caret>x")
        myFixture.type('(')
        myFixture.checkResult("f(<caret>x")
    }

    // Pins the order of the pairs in DafnyBraceMatcher: it fails if ATTRIBUTE_START comes before LBRACE.
    fun testBlockWithUnclosedParenStillMatches() {
        val text = "method M() { f( }"
        assertMatch(text, text.indexOf("{"), text.indexOf("}"))
    }

    fun testTypingAttributeBracesOvertypesTheInsertedBrace() {
        myFixture.configureByText("a.dfy", "<caret>")
        myFixture.type('{')
        myFixture.checkResult("{<caret>}")
        myFixture.type(':')
        myFixture.checkResult("{:<caret>}")
        myFixture.type('}')
        myFixture.checkResult("{:}<caret>")

        val lexer = DafnyLexer()
        lexer.start(myFixture.editor.document.text)
        val tokens = generateSequence { lexer.tokenType?.also { lexer.advance() } }.toList()
        assertEquals(listOf(T.ATTRIBUTE_START, T.RBRACE), tokens)
    }

    private fun assertMatch(text: String, open: Int, close: Int) {
        fun matchedBrace(offset: Int, forward: Boolean): Int {
            myFixture.configureByText("a.dfy", text)
            myFixture.editor.caretModel.moveToOffset(offset)
            return BraceMatchingUtil.getMatchedBraceOffset(myFixture.editor, forward, myFixture.file)
        }
        assertEquals("forward from $open in <$text>", close, matchedBrace(open, forward = true))
        assertEquals("backward from $close in <$text>", open, matchedBrace(close, forward = false))
    }
}
