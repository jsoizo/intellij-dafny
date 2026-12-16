package com.jsoizo.intellij.dafny.psi

import com.intellij.extapi.psi.PsiFileBase
import com.intellij.openapi.fileTypes.FileType
import com.intellij.psi.FileViewProvider
import com.jsoizo.intellij.dafny.DafnyFileType
import com.jsoizo.intellij.dafny.DafnyLanguage

class DafnyFile(viewProvider: FileViewProvider) : PsiFileBase(viewProvider, DafnyLanguage) {
    override fun getFileType(): FileType = DafnyFileType
    override fun toString(): String = "Dafny File"
}
