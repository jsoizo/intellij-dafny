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
import com.jsoizo.intellij.dafny.domain.GhostEvent
import com.jsoizo.intellij.dafny.domain.GhostState

@Service(Service.Level.PROJECT)
internal class DafnyGhostHighlighter(private val project: Project) : Disposable {
    private val documents = DafnyEditorDocuments(project)
    private val renderer = DafnyGhostRenderer(project)
    private var state = GhostState()

    init {
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                if (!isDafnyFile(file)) return
                val document = FileDocumentManager.getInstance().getDocument(file) ?: return
                renderer.reopen(document, state.snapshot(documents.uri(file)))
            }
        })
    }

    @RequiresEdt
    fun dispatch(event: GhostEvent) {
        state = state.reduce(event)
        when (event) {
            is GhostEvent.Diagnostics -> {
                val snapshot = state.snapshot(event.uri)
                documents.open(event.uri).forEach { renderer.draw(it, snapshot) }
            }
            GhostEvent.ServerStopped -> documents.open().forEach(renderer::clear)
        }
    }

    override fun dispose() = Unit

    companion object {
        fun getInstance(project: Project): DafnyGhostHighlighter = project.service()
    }
}
