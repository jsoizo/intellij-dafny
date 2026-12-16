package io.github.jsoizo.intellij.dafny.editor

import com.intellij.lang.BracePair
import com.intellij.lang.PairedBraceMatcher
import com.intellij.psi.PsiFile
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.TokenSet
import io.github.jsoizo.intellij.dafny.lexer.DafnyTokenTypes as T

class DafnyBraceMatcher : PairedBraceMatcher {
    override fun getPairs(): Array<BracePair> = PAIRS

    override fun isPairedBracesAllowedBeforeType(lbraceType: IElementType, contextType: IElementType?): Boolean =
        contextType == null || contextType in CLOSING_CONTEXT

    override fun getCodeConstructStart(file: PsiFile?, openingBraceOffset: Int): Int = openingBraceOffset

    private companion object {
        val PAIRS = arrayOf(
            // Matching skips an unclosed paren only for the first pair that holds RBRACE, so blocks come before attributes.
            BracePair(T.LBRACE, T.RBRACE, true),
            // Structural like LBRACE, because the attribute's closing RBRACE is reported as structural anyway.
            BracePair(T.ATTRIBUTE_START, T.RBRACE, true),
            BracePair(T.LPAREN, T.RPAREN, false),
            BracePair(T.LBRACKET, T.RBRACKET, false),
        )

        val CLOSING_CONTEXT = TokenSet.create(
            TokenType.WHITE_SPACE, T.LINE_COMMENT, T.BLOCK_COMMENT,
            T.RPAREN, T.RBRACKET, T.RBRACE, T.COMMA, T.SEMICOLON,
        )
    }
}
