package io.github.jsoizo.intellij.dafny

import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.jsoizo.intellij.dafny.lexer.DafnyLexer
import java.io.File

// The editor relexes from a couple of tokens before each edit, so typing must agree with a full lex of the result.
class DafnyIncrementalHighlightingTest : BasePlatformTestCase() {
    fun testTypingBeforeSemicolon() = assertEmpty(SNIPPETS.mapNotNull { typeInto("method M() {\n  var c := <caret>;\n}\n", it) })

    fun testTypingAtEndOfFile() = assertEmpty(SNIPPETS.mapNotNull { typeInto("<caret>", it) })

    fun testTypingSample() {
        assertNull(typeInto("<caret>;", File("src/test/testData/lexer/Sample.dfy").readText(), "Sample.dfy"))
    }

    private fun typeInto(template: String, snippet: String, label: String = quote(snippet)): String? {
        myFixture.configureByText("a.dfy", template)
        snippet.forEachIndexed { i, c ->
            myFixture.type(c)
            mismatch()?.let { return "typing $label, after ${quote(snippet.take(i + 1).takeLast(20))}: $it" }
        }
        return null
    }

    private fun mismatch(): String? {
        val actual = editorTokens()
        val expected = fullLexTokens(myFixture.editor.document.text)
        if (actual == expected) return null
        val first = actual.indices.firstOrNull { it >= expected.size || actual[it] != expected[it] } ?: actual.size
        val from = maxOf(0, first - 2)
        return "editor ${actual.drop(from).take(6)} vs full lex ${expected.drop(from).take(6)}"
    }

    private fun editorTokens(): List<String> {
        val iterator = (myFixture.editor as EditorEx).highlighter.createIterator(0)
        val text = myFixture.editor.document.charsSequence
        return buildList {
            while (!iterator.atEnd()) {
                add("${iterator.tokenType} ${quote(text.subSequence(iterator.start, iterator.end))}")
                iterator.advance()
            }
        }
    }

    private fun fullLexTokens(text: String): List<String> {
        val lexer = DafnyLexer()
        lexer.start(text)
        return buildList {
            while (lexer.tokenType != null) {
                add("${lexer.tokenType} ${quote(lexer.tokenText)}")
                lexer.advance()
            }
        }
    }

    private fun quote(s: CharSequence) = "<" + s.toString().replace("\n", "\\n") + ">"

    companion object {
        private val SNIPPETS = listOf(
            """'\n'""",
            """'\''""",
            """'\U{1F680}'""",
            """'A'""",
            """'\\'""",
            """'\u0041'""",
            "'あ'",
            "2e-5",
            "1.5e-3",
            "3.141_59e-10",
            "0xFF_ff",
            "1_000_000",
            "[1..2]",
            """"tab\t \"q\" \U{1F_680}"""",
            """"a\\"""",
            "@\"C:\\x \"\"q\"\"\"",
            "@\"a\nb\"",
            "/* a /* b */ c */",
            "// c",
            "{:verify false}",
            "@IsolateAssertions",
            "x !in s",
            "!inside",
            "array10?",
            "array2?<real>",
            "bv32",
            "object?",
            "old@pre(x)",
            "fresh@L(o)",
            "F@L(x)",
            "<==> ==> -->",
            "x' a?",
        )
    }
}
