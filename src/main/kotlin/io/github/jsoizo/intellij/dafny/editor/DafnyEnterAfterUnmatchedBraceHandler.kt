package io.github.jsoizo.intellij.dafny.editor

import com.intellij.codeInsight.editorActions.enter.EnterAfterUnmatchedBraceHandler
import com.intellij.openapi.util.Pair
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.util.text.CharArrayUtil
import io.github.jsoizo.intellij.dafny.psi.DafnyFile

// The platform closes the brace after the PSI element at the caret, which in the flat PSI is a single token.
class DafnyEnterAfterUnmatchedBraceHandler : EnterAfterUnmatchedBraceHandler() {
    override fun isApplicable(file: PsiFile, caretOffset: Int): Boolean = file is DafnyFile

    override fun calculateOffsetToInsertClosingBrace(
        file: PsiFile,
        fileText: CharSequence,
        offset: Int,
    ): Pair<PsiElement?, Int> = Pair.create(null, CharArrayUtil.shiftForwardUntil(fileText, offset, "\n"))
}
