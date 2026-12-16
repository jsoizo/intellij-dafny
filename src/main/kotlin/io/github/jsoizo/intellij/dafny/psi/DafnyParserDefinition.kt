package io.github.jsoizo.intellij.dafny.psi

import com.intellij.lang.ASTNode
import com.intellij.lang.ParserDefinition
import com.intellij.lang.PsiParser
import com.intellij.lexer.Lexer
import com.intellij.openapi.project.Project
import com.intellij.psi.FileViewProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.TokenSet
import io.github.jsoizo.intellij.dafny.DafnyLanguage
import io.github.jsoizo.intellij.dafny.lexer.DafnyLexer
import io.github.jsoizo.intellij.dafny.lexer.DafnyTokenTypes as T

class DafnyParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?): Lexer = DafnyLexer()

    override fun createParser(project: Project?): PsiParser = PsiParser { root, builder ->
        val file = builder.mark()
        while (!builder.eof()) builder.advanceLexer()
        file.done(root)
        builder.treeBuilt
    }

    override fun getFileNodeType(): IFileElementType = FILE
    override fun getCommentTokens(): TokenSet = COMMENTS
    override fun getStringLiteralElements(): TokenSet = STRING_LITERALS
    override fun getWhitespaceTokens(): TokenSet = TokenSet.WHITE_SPACE

    override fun createElement(node: ASTNode): PsiElement = TODO("The flat parser creates no composite elements")

    override fun createFile(viewProvider: FileViewProvider): PsiFile = DafnyFile(viewProvider)

    private companion object {
        val FILE = IFileElementType(DafnyLanguage)
        val COMMENTS = TokenSet.create(T.LINE_COMMENT, T.BLOCK_COMMENT)
        val STRING_LITERALS = TokenSet.create(T.STRING, T.CHAR)
    }
}
