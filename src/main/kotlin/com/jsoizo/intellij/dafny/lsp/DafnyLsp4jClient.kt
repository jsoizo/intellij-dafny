package com.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonElement
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.platform.lsp.api.Lsp4jClient
import com.intellij.platform.lsp.api.LspClientDescriptor
import com.intellij.platform.lsp.api.LspServerNotificationsHandler
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification

internal class DafnyLsp4jClient(handler: LspServerNotificationsHandler, private val descriptor: LspClientDescriptor) : Lsp4jClient(handler) {
    private val project: Project = descriptor.project

    @JsonNotification("dafny/textDocument/symbolStatus")
    fun symbolStatus(params: SymbolStatusParams) {
        val status = DafnySymbolStatus(
            ideUri(params.uri),
            params.namedVerifiables.mapNotNull { verifiable ->
                DafnyVerificationStatus.of(verifiable.status)?.let { DafnyVerifiable(verifiable.nameRange.start, it) }
            },
        )
        onEdt { DafnyVerificationStatusService.getInstance(project).show(status) }
    }

    @JsonNotification("dafny/ghost/diagnostics")
    fun ghostDiagnostics(params: GhostDiagnosticsParams) {
        val ghosts = DafnyGhostRanges(ideUri(params.uri), params.diagnostics.map { it.range })
        onEdt { DafnyGhostHighlighter.getInstance(project).show(ghosts) }
    }

    @JsonNotification("dafny/compilation/status")
    fun compilationStatus(params: CompilationStatusParams) {
        val uri = ideUri(params.uri)
        val failed = compilationFailed(params.status) ?: return
        onEdt { DafnyVerificationStatusService.getInstance(project).showCompilation(uri, failed) }
    }

    // lsp4j logs a warning for every notification that has no handler.
    @JsonNotification("serverStarted")
    fun serverStarted(params: JsonElement) = Unit

    @JsonNotification("dafnyLanguageServerVersionReceived")
    fun versionReceived(params: JsonElement) = Unit

    // Dafny escapes characters such as parentheses that the IDE leaves as they are.
    private fun ideUri(uri: String): String = descriptor.findFileByUri(uri)?.let(descriptor::getFileUri) ?: uri

    private fun onEdt(action: () -> Unit) = ApplicationManager.getApplication().invokeLater(action, project.disposed)
}

internal class CompilationStatusParams(val uri: String, val status: String)

// Parsing and ResolutionStarted only report progress, so they leave the last outcome in place.
internal fun compilationFailed(status: String): Boolean? = when (status) {
    "ParsingFailed", "ResolutionFailed", "InternalException" -> true
    "ResolutionSucceeded" -> false
    else -> null
}

internal class SymbolStatusParams(val uri: String, val namedVerifiables: List<NamedVerifiable>)

internal class NamedVerifiable(val nameRange: Range, val status: Int)

internal class GhostDiagnosticsParams(val uri: String, val diagnostics: List<GhostDiagnostic>)

internal class GhostDiagnostic(val range: Range)
