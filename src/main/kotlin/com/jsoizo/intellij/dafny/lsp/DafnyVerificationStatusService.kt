package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.annotations.RequiresEdt
import com.jsoizo.intellij.dafny.domain.DafnyVerifiable
import com.jsoizo.intellij.dafny.domain.VerificationEvent
import com.jsoizo.intellij.dafny.domain.VerificationState

@Service(Service.Level.PROJECT)
internal class DafnyVerificationStatusService(private val project: Project) : Disposable {
    private val documents = DafnyEditorDocuments(project)
    private val renderer = DafnyVerificationRenderer(project)
    private var state = VerificationState()

    init {
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                if (!isDafnyFile(file)) return
                val document = FileDocumentManager.getInstance().getDocument(file) ?: return
                val uri = documents.uri(file)
                renderer.draw(document, uri, state.display(uri))
            }
        })
    }

    @RequiresEdt
    fun dispatch(event: VerificationEvent) {
        val next = state.reduce(event)
        if (next === state) return
        state = next
        val uri = when (event) {
            is VerificationEvent.Symbols -> event.uri
            is VerificationEvent.Compilation -> event.uri
            VerificationEvent.ServerStopped -> {
                documents.open().forEach(renderer::clear)
                return
            }
        }
        val verifiables = state.display(uri)
        documents.open(uri).forEach { renderer.draw(it, uri, verifiables) }
    }

    @RequiresEdt
    fun verifiables(file: VirtualFile): List<DafnyVerifiable> = state.verifiables(documents.uri(file))

    @RequiresEdt
    fun methodAtCaret(file: VirtualFile, caretLine: Int): DafnyVerifiable? = state.methodAtCaret(documents.uri(file), caretLine)

    override fun dispose() = Unit

    companion object {
        fun getInstance(project: Project): DafnyVerificationStatusService = project.service()
    }
}
