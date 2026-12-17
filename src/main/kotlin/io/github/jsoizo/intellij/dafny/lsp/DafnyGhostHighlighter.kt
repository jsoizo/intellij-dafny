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
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.annotations.RequiresEdt
import io.github.jsoizo.intellij.dafny.highlighting.GHOST_CODE
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range

internal data class DafnyGhostRanges(val uri: String, val ranges: List<Range>)

@Service(Service.Level.PROJECT)
internal class DafnyGhostHighlighter(private val project: Project) : Disposable {
    private val descriptor = DafnyLspClientDescriptor(project)
    private val rangesByUri = mutableMapOf<String, List<Range>>()

    init {
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                if (!isDafnyFile(file)) return
                val document = FileDocumentManager.getInstance().getDocument(file) ?: return
                val ranges = rangesByUri[descriptor.getFileUri(file)]
                // Ghosts drawn from these same ranges have followed the edits since, and Dafny does not resend ranges it cannot parse.
                if (DocumentMarkupModel.forDocument(document, project, false)?.getUserData(DRAWN_RANGES) !== ranges) draw(document, ranges)
            }
        })
    }

    @RequiresEdt
    fun show(ghosts: DafnyGhostRanges) {
        rangesByUri[ghosts.uri] = ghosts.ranges
        openDocuments(project, descriptor, ghosts.uri).forEach { draw(it, ghosts.ranges) }
    }

    @RequiresEdt
    fun clear() {
        rangesByUri.clear()
        FileEditorManager.getInstance(project).openFiles
            .mapNotNull { FileDocumentManager.getInstance().getCachedDocument(it) }
            .forEach(::removeGhosts)
    }

    private fun draw(document: Document, ranges: List<Range>?) {
        removeGhosts(document)
        val markup = DocumentMarkupModel.forDocument(document, project, true)
        markup.putUserData(DRAWN_RANGES, ranges)
        ranges.orEmpty().forEach { range ->
            val start = document.offsetOf(range.start) ?: return@forEach
            val end = document.offsetOf(range.end) ?: return@forEach
            markup.addRangeHighlighter(GHOST_CODE, start, end, HighlighterLayer.ADDITIONAL_SYNTAX, HighlighterTargetArea.EXACT_RANGE)
        }
    }

    private fun removeGhosts(document: Document) {
        DocumentMarkupModel.forDocument(document, project, false)?.removeHighlighters { it.textAttributesKey == GHOST_CODE }
    }

    override fun dispose() = Unit

    companion object {
        fun getInstance(project: Project): DafnyGhostHighlighter = project.service()
    }
}

private val DRAWN_RANGES = Key.create<List<Range>>("dafny.ghost.drawnRanges")

private fun Document.offsetOf(position: Position): Int? {
    if (position.line >= lineCount) return null
    return minOf(getLineStartOffset(position.line) + position.character, getLineEndOffset(position.line))
}
