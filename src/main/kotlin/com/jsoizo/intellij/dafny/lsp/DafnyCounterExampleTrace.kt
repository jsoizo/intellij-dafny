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
    private val documentListeners = mutableMapOf<DocumentUri, Pair<Document, DocumentListener>>()
    private var nextRequestId = 0L

    init {
        project.messageBus.connect(this).subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                if (!isDafnyFile(file)) return
                val uri = documents.uri(file)
                val visible = states[uri] as? TraceState.Visible ?: return
                val document = FileDocumentManager.getInstance().getDocument(file) ?: return
                renderer.draw(uri, document, visible.items)
            }
        })
    }

    @RequiresEdt
    fun show(uri: DocumentUri, document: Document, request: () -> CompletableFuture<List<DafnyCounterExample>>) {
        if (states.containsKey(uri)) return
        val requestId = ++nextRequestId
        states[uri] = TraceState.Loading(requestId)
        val listener = object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) = hide(uri)
        }
        documentListeners[uri] = document to listener
        document.addDocumentListener(listener)

        val future = try {
            request()
        } catch (_: RuntimeException) {
            finish(uri, document, requestId, emptyList())
            return
        }
        future.whenComplete { items, error ->
            ApplicationManager.getApplication().invokeLater(
                {
                    finish(uri, document, requestId, if (error == null) items.orEmpty() else emptyList())
                },
                project.disposed,
            )
        }
    }

    @RequiresEdt
    fun hide(uri: DocumentUri) {
        states.remove(uri)
        documentListeners.remove(uri)?.let { (document, listener) -> document.removeDocumentListener(listener) }
        renderer.clear(uri)
    }

    @RequiresEdt
    fun isShowing(uri: DocumentUri): Boolean = states.containsKey(uri)

    @RequiresEdt
    fun clear() = states.keys.toList().forEach(::hide)

    private fun finish(uri: DocumentUri, document: Document, requestId: Long, items: List<DafnyCounterExample>) {
        if ((states[uri] as? TraceState.Loading)?.requestId != requestId) return
        val validItems = items.filter { item ->
            val line = item.position.line
            line in 0 until document.lineCount &&
                item.position.character in 0..(document.getLineEndOffset(line) - document.getLineStartOffset(line))
        }
        if (validItems.isEmpty()) {
            hide(uri)
            return
        }
        states[uri] = TraceState.Visible(requestId, validItems)
        renderer.draw(uri, document, validItems)
    }

    override fun dispose() = clear()

    private sealed interface TraceState {
        val requestId: Long

        data class Loading(override val requestId: Long) : TraceState
        data class Visible(override val requestId: Long, val items: List<DafnyCounterExample>) : TraceState
    }

    companion object {
        fun getInstance(project: Project): DafnyCounterExampleTraceService = project.service()
    }
}
