package io.github.jsoizo.intellij.dafny

import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.openapi.util.IconLoader
import javax.swing.Icon

object DafnyFileType : LanguageFileType(DafnyLanguage) {
    private val ICON = IconLoader.getIcon("/icons/dafny.svg", DafnyFileType::class.java)

    override fun getName(): String = "Dafny"
    override fun getDescription(): String = "Dafny source file"
    override fun getDefaultExtension(): String = "dfy"
    override fun getIcon(): Icon = ICON
}
