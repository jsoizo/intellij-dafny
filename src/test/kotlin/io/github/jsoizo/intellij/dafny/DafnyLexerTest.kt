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

    fun testSampleTokensCoverTextAndEndInInitialState() {
        val text = sampleText()
        val lexer = createLexer()
        lexer.start(text)
        val covered = StringBuilder()
        while (lexer.tokenType != null) {
            assertEquals("state at offset ${lexer.tokenStart}", 0, lexer.state)
            covered.append(text, lexer.tokenStart, lexer.tokenEnd)
            lexer.advance()
        }
        assertEquals(text, covered.toString())
    }

    fun testSampleRestart() = checkCorrectRestart(sampleText())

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
        ATTRIBUTE ('{:axiom')
        RBRACE ('}')
        WHITE_SPACE (' ')
        ATTRIBUTE ('{:verify')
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
}
