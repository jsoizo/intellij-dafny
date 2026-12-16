package io.github.jsoizo.intellij.dafny.highlighting

import com.intellij.openapi.editor.DefaultLanguageHighlighterColors as Default
import com.intellij.openapi.editor.HighlighterColors
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import io.github.jsoizo.intellij.dafny.lexer.DafnyTokenTypes as T

enum class DafnyColor(val displayName: String, fallback: TextAttributesKey) {
    KEYWORD("Keyword", Default.KEYWORD),
    SPEC_KEYWORD("Specification keyword", Default.KEYWORD),
    TYPE("Built-in type", Default.CLASS_REFERENCE),
    CONSTANT("Constant", Default.KEYWORD),
    IDENTIFIER("Identifier", Default.IDENTIFIER),
    FUNCTION_DECLARATION("Function declaration", Default.FUNCTION_DECLARATION),
    FUNCTION_CALL("Function call", Default.FUNCTION_CALL),
    TYPE_DECLARATION("Type declaration", Default.CLASS_NAME),
    TYPE_REFERENCE("Type reference", Default.CLASS_REFERENCE),
    NUMBER("Number", Default.NUMBER),
    STRING("String", Default.STRING),
    CHAR("Character", Default.STRING),
    LINE_COMMENT("Comments//Line comment", Default.LINE_COMMENT),
    BLOCK_COMMENT("Comments//Block comment", Default.BLOCK_COMMENT),
    ATTRIBUTE("Attribute", Default.METADATA),
    OPERATOR("Operator", Default.OPERATION_SIGN),
    PARENTHESES("Braces and Operators//Parentheses", Default.PARENTHESES),
    BRACES("Braces and Operators//Braces", Default.BRACES),
    BRACKETS("Braces and Operators//Brackets", Default.BRACKETS),
    COMMA("Braces and Operators//Comma", Default.COMMA),
    SEMICOLON("Braces and Operators//Semicolon", Default.SEMICOLON),
    DOT("Braces and Operators//Dot", Default.DOT),
    BAD_CHARACTER("Bad character", HighlighterColors.BAD_CHARACTER),
    ;

    val key: TextAttributesKey = TextAttributesKey.createTextAttributesKey("DAFNY_$name", fallback)
}

internal val GHOST_CODE: TextAttributesKey =
    TextAttributesKey.createTextAttributesKey("DAFNY_GHOST_CODE", CodeInsightColors.NOT_USED_ELEMENT_ATTRIBUTES)

val TOKEN_COLORS: Map<IElementType, DafnyColor> = mapOf(
    T.KEYWORD to DafnyColor.KEYWORD,
    T.SPEC_KEYWORD to DafnyColor.SPEC_KEYWORD,
    T.TYPE to DafnyColor.TYPE,
    T.CONSTANT to DafnyColor.CONSTANT,
    T.IDENTIFIER to DafnyColor.IDENTIFIER,
    T.FUNCTION_DECLARATION to DafnyColor.FUNCTION_DECLARATION,
    T.FUNCTION_CALL to DafnyColor.FUNCTION_CALL,
    T.TYPE_DECLARATION to DafnyColor.TYPE_DECLARATION,
    T.TYPE_REFERENCE to DafnyColor.TYPE_REFERENCE,
    T.NUMBER to DafnyColor.NUMBER,
    T.STRING to DafnyColor.STRING,
    T.CHAR to DafnyColor.CHAR,
    T.LINE_COMMENT to DafnyColor.LINE_COMMENT,
    T.BLOCK_COMMENT to DafnyColor.BLOCK_COMMENT,
    T.ATTRIBUTE to DafnyColor.ATTRIBUTE,
    T.ATTRIBUTE_START to DafnyColor.ATTRIBUTE,
    T.OPERATOR to DafnyColor.OPERATOR,
    T.LPAREN to DafnyColor.PARENTHESES,
    T.RPAREN to DafnyColor.PARENTHESES,
    T.LBRACE to DafnyColor.BRACES,
    T.RBRACE to DafnyColor.BRACES,
    T.LBRACKET to DafnyColor.BRACKETS,
    T.RBRACKET to DafnyColor.BRACKETS,
    T.COMMA to DafnyColor.COMMA,
    T.SEMICOLON to DafnyColor.SEMICOLON,
    T.DOT to DafnyColor.DOT,
    TokenType.BAD_CHARACTER to DafnyColor.BAD_CHARACTER,
)
