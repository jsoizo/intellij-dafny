package com.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonElement
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.util.concurrency.annotations.RequiresEdt
import com.jsoizo.intellij.dafny.domain.CounterExampleTrace
import com.jsoizo.intellij.dafny.domain.DafnyCounterExample
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.SourcePosition
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentHashMapOf
import kotlinx.collections.immutable.toPersistentList
import org.eclipse.lsp4j.TextDocumentIdentifier
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture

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
        val line = position.get("line")?.asInteger() ?: return@mapNotNull null
        val character = position.get("character")?.asInteger() ?: return@mapNotNull null
        val assumption = objectValue.get("assumption")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            ?: return@mapNotNull null
        DafnyCounterExample.create(line, character, assumption)
    }
}

private fun JsonElement.asInteger(): Int? {
    if (!isJsonPrimitive || !asJsonPrimitive.isNumber) return null
    return asJsonPrimitive.asString.toIntOrNull()
}

@Service(Service.Level.PROJECT)
internal class DafnyCounterExampleTraceService(private val project: Project) : Disposable {
    private val documents = DafnyEditorDocuments(project)
    private val renderer = DafnyCounterExampleRenderer(project)
    private var states = persistentHashMapOf<VirtualFile, TraceState>()

    init {
        EditorFactory.getInstance().eventMulticaster.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                if (!ApplicationManager.getApplication().isDispatchThread || states.isEmpty()) return
                val file = FileDocumentManager.getInstance().getFile(event.document) ?: return
                hide(file)
            }
        }, this)
        val connection = project.messageBus.connect(this)
        connection.subscribe(VirtualFileManager.VFS_CHANGES, object : BulkFileListener {
            override fun after(events: List<VFileEvent>) {
                if (states.isEmpty() || events.none { it.changesPath() }) return
                for ((file, state) in states) {
                    if (!file.isValid || documents.uri(file) != state.uri) hide(file)
                }
            }
        })
        connection.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, object : FileEditorManagerListener {
            override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
                val visible = states[file] as? Visible ?: return
                val document = FileDocumentManager.getInstance().getDocument(file)
                if (document?.modificationStamp == visible.stamp) renderer.draw(file, visible.trace) else hide(file)
            }

            override fun fileClosed(source: FileEditorManager, file: VirtualFile) {
                if (states[file] is Pending && !source.isFileOpen(file)) hide(file)
            }
        })
    }

    @RequiresEdt
    fun show(file: VirtualFile, request: (DocumentUri) -> CompletableFuture<List<DafnyCounterExample>>) {
        if (file in states) return
        val document = FileDocumentManager.getInstance().getCachedDocument(file) ?: return
        val starting = Starting(documents.uri(file), document.modificationStamp)
        states = states.put(file, starting)
        val future = try {
            request(starting.uri)
        } catch (error: RuntimeException) {
            if (states[file] === starting) states = states.remove(file)
            if (error is CancellationException) throw error
            return
        }
        if (states[file] !== starting) {
            future.cancel(false)
            return
        }
        val loading = Loading(starting, future)
        states = states.put(file, loading)
        future.whenComplete { items, _ ->
            val snapshot = items.orEmpty().toPersistentList()
            ApplicationManager.getApplication().invokeLater(
                { finish(file, loading, snapshot) },
                project.disposed,
            )
        }
    }

    @RequiresEdt
    fun hide(file: VirtualFile) {
        val state = states[file] ?: return
        states = states.remove(file)
        when (state) {
            is Starting -> Unit
            is Loading -> state.future.cancel(false)
            is Visible -> renderer.clear(file)
        }
    }

    @RequiresEdt
    fun isShowing(file: VirtualFile): Boolean = file in states

    @RequiresEdt
    fun clear() = states.keys.forEach(::hide)

    @RequiresEdt
    private fun finish(file: VirtualFile, loading: Loading, items: PersistentList<DafnyCounterExample>) {
        if (states[file] !== loading) return
        val trace = FileDocumentManager.getInstance().getCachedDocument(file)
            ?.takeIf { it.modificationStamp == loading.stamp }
            ?.let { document -> CounterExampleTrace.from(items.removeAll { it.position !in document }) }
        if (trace == null) return hide(file)
        states = states.put(file, Visible(loading, trace))
        renderer.draw(file, trace)
    }

    override fun dispose() = clear()

    private sealed class TraceState(val uri: DocumentUri, val stamp: Long)

    private sealed class Pending(uri: DocumentUri, stamp: Long) : TraceState(uri, stamp)

    private class Starting(uri: DocumentUri, stamp: Long) : Pending(uri, stamp)

    private class Loading(start: Starting, val future: CompletableFuture<*>) : Pending(start.uri, start.stamp)

    private class Visible(loading: Loading, val trace: CounterExampleTrace) : TraceState(loading.uri, loading.stamp)

    companion object {
        fun getInstance(project: Project): DafnyCounterExampleTraceService = project.service()
    }
}

private operator fun Document.contains(position: SourcePosition): Boolean =
    position.line < lineCount && position.character <= getLineEndOffset(position.line) - getLineStartOffset(position.line)
