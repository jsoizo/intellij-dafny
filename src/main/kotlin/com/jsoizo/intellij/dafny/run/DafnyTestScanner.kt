package com.jsoizo.intellij.dafny.run

import com.intellij.psi.TokenType
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.jsoizo.intellij.dafny.lexer.DafnyLexer
import com.jsoizo.intellij.dafny.lexer.DafnyTokenTypes as T
import com.jsoizo.intellij.dafny.psi.DafnyFile
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf

internal data class DafnyTestDeclaration(
    val qualifiedName: String,
    val nameOffset: Int,
)

private sealed interface Declaration {
    data class Module(val parts: PersistentList<String> = persistentListOf(), val refining: Boolean = false) : Declaration
    data object Method : Declaration
    data object TestMethod : Declaration
}

internal fun findDafnyTests(text: CharSequence): List<DafnyTestDeclaration> = buildList {
    val lexer = DafnyLexer()
    lexer.start(text)
    val modules = ArrayDeque<String>()
    var pending: Declaration? = null
    var previousKeyword: String? = null
    while (lexer.tokenType != null) {
        val type = lexer.tokenType
        if (type == TokenType.WHITE_SPACE || type == T.LINE_COMMENT || type == T.BLOCK_COMMENT) {
            lexer.advance()
            continue
        }

        val declaration = pending
        val keyword = if (type == T.KEYWORD) lexer.tokenText else null
        val modifier = previousKeyword
        previousKeyword = keyword
        when (type) {
            T.ATTRIBUTE_START -> {
                if (declaration == Declaration.Method && lexer.tokenText == "{:test") pending = Declaration.TestMethod
                lexer.skipBlock()
                continue
            }
            T.LBRACE -> {
                pending = null
                if (declaration !is Declaration.Module) {
                    lexer.skipBlock()
                    continue
                }
                modules.addLast(declaration.parts.joinToString("") { "$it." })
            }
            T.RBRACE -> if (modules.removeLastOrNull() != null) pending = null
            T.KEYWORD -> pending = when (keyword) {
                "module" -> Declaration.Module()
                "refines" -> (declaration as? Declaration.Module)?.copy(refining = true)
                "method" -> if (modifier == "function" || modifier == "predicate") null else Declaration.Method
                else -> null
            }
            else -> {
                if (declaration is Declaration.Module) {
                    if (!declaration.refining && (type == T.IDENTIFIER || type == T.FUNCTION_CALL)) {
                        pending = declaration.copy(parts = declaration.parts.add(lexer.tokenText))
                    }
                } else {
                    if (declaration == Declaration.TestMethod && type == T.FUNCTION_DECLARATION) {
                        add(DafnyTestDeclaration(modules.joinToString("") + lexer.tokenText, lexer.tokenStart))
                    }
                    pending = null
                }
            }
        }
        lexer.advance()
    }
}

private fun DafnyLexer.skipBlock() {
    var depth = 1
    advance()
    while (depth > 0 && tokenType != null) {
        when (tokenType) {
            T.LBRACE, T.ATTRIBUTE_START -> depth++
            T.RBRACE -> depth--
        }
        advance()
    }
}

internal fun DafnyFile.dafnyTests(): List<DafnyTestDeclaration> =
    CachedValuesManager.getCachedValue(this) { CachedValueProvider.Result.create(findDafnyTests(text), this) }
