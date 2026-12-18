package com.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonElement
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.platform.lsp.api.Lsp4jClient
import com.intellij.platform.lsp.api.LspClientDescriptor
import com.intellij.platform.lsp.api.LspServerNotificationsHandler
import com.jsoizo.intellij.dafny.domain.CompilationOutcome
import com.jsoizo.intellij.dafny.domain.DafnyVerifiable
import com.jsoizo.intellij.dafny.domain.DafnyVerificationStatus
import com.jsoizo.intellij.dafny.domain.DocumentUri
import com.jsoizo.intellij.dafny.domain.GhostEvent
import com.jsoizo.intellij.dafny.domain.SourcePosition
import com.jsoizo.intellij.dafny.domain.SourceRange
import com.jsoizo.intellij.dafny.domain.VerificationEvent
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification

internal class DafnyLsp4jClient(handler: LspServerNotificationsHandler, private val descriptor: LspClientDescriptor) : Lsp4jClient(handler) {
    private val project: Project = descriptor.project

    @JsonNotification("dafny/textDocument/symbolStatus")
    fun symbolStatus(params: SymbolStatusParams) {
        val status = VerificationEvent.Symbols(
            ideUri(params.uri),
            params.namedVerifiables.mapNotNull { verifiable ->
                verificationStatus(verifiable.status)?.let { DafnyVerifiable(verifiable.nameRange.start.toSourcePosition(), it) }
            },
        )
        onEdt { DafnyVerificationStatusService.getInstance(project).dispatch(status) }
    }

    @JsonNotification("dafny/ghost/diagnostics")
    fun ghostDiagnostics(params: GhostDiagnosticsParams) {
        val ghosts = GhostEvent.Diagnostics(ideUri(params.uri), params.diagnostics.map { it.range.toSourceRange() })
        onEdt { DafnyGhostHighlighter.getInstance(project).dispatch(ghosts) }
    }

    @JsonNotification("dafny/compilation/status")
    fun compilationStatus(params: CompilationStatusParams) {
        val uri = ideUri(params.uri)
        val failed = compilationFailed(params.status) ?: return
        val outcome = if (failed) CompilationOutcome.FAILED else CompilationOutcome.SUCCEEDED
        onEdt { DafnyVerificationStatusService.getInstance(project).dispatch(VerificationEvent.Compilation(uri, outcome)) }
    }

    // lsp4j logs a warning for every notification that has no handler.
    @JsonNotification("serverStarted")
    fun serverStarted(params: JsonElement) = Unit

    @JsonNotification("dafnyLanguageServerVersionReceived")
    fun versionReceived(params: JsonElement) = Unit

    // Dafny escapes characters such as parentheses that the IDE leaves as they are.
    private fun ideUri(uri: String): DocumentUri = DocumentUri(descriptor.findFileByUri(uri)?.let(descriptor::getFileUri) ?: uri)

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

private fun verificationStatus(code: Int): DafnyVerificationStatus? = when (code) {
    0 -> DafnyVerificationStatus.STALE
    1 -> DafnyVerificationStatus.QUEUED
    2 -> DafnyVerificationStatus.RUNNING
    4 -> DafnyVerificationStatus.ERROR
    5 -> DafnyVerificationStatus.CORRECT
    else -> null
}

internal fun Position.toSourcePosition(): SourcePosition = SourcePosition(line, character)

internal fun Range.toSourceRange(): SourceRange = SourceRange(start.toSourcePosition(), end.toSourcePosition())
