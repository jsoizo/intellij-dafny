package com.jsoizo.intellij.dafny.lsp

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.MarkupModel
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.AnimatedIcon
import com.intellij.util.concurrency.annotations.RequiresEdt
import org.eclipse.lsp4j.Position
import javax.swing.Icon

internal enum class DafnyVerificationStatus(private val code: Int, val icon: Icon, val tooltip: String) {
    STALE(0, AllIcons.RunConfigurations.TestState.Run, "Not verified since the last change"),
    QUEUED(1, AllIcons.RunConfigurations.TestPaused, "Waiting to be verified"),
    RUNNING(2, AnimatedIcon.Default.INSTANCE, "Verifying"),
    ERROR(4, AllIcons.RunConfigurations.TestState.Red2, "Verification failed"),
    CORRECT(5, AllIcons.RunConfigurations.TestState.Green2, "Verified"),
    ;

    companion object {
        fun of(code: Int): DafnyVerificationStatus? = entries.firstOrNull { it.code == code }
    }
}

internal data class DafnyVerifiable(val nameStart: Position, val status: DafnyVerificationStatus)

private fun DafnyVerifiable.withoutPendingRun(): DafnyVerifiable =
    if (status == DafnyVerificationStatus.QUEUED || status == DafnyVerificationStatus.RUNNING) copy(status = DafnyVerificationStatus.STALE) else this

internal data class DafnySymbolStatus(val uri: String, val verifiables: List<DafnyVerifiable>)

@Service(Service.Level.PROJECT)
internal class DafnyVerificationStatusService(private val project: Project) : Disposable {
    private val descriptor = DafnyLspClientDescriptor(project)

    // Dafny sends a status only when it changes, so every status is kept in arrival order, even one older than the document.
    private val statuses = mutableMapOf<String, DafnySymbolStatus>()

    // Dafny verifies nothing in a version it cannot parse or resolve, yet it may still report an earlier version's methods as queued or running.
    private val failedCompilations = mutableSetOf<String>()

    init {
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                if (!isDafnyFile(file)) return
                val document = FileDocumentManager.getInstance().getDocument(file) ?: return
                draw(document, statuses[descriptor.getFileUri(file)])
            }
        })
    }

    @RequiresEdt
    fun show(status: DafnySymbolStatus) {
        statuses[status.uri] = status
        openDocuments(project, descriptor, status.uri).forEach { draw(it, status) }
    }

    @RequiresEdt
    fun showCompilation(uri: String, failed: Boolean) {
        val changed = if (failed) failedCompilations.add(uri) else failedCompilations.remove(uri)
        if (changed) openDocuments(project, descriptor, uri).forEach { draw(it, statuses[uri]) }
    }

    private fun draw(document: Document, status: DafnySymbolStatus?) {
        removeIcons(document)
        if (status == null) return
        val failed = status.uri in failedCompilations
        val markup = DocumentMarkupModel.forDocument(document, project, true)
        status.verifiables
            .filter { it.nameStart.line < document.lineCount }
            .forEach { verifiable ->
                markup.addLineHighlighter(verifiable.nameStart.line, HighlighterLayer.FIRST, null).gutterIconRenderer =
                    DafnyStatusIcon(status.uri, if (failed) verifiable.withoutPendingRun() else verifiable)
            }
    }

    @RequiresEdt
    fun verifiables(file: VirtualFile): List<DafnyVerifiable> =
        statuses[descriptor.getFileUri(file)]?.verifiables.orEmpty()

    @RequiresEdt
    fun clear() {
        statuses.clear()
        failedCompilations.clear()
        FileEditorManager.getInstance(project).openFiles
            .mapNotNull { FileDocumentManager.getInstance().getCachedDocument(it) }
            .forEach(::removeIcons)
    }

    private fun removeIcons(document: Document) {
        DocumentMarkupModel.forDocument(document, project, false)?.removeHighlighters { it.gutterIconRenderer is DafnyStatusIcon }
    }

    override fun dispose() = Unit

    companion object {
        fun getInstance(project: Project): DafnyVerificationStatusService = project.service()
    }
}

internal data class DafnyStatusIcon(val uri: String, val verifiable: DafnyVerifiable) : GutterIconRenderer() {
    override fun getIcon(): Icon = verifiable.status.icon

    override fun getTooltipText(): String = verifiable.status.tooltip

    override fun isNavigateAction(): Boolean = true

    override fun getClickAction(): AnAction = DumbAwareAction.create { e ->
        e.project?.let { sendSymbolRequest(it, uri, verifiable.nameStart, DafnyLanguageServer::verifySymbol) }
    }
}

internal fun openDocuments(project: Project, descriptor: DafnyLspClientDescriptor, uri: String): List<Document> =
    FileEditorManager.getInstance(project).openFiles
        .filter { descriptor.getFileUri(it) == uri }
        .mapNotNull { FileDocumentManager.getInstance().getCachedDocument(it) }

internal fun MarkupModel.removeHighlighters(predicate: (RangeHighlighter) -> Boolean) {
    allHighlighters.filter(predicate).forEach(::removeHighlighter)
}
