package io.github.jsoizo.intellij.dafny

import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.intellij.testFramework.UsefulTestCase
import io.github.jsoizo.intellij.dafny.highlighting.DafnyColor
import io.github.jsoizo.intellij.dafny.highlighting.DafnyColorSettingsPage
import io.github.jsoizo.intellij.dafny.highlighting.DafnySyntaxHighlighter
import io.github.jsoizo.intellij.dafny.highlighting.TOKEN_COLORS
import io.github.jsoizo.intellij.dafny.lexer.DafnyTokenTypes

class DafnyHighlightingTest : UsefulTestCase() {
    fun testEveryNonWhitespaceTokenInDemoTextIsColored() {
        val page = DafnyColorSettingsPage()
        val highlighter = DafnySyntaxHighlighter()
        val lexer = highlighter.highlightingLexer
        lexer.start(page.demoText)
        val uncolored = mutableListOf<String>()
        while (lexer.tokenType != null) {
            val type = lexer.tokenType!!
            if (type != TokenType.WHITE_SPACE && highlighter.getTokenHighlights(type).isEmpty()) {
                uncolored += "$type '${lexer.tokenText}'"
            }
            lexer.advance()
        }
        assertEmpty(uncolored)
    }

    fun testDemoTextShowsEveryColor() {
        val lexer = DafnySyntaxHighlighter().highlightingLexer
        lexer.start(DafnyColorSettingsPage().demoText)
        val shown = buildSet {
            while (lexer.tokenType != null) {
                TOKEN_COLORS[lexer.tokenType]?.let(::add)
                lexer.advance()
            }
        }
        assertEmpty(DafnyColor.entries - shown)
    }

    fun testEveryTokenTypeIsColored() {
        val highlighter = DafnySyntaxHighlighter()
        val tokenTypes = DafnyTokenTypes::class.java.declaredFields
            .filter { it.type == IElementType::class.java }
            .map { it.get(null) as IElementType } + TokenType.BAD_CHARACTER
        assertContainsElements(tokenTypes, DafnyTokenTypes.KEYWORD, DafnyTokenTypes.DOT)
        assertEmpty(tokenTypes.filter { highlighter.getTokenHighlights(it).isEmpty() })
    }
}
