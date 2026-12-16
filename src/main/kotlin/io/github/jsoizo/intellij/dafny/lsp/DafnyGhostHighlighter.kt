package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.annotations.RequiresEdt
import io.github.jsoizo.intellij.dafny.highlighting.GHOST_CODE
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range

data class DafnyGhostRanges(val uri: String, val version: Int?, val ranges: List<Range>)

@Service(Service.Level.PROJECT)
class DafnyGhostHighlighter(private val project: Project) : Disposable {
    private val descriptor = DafnyLspClientDescriptor(project)

    init {
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileClosed(source: FileEditorManager, file: VirtualFile) {
                if (!source.isFileOpen(file)) FileDocumentManager.getInstance().getCachedDocument(file)?.let(::removeGhosts)
            }
        })
    }

    @RequiresEdt
    fun show(ghosts: DafnyGhostRanges, documentVersion: (Document) -> Int?) {
        val documents = openDocuments(project, descriptor, ghosts.uri)
        if (documents.any { isOlderThan(ghosts.version, it, documentVersion) }) return
        documents.forEach { document ->
            removeGhosts(document)
            val markup = DocumentMarkupModel.forDocument(document, project, true)
            ghosts.ranges.forEach { range ->
                val start = document.offsetOf(range.start) ?: return@forEach
                val end = document.offsetOf(range.end) ?: return@forEach
                markup.addRangeHighlighter(GHOST_CODE, start, end, HighlighterLayer.ADDITIONAL_SYNTAX, HighlighterTargetArea.EXACT_RANGE)
            }
        }
    }

    @RequiresEdt
    fun clear() {
        FileEditorManager.getInstance(project).openFiles
            .mapNotNull { FileDocumentManager.getInstance().getCachedDocument(it) }
            .forEach(::removeGhosts)
    }

    private fun removeGhosts(document: Document) {
        DocumentMarkupModel.forDocument(document, project, false)?.removeHighlighters { it.textAttributesKey == GHOST_CODE }
    }

    override fun dispose() = Unit

    companion object {
        fun getInstance(project: Project): DafnyGhostHighlighter = project.service()
    }
}

private fun Document.offsetOf(position: Position): Int? {
    if (position.line >= lineCount) return null
    return minOf(getLineStartOffset(position.line) + position.character, getLineEndOffset(position.line))
}
