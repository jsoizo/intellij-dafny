package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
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

enum class DafnyVerificationStatus(private val code: Int, val icon: Icon, val tooltip: String) {
    STALE(0, AllIcons.RunConfigurations.TestNotRan, "Not verified since the last change"),
    QUEUED(1, AllIcons.RunConfigurations.TestPaused, "Waiting to be verified"),
    RUNNING(2, AnimatedIcon.Default.INSTANCE, "Verifying"),
    ERROR(4, AllIcons.RunConfigurations.TestFailed, "Verification failed"),
    CORRECT(5, AllIcons.RunConfigurations.TestPassed, "Verified"),
    ;

    companion object {
        fun of(code: Int): DafnyVerificationStatus? = entries.firstOrNull { it.code == code }
    }
}

data class DafnyVerifiable(val nameStart: Position, val status: DafnyVerificationStatus)

data class DafnySymbolStatus(val uri: String, val version: Int?, val verifiables: List<DafnyVerifiable>)

@Service(Service.Level.PROJECT)
class DafnyVerificationStatusService(private val project: Project) : Disposable {
    private val descriptor = DafnyLspClientDescriptor(project)
    private val statuses = mutableMapOf<String, DafnySymbolStatus>()

    init {
        EditorFactory.getInstance().eventMulticaster.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                if (statuses.isEmpty()) return
                val file = FileDocumentManager.getInstance().getFile(event.document) ?: return
                if (statuses.remove(descriptor.getFileUri(file)) != null) removeIcons(event.document)
            }
        }, this)
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileClosed(source: FileEditorManager, file: VirtualFile) {
                if (source.isFileOpen(file)) return
                statuses.remove(descriptor.getFileUri(file))
                FileDocumentManager.getInstance().getCachedDocument(file)?.let(::removeIcons)
            }
        })
    }

    @RequiresEdt
    fun show(status: DafnySymbolStatus, documentVersion: (Document) -> Int?) {
        val documents = openDocuments(project, descriptor, status.uri)
        if (documents.any { isOlderThan(status.version, it, documentVersion) }) return
        statuses[status.uri] = status
        documents.forEach { document ->
            removeIcons(document)
            val markup = DocumentMarkupModel.forDocument(document, project, true)
            status.verifiables
                .filter { it.nameStart.line < document.lineCount }
                .forEach { verifiable ->
                    markup.addLineHighlighter(verifiable.nameStart.line, HighlighterLayer.FIRST, null).gutterIconRenderer =
                        DafnyStatusIcon(status.uri, verifiable)
                }
        }
    }

    @RequiresEdt
    fun verifiables(file: VirtualFile): List<DafnyVerifiable> =
        statuses[descriptor.getFileUri(file)]?.verifiables.orEmpty()

    @RequiresEdt
    fun clear() {
        statuses.clear()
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

data class DafnyStatusIcon(val uri: String, val verifiable: DafnyVerifiable) : GutterIconRenderer() {
    override fun getIcon(): Icon = verifiable.status.icon

    override fun getTooltipText(): String = verifiable.status.tooltip

    override fun isNavigateAction(): Boolean = true

    override fun getClickAction(): AnAction = DumbAwareAction.create { e ->
        e.project?.let { sendSymbolRequest(it, uri, verifiable.nameStart, DafnyLanguageServer::verifySymbol) }
    }
}

fun openDocuments(project: Project, descriptor: DafnyLspClientDescriptor, uri: String): List<Document> =
    FileEditorManager.getInstance(project).openFiles
        .filter { descriptor.getFileUri(it) == uri }
        .mapNotNull { FileDocumentManager.getInstance().getCachedDocument(it) }

fun isOlderThan(version: Int?, document: Document, documentVersion: (Document) -> Int?): Boolean {
    val current = documentVersion(document) ?: return false
    return version != null && version < current
}

fun MarkupModel.removeHighlighters(predicate: (RangeHighlighter) -> Boolean) {
    allHighlighters.filter(predicate).forEach(::removeHighlighter)
}
