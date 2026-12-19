package com.jsoizo.intellij.dafny.run

import com.intellij.psi.TokenType
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiModificationTracker
import com.jsoizo.intellij.dafny.lexer.DafnyLexer
import com.jsoizo.intellij.dafny.lexer.DafnyTokenTypes as T
import com.jsoizo.intellij.dafny.psi.DafnyFile

internal data class DafnyTestDeclaration(
    val name: String,
    val qualifiedName: String,
    val nameOffset: Int,
)

private const val TEST_ATTRIBUTE = "{:test"

private val FUNCTION_MODIFIERS = setOf("function", "predicate")

private class Block(val isModule: Boolean, val moduleName: String? = null)

private class PendingModule(val baseDepth: Int) {
    val nameParts = mutableListOf<String>()
    var readingName = true
}

private class PendingMethod(val baseDepth: Int) {
    var hasTest = false
}

internal fun findDafnyTests(text: CharSequence): List<DafnyTestDeclaration> {
    val lexer = DafnyLexer()
    lexer.start(text)
    val tests = mutableListOf<DafnyTestDeclaration>()
    val frames = ArrayDeque<Block>()
    var pendingModule: PendingModule? = null
    var pendingMethod: PendingMethod? = null
    var previousKeyword: String? = null
    while (lexer.tokenType != null) {
        val type = lexer.tokenType
        val tokenText = text.subSequence(lexer.tokenStart, lexer.tokenEnd).toString()
        val tokenStart = lexer.tokenStart
        lexer.advance()
        if (type == TokenType.WHITE_SPACE || type == T.LINE_COMMENT || type == T.BLOCK_COMMENT) continue

        if (type == T.ATTRIBUTE_START) {
            pendingMethod?.let { method ->
                if (frames.size == method.baseDepth && tokenText == TEST_ATTRIBUTE) method.hasTest = true
            }
            frames.addLast(Block(isModule = false))
            previousKeyword = null
            continue
        }
        if (type == T.LBRACE) {
            val module = pendingModule
            if (module != null && frames.size == module.baseDepth) {
                frames.addLast(Block(isModule = true, moduleName = module.nameParts.joinToString(".").ifEmpty { null }))
                pendingModule = null
                pendingMethod = null
            } else {
                if (pendingMethod?.let { frames.size == it.baseDepth } == true) pendingMethod = null
                frames.addLast(Block(isModule = false))
            }
            previousKeyword = null
            continue
        }
        if (type == T.RBRACE) {
            if (frames.isNotEmpty()) frames.removeLast()
            if (pendingModule?.let { frames.size < it.baseDepth } == true) pendingModule = null
            if (pendingMethod?.let { frames.size < it.baseDepth } == true) pendingMethod = null
            previousKeyword = null
            continue
        }

        val pending = pendingMethod
        if (pending != null && frames.size == pending.baseDepth) {
            if (type == T.FUNCTION_DECLARATION) {
                if (pending.hasTest) {
                    tests.add(
                        DafnyTestDeclaration(
                            name = tokenText,
                            qualifiedName = modulePrefix(frames) + tokenText,
                            nameOffset = tokenStart,
                        ),
                    )
                }
                pendingMethod = null
                previousKeyword = null
                continue
            }
            pendingMethod = null
        }

        if (type == T.KEYWORD) {
            val declarationLevel = frames.all { it.isModule }
            when {
                tokenText == "module" && declarationLevel -> {
                    pendingModule = PendingModule(frames.size)
                    pendingMethod = null
                }
                tokenText == "method" && declarationLevel && previousKeyword !in FUNCTION_MODIFIERS -> {
                    if (pendingModule?.let { frames.size == it.baseDepth } == true) pendingModule = null
                    pendingMethod = PendingMethod(frames.size)
                }
                else -> {
                    val module = pendingModule
                    if (module != null && frames.size == module.baseDepth) {
                        if (tokenText == "refines") module.readingName = false else pendingModule = null
                    }
                }
            }
            previousKeyword = tokenText
            continue
        }

        val module = pendingModule
        if (module != null && frames.size == module.baseDepth && module.readingName &&
            (type == T.IDENTIFIER || type == T.FUNCTION_CALL)
        ) {
            module.nameParts.add(tokenText)
        }
        previousKeyword = null
    }
    return tests
}

private fun modulePrefix(frames: Collection<Block>): String {
    val names = frames.asSequence()
        .filter { it.isModule }
        .mapNotNull { it.moduleName }
        .toList()
    return if (names.isEmpty()) "" else names.joinToString(separator = ".", postfix = ".")
}

internal fun DafnyFile.dafnyTests(): List<DafnyTestDeclaration> =
    CachedValuesManager.getCachedValue(this) {
        CachedValueProvider.Result.create(
            findDafnyTests(text),
            PsiModificationTracker.getInstance(project),
        )
    }
