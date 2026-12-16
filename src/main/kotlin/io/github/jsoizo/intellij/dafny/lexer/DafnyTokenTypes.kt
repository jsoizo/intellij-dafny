package io.github.jsoizo.intellij.dafny.lexer

import com.intellij.psi.tree.IElementType
import io.github.jsoizo.intellij.dafny.DafnyLanguage

object DafnyTokenTypes {
    @JvmField val KEYWORD = IElementType("KEYWORD", DafnyLanguage)
    @JvmField val SPEC_KEYWORD = IElementType("SPEC_KEYWORD", DafnyLanguage)
    @JvmField val TYPE = IElementType("TYPE", DafnyLanguage)
    @JvmField val CONSTANT = IElementType("CONSTANT", DafnyLanguage)
    @JvmField val IDENTIFIER = IElementType("IDENTIFIER", DafnyLanguage)
    @JvmField val FUNCTION_DECLARATION = IElementType("FUNCTION_DECLARATION", DafnyLanguage)
    @JvmField val FUNCTION_CALL = IElementType("FUNCTION_CALL", DafnyLanguage)
    @JvmField val TYPE_DECLARATION = IElementType("TYPE_DECLARATION", DafnyLanguage)
    @JvmField val TYPE_REFERENCE = IElementType("TYPE_REFERENCE", DafnyLanguage)

    @JvmField val NUMBER = IElementType("NUMBER", DafnyLanguage)
    @JvmField val STRING = IElementType("STRING", DafnyLanguage)
    @JvmField val CHAR = IElementType("CHAR", DafnyLanguage)

    @JvmField val LINE_COMMENT = IElementType("LINE_COMMENT", DafnyLanguage)
    @JvmField val BLOCK_COMMENT = IElementType("BLOCK_COMMENT", DafnyLanguage)

    @JvmField val ATTRIBUTE = IElementType("ATTRIBUTE", DafnyLanguage)
    // "{:name" of an attribute: separate from ATTRIBUTE so that the brace matcher pairs it with the closing RBRACE.
    @JvmField val ATTRIBUTE_START = IElementType("ATTRIBUTE_START", DafnyLanguage)
    @JvmField val OPERATOR = IElementType("OPERATOR", DafnyLanguage)

    @JvmField val LPAREN = IElementType("LPAREN", DafnyLanguage)
    @JvmField val RPAREN = IElementType("RPAREN", DafnyLanguage)
    @JvmField val LBRACE = IElementType("LBRACE", DafnyLanguage)
    @JvmField val RBRACE = IElementType("RBRACE", DafnyLanguage)
    @JvmField val LBRACKET = IElementType("LBRACKET", DafnyLanguage)
    @JvmField val RBRACKET = IElementType("RBRACKET", DafnyLanguage)
    @JvmField val COMMA = IElementType("COMMA", DafnyLanguage)
    @JvmField val SEMICOLON = IElementType("SEMICOLON", DafnyLanguage)
    @JvmField val DOT = IElementType("DOT", DafnyLanguage)
}
