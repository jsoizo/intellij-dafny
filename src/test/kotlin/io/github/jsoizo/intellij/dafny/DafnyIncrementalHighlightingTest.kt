package io.github.jsoizo.intellij.dafny

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.jsoizo.intellij.dafny.lexer.DafnyLexer
import java.io.File

// The editor relexes from a couple of tokens before each edit, so typing must agree with a full lex of the result.
class DafnyIncrementalHighlightingTest : BasePlatformTestCase() {
    fun testTypingBeforeSemicolon() = assertEmpty(SNIPPETS.mapNotNull { typeInto("method M() {\n  var c := <caret>;\n}\n", it) })

    fun testTypingAtEndOfFile() = assertEmpty(SNIPPETS.mapNotNull { typeInto("<caret>", it) })

    fun testTypingSample() {
        assertNull(typeInto("<caret>;", sampleText(), "Sample.dfy"))
    }

    // Each edit changes the type of a token to its left, or of one up to the next state-0 token to its right.
    fun testEditsThatRetypeNeighbouringTokens() = assertEmpty(
        listOfNotNull(
            edits("var y := foo;", { insert(12, "(") }, { delete(12, 13) }),
            edits("var y := foo ;", { insert(13, "(") }, { delete(13, 14) }),
            edits("var y := foo x;", { insert(13, "(") }, { delete(13, 14) }),
            edits("clas Foo {}", { insert(4, "s") }, { delete(4, 5) }),
            edits("method Foo() {}", { delete(5, 6) }, { insert(5, "d") }),
            edits("class C extends A, B {}", { delete(14, 15) }, { insert(14, "s") }),
            edits("method /* c */ Foo()", { replace(0, 6, "class") }, { replace(0, 5, "extends") }),
            edits("method Foo()", { insert(7, "/* ") }, { insert(10, "*/ ") }),
            edits("old@L(x)", { delete(3, 4) }, { insert(3, "@") }),
        ),
    )

    // Every one-character deletion and every inserted "(" in the sample must leave the editor equal to a full lex.
    fun testDeletingEachCharacterOfSample() {
        val text = sampleText()
        configure(text)
        val failures = text.indices.mapNotNull { i ->
            change { delete(i, i + 1) }
            val afterDelete = mismatch()
            change { insert(i, text[i].toString()) }
            afterDelete?.let { "deleting offset $i: $it" } ?: mismatch()?.let { "restoring offset $i: $it" }
        }
        assertEmpty(failures.take(5))
    }

    fun testInsertingParenAtEachOffsetOfSample() {
        val text = sampleText()
        configure(text)
        val failures = (0..text.length).mapNotNull { i ->
            change { insert(i, "(") }
            val afterInsert = mismatch()
            change { delete(i, i + 1) }
            afterInsert?.let { "inserting at offset $i: $it" } ?: mismatch()?.let { "removing at offset $i: $it" }
        }
        assertEmpty(failures.take(5))
    }

    private fun edits(text: String, vararg steps: Document.() -> Unit): String? {
        configure(text)
        steps.forEachIndexed { i, step ->
            change(step)
            mismatch()?.let { return "${quote(text)} after edit ${i + 1}: $it" }
        }
        return null
    }

    private fun configure(text: String) {
        myFixture.configureByText("a.dfy", text)
        mismatch()?.let { fail("initial highlighting of ${quote(text)}: $it") }
    }

    private fun change(step: Document.() -> Unit) =
        WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.step() }

    private fun Document.insert(offset: Int, s: String) = insertString(offset, s)
    private fun Document.delete(start: Int, end: Int) = deleteString(start, end)
    private fun Document.replace(start: Int, end: Int, s: String) = replaceString(start, end, s)

    private fun sampleText() = File("src/test/testData/lexer/Sample.dfy").readText()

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
            "function method Foo(x)",
            "twostate lemma L()",
            "least predicate P(x)",
            "ghost method M<T>(x)",
            "class C extends A, M.B /* c */ {",
            "datatype D<T> = Nil | Cons(h: T)",
            "type T = int",
            "constructor ()",
            "method /* c */ // d\n Foo()",
            "method {:axiom} Foo()",
            "method {:test} TestFoo()",
            "function {:opaque} F(x)",
            "lemma {:induction false} L()",
            "method {:a} {:b 1, \"x\"} M()",
            "newtype {:nativeType \"byte\"} byte = int",
            "class {:autocontracts} C",
            "method {:c class, f(y) /* } */} M()",
            "class\nmethod M",
            "trait /* open",
            "foo (x)",
            "foo\n(x)",
            "foo /* c */ (x)",
            "foo // c\n(x)",
            "f<int>(x)",
            "old(x) fresh (o) if (b)",
            "for i := 0 to n",
            "for i := n downto 0",
        )
    }
}
