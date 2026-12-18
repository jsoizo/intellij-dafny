package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.markup.MarkupModel
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.jsoizo.intellij.dafny.domain.DocumentUri

internal class DafnyEditorDocuments(private val project: Project) {
    private val descriptor = DafnyLspClientDescriptor(project)

    fun uri(file: VirtualFile): DocumentUri = DocumentUri(descriptor.getFileUri(file))

    fun open(target: DocumentUri? = null): List<Document> =
        FileEditorManager.getInstance(project).openFiles
            .filter { target == null || uri(it) == target }
            .mapNotNull { FileDocumentManager.getInstance().getCachedDocument(it) }
}

internal fun MarkupModel.removeHighlighters(predicate: (RangeHighlighter) -> Boolean) {
    allHighlighters.filter(predicate).forEach(::removeHighlighter)
}
