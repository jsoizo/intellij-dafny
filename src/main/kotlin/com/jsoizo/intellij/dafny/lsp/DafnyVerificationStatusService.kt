package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.util.concurrency.annotations.RequiresEdt
import com.jsoizo.intellij.dafny.domain.DafnyVerifiable
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.VerificationEvent
import com.jsoizo.intellij.dafny.domain.VerificationState
import kotlinx.collections.immutable.persistentHashMapOf

@Service(Service.Level.PROJECT)
internal class DafnyVerificationStatusService(project: Project) : Disposable {
    private val documents = DafnyEditorDocuments(project)
    private val icons = DafnyVerificationRenderer(project)
    private val ghosts = DafnyGhostRenderer(project)
    private var states = persistentHashMapOf<DocumentUri, VerificationState>()

    init {
        val connection = project.messageBus.connect(this)
        connection.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                if (!isDafnyFile(file)) return
                val document = FileDocumentManager.getInstance().getDocument(file) ?: return
                val uri = documents.uri(file)
                val state = states[uri]
                icons.draw(document, uri, state?.display().orEmpty())
                ghosts.reopen(document, state?.ghosts)
            }
        })
        connection.subscribe(VirtualFileManager.VFS_CHANGES, object : BulkFileListener {
            override fun before(events: List<VFileEvent>) {
                if (states.isEmpty()) return
                for (event in events) {
                    if (!event.changesPath()) continue
                    event.file?.let(::forget)
                }
            }
        })
    }

    @RequiresEdt
    fun dispatch(event: VerificationEvent) {
        val uri = event.uri
        val previous = states[uri] ?: EMPTY
        val next = previous.reduce(event)
        if (next === previous) return
        states = if (next == EMPTY) states.remove(uri) else states.put(uri, next)
        for (document in documents.open(uri)) {
            when (event) {
                is VerificationEvent.Ghosts -> ghosts.draw(document, next.ghosts)
                is VerificationEvent.Symbols, is VerificationEvent.Compilation -> icons.draw(document, uri, next.display())
            }
        }
    }

    private fun forget(file: VirtualFile) {
        val uri = documents.uri(file)
        if (file.isDirectory) {
            val prefix = uri.value.trimEnd('/') + "/"
            for (key in states.keys) {
                if (key.value.startsWith(prefix)) forget(key)
            }
        } else {
            forget(uri)
        }
    }

    private fun forget(uri: DocumentUri) {
        if (uri !in states) return
        states = states.remove(uri)
        documents.open(uri).forEach(::clear)
    }

    private fun clear(document: Document) {
        icons.clear(document)
        ghosts.clear(document)
    }

    @RequiresEdt
    fun clear() {
        states = states.clear()
        documents.open().forEach(::clear)
    }

    @RequiresEdt
    fun verifiables(file: VirtualFile): List<DafnyVerifiable> = states[documents.uri(file)]?.verifiables.orEmpty()

    @RequiresEdt
    fun methodAtCaret(file: VirtualFile, caretLine: Int): DafnyVerifiable? = states[documents.uri(file)]?.methodAtCaret(caretLine)

    override fun dispose() = Unit

    companion object {
        private val EMPTY = VerificationState()

        fun getInstance(project: Project): DafnyVerificationStatusService = project.service()
    }
}
