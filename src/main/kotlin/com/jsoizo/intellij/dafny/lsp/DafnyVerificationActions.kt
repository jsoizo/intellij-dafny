package com.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonElement
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.util.concurrency.annotations.RequiresEdt
import com.jsoizo.intellij.dafny.domain.DafnyVerifiable
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.SourcePosition
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentPositionParams
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest
import org.eclipse.lsp4j.services.LanguageServer
import java.util.concurrent.CompletableFuture

internal interface DafnyLanguageServer : LanguageServer {
    @JsonRequest("dafny/textDocument/verifySymbol")
    fun verifySymbol(params: TextDocumentPositionParams): CompletableFuture<Boolean>

    @JsonRequest("dafny/textDocument/cancelVerifySymbol")
    fun cancelVerifySymbol(params: TextDocumentPositionParams): CompletableFuture<Boolean>

    @JsonRequest("dafny/counterExample")
    fun counterExample(params: DafnyCounterExampleParams): CompletableFuture<JsonElement>
}

internal typealias DafnySymbolRequest = DafnyLanguageServer.(TextDocumentPositionParams) -> CompletableFuture<Boolean>

internal fun sendCounterExampleRequest(project: Project, uri: DocumentUri): CompletableFuture<List<DafnyCounterExample>> {
    val client = LspClientManager.getInstance(project).getClients(DafnyLspIntegrationProvider::class.java).firstOrNull()
        ?: return CompletableFuture.completedFuture(emptyList())
    val params = DafnyCounterExampleParams(TextDocumentIdentifier(uri.value))
    val response = CompletableFuture<List<DafnyCounterExample>>()
    ApplicationManager.getApplication().executeOnPooledThread {
        try {
            val result = client.sendRequestSync { (it as DafnyLanguageServer).counterExample(params) }
            response.complete(result?.let(::parseCounterExampleResponse).orEmpty())
        } catch (error: Exception) {
            response.completeExceptionally(error)
        }
    }
    return response
}

internal fun sendSymbolRequest(project: Project, uri: DocumentUri, position: SourcePosition, request: DafnySymbolRequest) {
    val client = LspClientManager.getInstance(project).getClients(DafnyLspIntegrationProvider::class.java).firstOrNull() ?: return
    val params = TextDocumentPositionParams(TextDocumentIdentifier(uri.value), Position(position.line, position.character))
    ApplicationManager.getApplication().executeOnPooledThread {
        client.sendRequestSync { (it as DafnyLanguageServer).request(params) }
    }
}

@RequiresEdt
internal fun methodAtCaret(project: Project, editor: Editor, file: VirtualFile): DafnyVerifiable? {
    return DafnyVerificationStatusService.getInstance(project).methodAtCaret(file, editor.caretModel.logicalPosition.line)
}

internal sealed class DafnyMethodAtCaretAction(private val request: DafnySymbolRequest) : DumbAwareAction() {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE)
        e.presentation.isVisible = file != null && isDafnyFile(file)
        e.presentation.isEnabled = e.presentation.isVisible && target(e) != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val (uri, position) = target(e) ?: return
        sendSymbolRequest(project, uri, position, request)
    }

    private fun target(e: AnActionEvent): Pair<DocumentUri, SourcePosition>? {
        val project = e.project ?: return null
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return null
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return null
        val method = methodAtCaret(project, editor, file) ?: return null
        return DocumentUri(DafnyLspClientDescriptor(project).getFileUri(file)) to method.nameStart
    }
}

internal class DafnyVerifyMethodAction : DafnyMethodAtCaretAction(DafnyLanguageServer::verifySymbol)

internal class DafnyCancelVerificationAction : DafnyMethodAtCaretAction(DafnyLanguageServer::cancelVerifySymbol)

internal class DafnyShowCounterExampleTraceAction : DafnyCounterExampleTraceAction(show = true)

internal class DafnyHideCounterExampleTraceAction : DafnyCounterExampleTraceAction(show = false)

internal sealed class DafnyCounterExampleTraceAction(private val show: Boolean) : DumbAwareAction() {
    init {
        templatePresentation.text = if (show) "Show Dafny Counterexample" else "Hide Dafny Counterexample"
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val project = e.project
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE)
        val hasEditor = e.getData(CommonDataKeys.EDITOR) != null
        val uri = if (project != null && file != null && hasEditor && isDafnyFile(file)) {
            DocumentUri(DafnyLspClientDescriptor(project).getFileUri(file))
        } else {
            null
        }
        val active = if (project != null && uri != null) DafnyCounterExampleTraceService.getInstance(project).isShowing(uri) else false
        e.presentation.isVisible = uri != null
        e.presentation.isEnabled = uri != null && (if (show) !active else active)
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return
        if (!isDafnyFile(file)) return
        val uri = DocumentUri(DafnyLspClientDescriptor(project).getFileUri(file))
        val service = DafnyCounterExampleTraceService.getInstance(project)
        if (show) {
            service.show(uri, editor.document) { sendCounterExampleRequest(project, uri) }
        } else {
            service.hide(uri)
        }
    }
}
