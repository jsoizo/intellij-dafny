package com.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonElement
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent
import com.intellij.util.concurrency.annotations.RequiresEdt
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.SourcePosition
import org.eclipse.lsp4j.TextDocumentIdentifier
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture

internal data class DafnyCounterExample(val position: SourcePosition, val assumption: String)

internal data class DafnyCounterExampleParams(
    val textDocument: TextDocumentIdentifier,
    val counterExampleDepth: Int = DEFAULT_COUNTER_EXAMPLE_DEPTH,
) {
    companion object {
        const val DEFAULT_COUNTER_EXAMPLE_DEPTH = 5
    }
}

internal fun parseCounterExampleResponse(response: JsonElement): List<DafnyCounterExample> {
    if (!response.isJsonArray) return emptyList()
    return response.asJsonArray.mapNotNull { item ->
        if (!item.isJsonObject) return@mapNotNull null
        val objectValue = item.asJsonObject
        val position = objectValue.get("position")?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val line = position.get("line")?.asNonNegativeInt() ?: return@mapNotNull null
        val character = position.get("character")?.asNonNegativeInt() ?: return@mapNotNull null
        val assumption = objectValue.get("assumption")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            ?: return@mapNotNull null
        DafnyCounterExample(SourcePosition(line, character), assumption)
    }
}

private fun JsonElement.asNonNegativeInt(): Int? {
    if (!isJsonPrimitive || !asJsonPrimitive.isNumber) return null
    return asJsonPrimitive.asString.toIntOrNull()?.takeIf { it >= 0 }
}

@Service(Service.Level.PROJECT)
internal class DafnyCounterExampleTraceService(private val project: Project) : Disposable {
    private val documents = DafnyEditorDocuments(project)
    private val renderer = DafnyCounterExampleRenderer(project)
    private val states = mutableMapOf<DocumentUri, TraceState>()

    init {
        val connection = project.messageBus.connect(this)
        connection.subscribe(VirtualFileManager.VFS_CHANGES, object : BulkFileListener {
            override fun after(events: List<VFileEvent>) {
                if (states.isEmpty() || events.none { it.changesPath() }) return
                for ((uri, state) in states.toMap()) {
                    val file = FileDocumentManager.getInstance().getFile(state.document)
                    if (file == null || !file.isValid || documents.uri(file) != uri) hide(uri)
                }
            }
        })
        connection.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                if (!isDafnyFile(file)) return
                val uri = documents.uri(file)
                val state = states[uri] ?: return
                if (state.items.isNotEmpty()) renderer.draw(uri, state.document, state.items)
            }
        })
    }

    @RequiresEdt
    fun show(uri: DocumentUri, document: Document, request: () -> CompletableFuture<List<DafnyCounterExample>>) {
        if (states.containsKey(uri)) return
        val listener = object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) = hide(uri)
        }
        val state = TraceState(document)
        states[uri] = state
        document.addDocumentListener(listener, state.lifetime)

        val future = try {
            request()
        } catch (error: RuntimeException) {
            hide(uri)
            if (error is CancellationException) throw error
            return
        }
        future.whenComplete { items, error ->
            ApplicationManager.getApplication().invokeLater(
                {
                    finish(uri, state, if (error == null) items.orEmpty() else emptyList())
                },
                project.disposed,
            )
        }
    }

    @RequiresEdt
    fun hide(uri: DocumentUri) {
        val state = states.remove(uri) ?: return
        Disposer.dispose(state.lifetime)
        renderer.clear(uri)
    }

    @RequiresEdt
    fun isShowing(uri: DocumentUri): Boolean = states.containsKey(uri)

    @RequiresEdt
    fun clear() = states.keys.toList().forEach(::hide)

    private fun finish(uri: DocumentUri, state: TraceState, items: List<DafnyCounterExample>) {
        if (states[uri] !== state) return
        val document = state.document
        val validItems = items.filter { item ->
            val line = item.position.line
            item.assumption.isNotBlank() && line in 0 until document.lineCount &&
                item.position.character in 0..(document.getLineEndOffset(line) - document.getLineStartOffset(line))
        }
        if (validItems.isEmpty()) {
            hide(uri)
            return
        }
        state.items = validItems
        renderer.draw(uri, document, validItems)
    }

    override fun dispose() = clear()

    private class TraceState(val document: Document) {
        val lifetime = Disposer.newDisposable()
        var items: List<DafnyCounterExample> = emptyList()
    }

    private fun VFileEvent.changesPath() =
        this is VFileDeleteEvent || this is VFileMoveEvent ||
            this is VFilePropertyChangeEvent && propertyName == VirtualFile.PROP_NAME

    companion object {
        fun getInstance(project: Project): DafnyCounterExampleTraceService = project.service()
    }
}
