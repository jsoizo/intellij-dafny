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
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.concurrency.annotations.RequiresEdt
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.SourcePosition
import org.eclipse.lsp4j.TextDocumentIdentifier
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
        val fields = item.asJsonObject
        val position = fields.get("position")?.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val line = position.get("line")?.asIntegerOrNull() ?: return@mapNotNull null
        val character = position.get("character")?.asIntegerOrNull() ?: return@mapNotNull null
        val assumption = fields.get("assumption")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            ?: return@mapNotNull null
        if (line < 0 || character < 0) return@mapNotNull null
        DafnyCounterExample(SourcePosition(line, character), assumption)
    }
}

private fun JsonElement.asIntegerOrNull(): Int? {
    if (!isJsonPrimitive || !asJsonPrimitive.isNumber) return null
    return asString.toIntOrNull()
}

@Service(Service.Level.PROJECT)
internal class DafnyCounterExampleTraceService(private val project: Project) : Disposable {
    private val documents = DafnyEditorDocuments(project)
    private val renderer = DafnyCounterExampleRenderer(project)
    private val states = mutableMapOf<DocumentUri, TraceState>()
    private val listeners = mutableMapOf<DocumentUri, Pair<Document, DocumentListener>>()
    private var nextRequestId = 0L

    init {
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                if (!isDafnyFile(file)) return
                val uri = documents.uri(file)
                val trace = (states[uri] as? TraceState.Visible)?.items ?: return
                renderer.draw(uri, FileDocumentManager.getInstance().getDocument(file) ?: return, trace)
            }
        })
    }

    @RequiresEdt
    fun show(uri: DocumentUri, document: Document, request: () -> CompletableFuture<List<DafnyCounterExample>>) {
        if (uri in states) return

        val requestId = ++nextRequestId
        states[uri] = TraceState.Loading(requestId)
        observeEdits(uri, document)
        try {
            request().whenComplete { items, error ->
                ApplicationManager.getApplication().invokeLater(
                    {
                        val trace = if (error == null) items.orEmpty() else emptyList()
                        complete(uri, requestId, document, trace)
                    },
                    project.disposed,
                )
            }
        } catch (_: RuntimeException) {
            complete(uri, requestId, document, emptyList())
        }
    }

    @RequiresEdt
    fun hide(uri: DocumentUri) {
        states.remove(uri)
        listeners.remove(uri)?.let { (document, listener) -> document.removeDocumentListener(listener) }
        renderer.clear(uri)
    }

    @RequiresEdt
    fun isShowing(uri: DocumentUri): Boolean = uri in states

    @RequiresEdt
    fun clear() = states.keys.toList().forEach(::hide)

    private fun complete(uri: DocumentUri, requestId: Long, document: Document, items: List<DafnyCounterExample>) {
        if ((states[uri] as? TraceState.Loading)?.requestId != requestId) return
        val validItems = items.filter { item -> item.position.isValidIn(document) }
        if (validItems.isEmpty()) {
            hide(uri)
            return
        }
        states[uri] = TraceState.Visible(requestId, validItems)
        renderer.draw(uri, document, validItems)
    }

    private fun observeEdits(uri: DocumentUri, document: Document) {
        val listener = object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                hide(uri)
            }
        }
        listeners[uri] = document to listener
        document.addDocumentListener(listener, this)
    }

    override fun dispose() = clear()

    private sealed interface TraceState {
        data class Loading(val requestId: Long) : TraceState
        data class Visible(val requestId: Long, val items: List<DafnyCounterExample>) : TraceState
    }

    companion object {
        fun getInstance(project: Project): DafnyCounterExampleTraceService = project.service()
    }
}

private fun SourcePosition.isValidIn(document: Document): Boolean {
    if (line !in 0 until document.lineCount) return false
    val lineLength = document.getLineEndOffset(line) - document.getLineStartOffset(line)
    return character in 0..lineLength
}
