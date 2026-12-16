package io.github.jsoizo.intellij.dafny

import com.intellij.lexer.Lexer
import com.intellij.testFramework.LexerTestCase
import io.github.jsoizo.intellij.dafny.lexer.DafnyLexer
import java.io.File

class DafnyLexerTest : LexerTestCase() {
    override fun createLexer(): Lexer = DafnyLexer()
    override fun getDirPath(): String = "src/test/testData/lexer"
    override fun getPathToTestDataFile(extension: String): String =
        File(dirPath, getTestName(false) + extension).absolutePath

    fun testSample() = doFileTest("dfy")

    fun testSampleTokensCoverText() {
        val text = sampleText()
        val lexer = createLexer()
        lexer.start(text)
        val covered = StringBuilder()
        while (lexer.tokenType != null) {
            covered.append(text, lexer.tokenStart, lexer.tokenEnd)
            lexer.advance()
        }
        assertEquals(text, covered.toString())
    }

    fun testSampleRestart() = checkCorrectRestart(sampleText())

    fun testSampleRestartsFromEveryTokenInItsState() = assertRestartsFromEveryToken(sampleText())

    fun testDeclarationsRestartFromEveryTokenInTheirState() = assertRestartsFromEveryToken(
        "class /* a */ C extends A /* b */, M.B {}\nmethod // c\n M() {}\nold@L(x) method /* open",
    )

    fun testAttributesRestartFromEveryTokenInTheirState() = assertRestartsFromEveryToken(
        "method {:a} {:b 1, \"x\" /* } */} M() newtype {:t class} byte = int\nlemma {:c f(x)} /* d */ L()\nfunction {:opaque",
    )

    // The editor restarts only from state 0, but every state must still be fully held by the int the lexer reports.
    private fun assertRestartsFromEveryToken(text: String) {
        val all = tokens(text, 0, 0)
        assertTrue(all.any { it.third != 0 })
        all.forEachIndexed { i, (_, start, state) ->
            assertEquals("restart at $start in state $state", all.drop(i), tokens(text, start, state))
        }
    }

    private fun tokens(text: String, start: Int, state: Int): List<Triple<String, Int, Int>> {
        val lexer = createLexer()
        lexer.start(text, start, text.length, state)
        return buildList {
            while (lexer.tokenType != null) {
                add(Triple(lexer.tokenType.toString(), lexer.tokenStart, lexer.state))
                lexer.advance()
            }
        }
    }

    private fun sampleText(): String = File(dirPath, "Sample.dfy").readText()

    fun testNestedBlockCommentIsOneToken() = doTest(
        "/* a /* b */ c */x",
        """
        BLOCK_COMMENT ('/* a /* b */ c */')
        IDENTIFIER ('x')
        """.trimIndent(),
    )

    fun testUnterminatedNestedBlockCommentRunsToEnd() = doTest(
        "x /* a /* b */ c",
        """
        IDENTIFIER ('x')
        WHITE_SPACE (' ')
        BLOCK_COMMENT ('/* a /* b */ c')
        """.trimIndent(),
    )

    fun testNestedCommentRestart() = checkCorrectRestart("a /* 1 /* 2 */ 3 */ b /* open /* deeper */")

    fun testLineCommentStopsAtNewline() = doTest(
        "// c */\nx",
        """
        LINE_COMMENT ('// c */')
        WHITE_SPACE ('\n')
        IDENTIFIER ('x')
        """.trimIndent(),
    )

    fun testIdentifiersWithTickQuestionUnderscoreAndDigits() = doTest(
        "x' a? _t9 x'' 'ab 'a'b",
        """
        IDENTIFIER ('x'')
        WHITE_SPACE (' ')
        IDENTIFIER ('a?')
        WHITE_SPACE (' ')
        IDENTIFIER ('_t9')
        WHITE_SPACE (' ')
        IDENTIFIER ('x''')
        WHITE_SPACE (' ')
        IDENTIFIER (''ab')
        WHITE_SPACE (' ')
        IDENTIFIER (''a'b')
        """.trimIndent(),
    )

    fun testCharLiterals() = doTest(
        """'a' '\n' '\'' 'A' '\U{1F_680}' 'あ'""",
        """
        CHAR (''a'')
        WHITE_SPACE (' ')
        CHAR (''\n'')
        WHITE_SPACE (' ')
        CHAR (''\''')
        WHITE_SPACE (' ')
        CHAR (''A'')
        WHITE_SPACE (' ')
        CHAR (''\U{1F_680}'')
        WHITE_SPACE (' ')
        CHAR (''あ'')
        """.trimIndent(),
    )

    fun testStrings() = doTest(
        "\"a\\\"b\\U{1F680}\" @\"x\\y \"\"q\"\"\" \"open",
        listOf(
            "STRING ('\"a\\\"b\\U{1F680}\"')",
            "WHITE_SPACE (' ')",
            "STRING ('@\"x\\y \"\"q\"\"\"')",
            "WHITE_SPACE (' ')",
            "STRING ('\"open')",
        ).joinToString("\n"),
    )

    fun testVerbatimStringSpansLines() = doTest(
        "@\"a\nb\" x",
        """
        STRING ('@"a\nb"')
        WHITE_SPACE (' ')
        IDENTIFIER ('x')
        """.trimIndent(),
    )

    fun testArrayAndBitvectorTypes() = doTest(
        "array array? array2 array10? array1 array0 bv0 bv32 bv02 object? set?",
        """
        TYPE ('array')
        WHITE_SPACE (' ')
        TYPE ('array?')
        WHITE_SPACE (' ')
        TYPE ('array2')
        WHITE_SPACE (' ')
        TYPE ('array10?')
        WHITE_SPACE (' ')
        IDENTIFIER ('array1')
        WHITE_SPACE (' ')
        IDENTIFIER ('array0')
        WHITE_SPACE (' ')
        TYPE ('bv0')
        WHITE_SPACE (' ')
        TYPE ('bv32')
        WHITE_SPACE (' ')
        IDENTIFIER ('bv02')
        WHITE_SPACE (' ')
        TYPE ('object?')
        WHITE_SPACE (' ')
        IDENTIFIER ('set?')
        """.trimIndent(),
    )

    fun testKeywordCategories() = doTest(
        "method requires int true integer field",
        """
        KEYWORD ('method')
        WHITE_SPACE (' ')
        SPEC_KEYWORD ('requires')
        WHITE_SPACE (' ')
        TYPE ('int')
        WHITE_SPACE (' ')
        CONSTANT ('true')
        WHITE_SPACE (' ')
        IDENTIFIER ('integer')
        WHITE_SPACE (' ')
        IDENTIFIER ('field')
        """.trimIndent(),
    )

    fun testAttributes() = doTest(
        "{:axiom} {:verify false} @IsolateAssertions",
        """
        ATTRIBUTE_START ('{:axiom')
        RBRACE ('}')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:verify')
        WHITE_SPACE (' ')
        CONSTANT ('false')
        RBRACE ('}')
        WHITE_SPACE (' ')
        ATTRIBUTE ('@IsolateAssertions')
        """.trimIndent(),
    )

    fun testLabelReferencesAreNotAttributes() = doTest(
        "@A old@pre(x) unchanged@L F@L(x)\n@B",
        """
        ATTRIBUTE ('@A')
        WHITE_SPACE (' ')
        SPEC_KEYWORD ('old')
        OPERATOR ('@')
        IDENTIFIER ('pre')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE (' ')
        SPEC_KEYWORD ('unchanged')
        OPERATOR ('@')
        IDENTIFIER ('L')
        WHITE_SPACE (' ')
        IDENTIFIER ('F')
        OPERATOR ('@')
        IDENTIFIER ('L')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE ('\n')
        ATTRIBUTE ('@B')
        """.trimIndent(),
    )

    fun testUnfinishedEscapedCharIsOneToken() = doTest(
        "'\\\n'\\n '\\U{1F '\\' '\\u00;",
        """
        CHAR (''\')
        WHITE_SPACE ('\n')
        CHAR (''\n')
        WHITE_SPACE (' ')
        CHAR (''\U{1F')
        WHITE_SPACE (' ')
        CHAR (''\'')
        WHITE_SPACE (' ')
        CHAR (''\u00')
        SEMICOLON (';')
        """.trimIndent(),
    )

    fun testUnfinishedExponentIsOneNumber() = doTest(
        "2e- 1.5e- 2e 2else",
        """
        NUMBER ('2e-')
        WHITE_SPACE (' ')
        NUMBER ('1.5e-')
        WHITE_SPACE (' ')
        NUMBER ('2')
        IDENTIFIER ('e')
        WHITE_SPACE (' ')
        NUMBER ('2')
        KEYWORD ('else')
        """.trimIndent(),
    )

    fun testNumbers() = doTest(
        "0xFF_ff 1_000 3.14e-1_0 2e5 1..2 0x",
        """
        NUMBER ('0xFF_ff')
        WHITE_SPACE (' ')
        NUMBER ('1_000')
        WHITE_SPACE (' ')
        NUMBER ('3.14e-1_0')
        WHITE_SPACE (' ')
        NUMBER ('2e5')
        WHITE_SPACE (' ')
        NUMBER ('1')
        OPERATOR ('..')
        NUMBER ('2')
        WHITE_SPACE (' ')
        NUMBER ('0')
        IDENTIFIER ('x')
        """.trimIndent(),
    )

    fun testMultiCharOperators() = doTest(
        "<==> ==> <== :: := :| :- ... -->",
        """
        OPERATOR ('<==>')
        WHITE_SPACE (' ')
        OPERATOR ('==>')
        WHITE_SPACE (' ')
        OPERATOR ('<==')
        WHITE_SPACE (' ')
        OPERATOR ('::')
        WHITE_SPACE (' ')
        OPERATOR (':=')
        WHITE_SPACE (' ')
        OPERATOR (':|')
        WHITE_SPACE (' ')
        OPERATOR (':-')
        WHITE_SPACE (' ')
        OPERATOR ('...')
        WHITE_SPACE (' ')
        OPERATOR ('-->')
        """.trimIndent(),
    )

    fun testNotInNeedsNonIdentifierAfterIt() = doTest(
        "x !in s !inside !in",
        """
        IDENTIFIER ('x')
        WHITE_SPACE (' ')
        OPERATOR ('!in')
        WHITE_SPACE (' ')
        IDENTIFIER ('s')
        WHITE_SPACE (' ')
        OPERATOR ('!')
        IDENTIFIER ('inside')
        WHITE_SPACE (' ')
        OPERATOR ('!in')
        """.trimIndent(),
    )

    fun testUnknownCharacterIsBadCharacter() = doTest(
        "a\$b",
        """
        IDENTIFIER ('a')
        BAD_CHARACTER ('${'$'}')
        IDENTIFIER ('b')
        """.trimIndent(),
    )

    fun testToAndDowntoAreKeywords() = doTest(
        "for i := 0 to n {} for i := n downto 0 {}",
        """
        KEYWORD ('for')
        WHITE_SPACE (' ')
        IDENTIFIER ('i')
        WHITE_SPACE (' ')
        OPERATOR (':=')
        WHITE_SPACE (' ')
        NUMBER ('0')
        WHITE_SPACE (' ')
        KEYWORD ('to')
        WHITE_SPACE (' ')
        IDENTIFIER ('n')
        WHITE_SPACE (' ')
        LBRACE ('{')
        RBRACE ('}')
        WHITE_SPACE (' ')
        KEYWORD ('for')
        WHITE_SPACE (' ')
        IDENTIFIER ('i')
        WHITE_SPACE (' ')
        OPERATOR (':=')
        WHITE_SPACE (' ')
        IDENTIFIER ('n')
        WHITE_SPACE (' ')
        KEYWORD ('downto')
        WHITE_SPACE (' ')
        NUMBER ('0')
        WHITE_SPACE (' ')
        LBRACE ('{')
        RBRACE ('}')
        """.trimIndent(),
    )

    fun testFunctionMethodName() = doTest(
        "function method Foo(x)",
        """
        KEYWORD ('function')
        WHITE_SPACE (' ')
        KEYWORD ('method')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('Foo')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        """.trimIndent(),
    )

    fun testModifiersBeforeDeclarationKeywords() = doTest(
        "twostate lemma L() least predicate P(x) ghost method M<T>(x)",
        """
        KEYWORD ('twostate')
        WHITE_SPACE (' ')
        KEYWORD ('lemma')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('L')
        LPAREN ('(')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('least')
        WHITE_SPACE (' ')
        KEYWORD ('predicate')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('P')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('ghost')
        WHITE_SPACE (' ')
        KEYWORD ('method')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('M')
        OPERATOR ('<')
        IDENTIFIER ('T')
        OPERATOR ('>')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        """.trimIndent(),
    )

    fun testOtherFunctionDeclarationKeywords() = doTest(
        "constructor Init() constructor () iterator Gen() colemma C() copredicate Q()",
        """
        KEYWORD ('constructor')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('Init')
        LPAREN ('(')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('constructor')
        WHITE_SPACE (' ')
        LPAREN ('(')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('iterator')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('Gen')
        LPAREN ('(')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('colemma')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('C')
        LPAREN ('(')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('copredicate')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('Q')
        LPAREN ('(')
        RPAREN (')')
        """.trimIndent(),
    )

    fun testClassExtendsList() = doTest(
        "class C extends A, B {",
        """
        KEYWORD ('class')
        WHITE_SPACE (' ')
        TYPE_DECLARATION ('C')
        WHITE_SPACE (' ')
        KEYWORD ('extends')
        WHITE_SPACE (' ')
        TYPE_REFERENCE ('A')
        COMMA (',')
        WHITE_SPACE (' ')
        TYPE_REFERENCE ('B')
        WHITE_SPACE (' ')
        LBRACE ('{')
        """.trimIndent(),
    )

    fun testExtendsListEndsAtAnyOtherToken() = doTest(
        "trait T extends M.A /* c */, B<X>, C\nextends object",
        """
        KEYWORD ('trait')
        WHITE_SPACE (' ')
        TYPE_DECLARATION ('T')
        WHITE_SPACE (' ')
        KEYWORD ('extends')
        WHITE_SPACE (' ')
        TYPE_REFERENCE ('M')
        DOT ('.')
        TYPE_REFERENCE ('A')
        WHITE_SPACE (' ')
        BLOCK_COMMENT ('/* c */')
        COMMA (',')
        WHITE_SPACE (' ')
        TYPE_REFERENCE ('B')
        OPERATOR ('<')
        IDENTIFIER ('X')
        OPERATOR ('>')
        COMMA (',')
        WHITE_SPACE (' ')
        IDENTIFIER ('C')
        WHITE_SPACE ('\n')
        KEYWORD ('extends')
        WHITE_SPACE (' ')
        TYPE ('object')
        """.trimIndent(),
    )

    fun testDatatypeNameOnly() = doTest(
        "datatype D<T> = Nil | Cons(h: T)",
        """
        KEYWORD ('datatype')
        WHITE_SPACE (' ')
        TYPE_DECLARATION ('D')
        OPERATOR ('<')
        IDENTIFIER ('T')
        OPERATOR ('>')
        WHITE_SPACE (' ')
        OPERATOR ('=')
        WHITE_SPACE (' ')
        IDENTIFIER ('Nil')
        WHITE_SPACE (' ')
        OPERATOR ('|')
        WHITE_SPACE (' ')
        FUNCTION_CALL ('Cons')
        LPAREN ('(')
        IDENTIFIER ('h')
        OPERATOR (':')
        WHITE_SPACE (' ')
        IDENTIFIER ('T')
        RPAREN (')')
        """.trimIndent(),
    )

    fun testOtherTypeDeclarationKeywords() = doTest(
        "type T = int newtype N = x: int | true codatatype S = More(S)",
        """
        KEYWORD ('type')
        WHITE_SPACE (' ')
        TYPE_DECLARATION ('T')
        WHITE_SPACE (' ')
        OPERATOR ('=')
        WHITE_SPACE (' ')
        TYPE ('int')
        WHITE_SPACE (' ')
        KEYWORD ('newtype')
        WHITE_SPACE (' ')
        TYPE_DECLARATION ('N')
        WHITE_SPACE (' ')
        OPERATOR ('=')
        WHITE_SPACE (' ')
        IDENTIFIER ('x')
        OPERATOR (':')
        WHITE_SPACE (' ')
        TYPE ('int')
        WHITE_SPACE (' ')
        OPERATOR ('|')
        WHITE_SPACE (' ')
        CONSTANT ('true')
        WHITE_SPACE (' ')
        KEYWORD ('codatatype')
        WHITE_SPACE (' ')
        TYPE_DECLARATION ('S')
        WHITE_SPACE (' ')
        OPERATOR ('=')
        WHITE_SPACE (' ')
        FUNCTION_CALL ('More')
        LPAREN ('(')
        IDENTIFIER ('S')
        RPAREN (')')
        """.trimIndent(),
    )

    fun testCommentsBetweenKeywordAndName() = doTest(
        "method /* c */ // d\n Foo()",
        """
        KEYWORD ('method')
        WHITE_SPACE (' ')
        BLOCK_COMMENT ('/* c */')
        WHITE_SPACE (' ')
        LINE_COMMENT ('// d')
        WHITE_SPACE ('\n ')
        FUNCTION_DECLARATION ('Foo')
        LPAREN ('(')
        RPAREN (')')
        """.trimIndent(),
    )

    fun testAttributesBetweenKeywordAndName() = doTest(
        "method {:test} TestFoo() function {:opaque} F(x) lemma {:induction false} L() method {:extern} M()",
        """
        KEYWORD ('method')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:test')
        RBRACE ('}')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('TestFoo')
        LPAREN ('(')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('function')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:opaque')
        RBRACE ('}')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('F')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('lemma')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:induction')
        WHITE_SPACE (' ')
        CONSTANT ('false')
        RBRACE ('}')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('L')
        LPAREN ('(')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('method')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:extern')
        RBRACE ('}')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('M')
        LPAREN ('(')
        RPAREN (')')
        """.trimIndent(),
    )

    fun testAttributesBetweenTypeKeywordAndName() = doTest(
        "newtype {:nativeType \"byte\"} byte = x | 0 <= x < 256 class {:autocontracts} C",
        """
        KEYWORD ('newtype')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:nativeType')
        WHITE_SPACE (' ')
        STRING ('"byte"')
        RBRACE ('}')
        WHITE_SPACE (' ')
        TYPE_DECLARATION ('byte')
        WHITE_SPACE (' ')
        OPERATOR ('=')
        WHITE_SPACE (' ')
        IDENTIFIER ('x')
        WHITE_SPACE (' ')
        OPERATOR ('|')
        WHITE_SPACE (' ')
        NUMBER ('0')
        WHITE_SPACE (' ')
        OPERATOR ('<=')
        WHITE_SPACE (' ')
        IDENTIFIER ('x')
        WHITE_SPACE (' ')
        OPERATOR ('<')
        WHITE_SPACE (' ')
        NUMBER ('256')
        WHITE_SPACE (' ')
        KEYWORD ('class')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:autocontracts')
        RBRACE ('}')
        WHITE_SPACE (' ')
        TYPE_DECLARATION ('C')
        """.trimIndent(),
    )

    fun testSeveralAttributesWithKeywordsAndCommentsInside() = doTest(
        "method {:a} {:b 1, \"x\"} /* c */ {:c class, f(y) /* } */} M()",
        """
        KEYWORD ('method')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:a')
        RBRACE ('}')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:b')
        WHITE_SPACE (' ')
        NUMBER ('1')
        COMMA (',')
        WHITE_SPACE (' ')
        STRING ('"x"')
        RBRACE ('}')
        WHITE_SPACE (' ')
        BLOCK_COMMENT ('/* c */')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:c')
        WHITE_SPACE (' ')
        KEYWORD ('class')
        COMMA (',')
        WHITE_SPACE (' ')
        FUNCTION_CALL ('f')
        LPAREN ('(')
        IDENTIFIER ('y')
        RPAREN (')')
        WHITE_SPACE (' ')
        BLOCK_COMMENT ('/* } */')
        RBRACE ('}')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('M')
        LPAREN ('(')
        RPAREN (')')
        """.trimIndent(),
    )

    // A nested "{...}" ends the attribute early, so the name after it is not a declaration.
    fun testNestedBraceInAttributeEndsIt() = doTest(
        "method {:a {1}} M()",
        """
        KEYWORD ('method')
        WHITE_SPACE (' ')
        ATTRIBUTE_START ('{:a')
        WHITE_SPACE (' ')
        LBRACE ('{')
        NUMBER ('1')
        RBRACE ('}')
        RBRACE ('}')
        WHITE_SPACE (' ')
        FUNCTION_CALL ('M')
        LPAREN ('(')
        RPAREN (')')
        """.trimIndent(),
    )

    // T(==) cannot be told from a call without looking at the second "=", which the editor may not re-lex when typed.
    fun testTypeParameterCharacteristicLooksLikeACall() = doTest(
        "function Distinct<T(==)>(s: seq<T>): bool",
        """
        KEYWORD ('function')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('Distinct')
        OPERATOR ('<')
        FUNCTION_CALL ('T')
        LPAREN ('(')
        OPERATOR ('==')
        RPAREN (')')
        OPERATOR ('>')
        LPAREN ('(')
        IDENTIFIER ('s')
        OPERATOR (':')
        WHITE_SPACE (' ')
        TYPE ('seq')
        OPERATOR ('<')
        IDENTIFIER ('T')
        OPERATOR ('>')
        RPAREN (')')
        OPERATOR (':')
        WHITE_SPACE (' ')
        TYPE ('bool')
        """.trimIndent(),
    )

    fun testKeywordAfterDeclarationKeywordIsNotAName() = doTest(
        "class\nmethod M 'a' type true",
        """
        KEYWORD ('class')
        WHITE_SPACE ('\n')
        KEYWORD ('method')
        WHITE_SPACE (' ')
        FUNCTION_DECLARATION ('M')
        WHITE_SPACE (' ')
        CHAR (''a'')
        WHITE_SPACE (' ')
        KEYWORD ('type')
        WHITE_SPACE (' ')
        CONSTANT ('true')
        """.trimIndent(),
    )

    fun testDeclarationKeywordAtEndOfFile() {
        doTest("method", "KEYWORD ('method')")
        doTest("class ", "KEYWORD ('class')\nWHITE_SPACE (' ')")
        doTest("extends A,", "KEYWORD ('extends')\nWHITE_SPACE (' ')\nTYPE_REFERENCE ('A')\nCOMMA (',')")
        doTest("datatype /* open", "KEYWORD ('datatype')\nWHITE_SPACE (' ')\nBLOCK_COMMENT ('/* open')")
    }

    fun testFunctionCalls() = doTest(
        "foo (x) foo\n(x) foo /* c */ (x) foo",
        """
        FUNCTION_CALL ('foo')
        WHITE_SPACE (' ')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE (' ')
        FUNCTION_CALL ('foo')
        WHITE_SPACE ('\n')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE (' ')
        IDENTIFIER ('foo')
        WHITE_SPACE (' ')
        BLOCK_COMMENT ('/* c */')
        WHITE_SPACE (' ')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE (' ')
        IDENTIFIER ('foo')
        """.trimIndent(),
    )

    fun testReservedWordsBeforeParenKeepTheirCategory() = doTest(
        "old(x) fresh (o) if (b) set(s) true(x) 'a'(x) f<int>(x)",
        """
        SPEC_KEYWORD ('old')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE (' ')
        SPEC_KEYWORD ('fresh')
        WHITE_SPACE (' ')
        LPAREN ('(')
        IDENTIFIER ('o')
        RPAREN (')')
        WHITE_SPACE (' ')
        KEYWORD ('if')
        WHITE_SPACE (' ')
        LPAREN ('(')
        IDENTIFIER ('b')
        RPAREN (')')
        WHITE_SPACE (' ')
        TYPE ('set')
        LPAREN ('(')
        IDENTIFIER ('s')
        RPAREN (')')
        WHITE_SPACE (' ')
        CONSTANT ('true')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE (' ')
        CHAR (''a'')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        WHITE_SPACE (' ')
        IDENTIFIER ('f')
        OPERATOR ('<')
        TYPE ('int')
        OPERATOR ('>')
        LPAREN ('(')
        IDENTIFIER ('x')
        RPAREN (')')
        """.trimIndent(),
    )
}
