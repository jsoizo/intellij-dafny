package io.github.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonElement
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Document
import com.intellij.openapi.project.Project
import com.intellij.platform.lsp.api.Lsp4jClient
import com.intellij.platform.lsp.api.LspClientDescriptor
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.platform.lsp.api.LspServerNotificationsHandler
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification

class DafnyLsp4jClient(handler: LspServerNotificationsHandler, private val descriptor: LspClientDescriptor) : Lsp4jClient(handler) {
    private val project: Project = descriptor.project

    @JsonNotification("dafny/textDocument/symbolStatus")
    fun symbolStatus(params: SymbolStatusParams) {
        val status = DafnySymbolStatus(
            ideUri(params.uri),
            params.version,
            params.namedVerifiables.mapNotNull { verifiable ->
                DafnyVerificationStatus.of(verifiable.status)?.let { DafnyVerifiable(verifiable.nameRange.start, it) }
            },
        )
        onEdt { DafnyVerificationStatusService.getInstance(project).show(status, ::documentVersion) }
    }

    // Not checked against the document version: Dafny restarts this notification's version at 1 on every didOpen.
    @JsonNotification("dafny/ghost/diagnostics")
    fun ghostDiagnostics(params: GhostDiagnosticsParams) {
        val ghosts = DafnyGhostRanges(ideUri(params.uri), params.diagnostics.map { it.range })
        onEdt { DafnyGhostHighlighter.getInstance(project).show(ghosts) }
    }

    // lsp4j logs a warning for every notification that has no handler.
    @JsonNotification("dafny/compilation/status")
    fun compilationStatus(params: JsonElement) = Unit

    @JsonNotification("serverStarted")
    fun serverStarted(params: JsonElement) = Unit

    @JsonNotification("dafnyLanguageServerVersionReceived")
    fun versionReceived(params: JsonElement) = Unit

    // Dafny escapes characters such as parentheses that the IDE leaves as they are.
    private fun ideUri(uri: String): String = descriptor.findFileByUri(uri)?.let(descriptor::getFileUri) ?: uri

    private fun documentVersion(document: Document): Int? =
        LspClientManager.getInstance(project).getClients(DafnyLspIntegrationProvider::class.java)
            .firstOrNull()
            ?.getDocumentVersion(document)

    private fun onEdt(action: () -> Unit) = ApplicationManager.getApplication().invokeLater(action, project.disposed)
}

class SymbolStatusParams(val uri: String, val version: Int?, val namedVerifiables: List<NamedVerifiable>)

class NamedVerifiable(val nameRange: Range, val status: Int)

class GhostDiagnosticsParams(val uri: String, val diagnostics: List<GhostDiagnostic>)

class GhostDiagnostic(val range: Range)
