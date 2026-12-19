package com.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonElement
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.platform.lsp.api.Lsp4jClient
import com.intellij.platform.lsp.api.LspClientDescriptor
import com.intellij.platform.lsp.api.LspServerNotificationsHandler
import com.jsoizo.intellij.dafny.domain.CompilationOutcome
import com.jsoizo.intellij.dafny.domain.DafnyVerifiable
import com.jsoizo.intellij.dafny.domain.DafnyVerificationStatus
import com.jsoizo.intellij.dafny.domain.DocumentUri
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
        val symbols = params.namedVerifiables.mapNotNull { verifiable ->
            val status = verificationStatus(verifiable.status) ?: return@mapNotNull null
            val start = verifiable.nameRange.start.toSourcePosition() ?: return@mapNotNull null
            DafnyVerifiable(start, status)
        }
        dispatch(params.uri) { VerificationEvent.Symbols(it, symbols) }
    }

    @JsonNotification("dafny/ghost/diagnostics")
    fun ghostDiagnostics(params: GhostDiagnosticsParams) {
        val ranges = params.diagnostics.mapNotNull { it.range.toSourceRange() }
        dispatch(params.uri) { VerificationEvent.Ghosts(it, ranges) }
    }

    @JsonNotification("dafny/compilation/status")
    fun compilationStatus(params: CompilationStatusParams) {
        val outcome = compilationOutcome(params.status) ?: return
        dispatch(params.uri) { VerificationEvent.Compilation(it, outcome) }
    }

    // lsp4j logs a warning for every notification that has no handler.
    @JsonNotification("serverStarted")
    fun serverStarted(params: JsonElement) = Unit

    @JsonNotification("dafnyLanguageServerVersionReceived")
    fun versionReceived(params: JsonElement) = Unit

    private fun dispatch(uri: String, event: (DocumentUri) -> VerificationEvent) {
        val file = descriptor.findFileByUri(uri)
        // Dafny escapes characters such as parentheses that the IDE leaves as they are.
        val update = event(DocumentUri(file?.let(descriptor::getFileUri) ?: uri))
        ApplicationManager.getApplication().invokeLater({
            val target = file ?: FileEditorManager.getInstance(project).openFiles.firstOrNull { descriptor.getFileUri(it) == uri }
            if (target == null || !target.isValid || descriptor.getFileUri(target) != update.uri.value) return@invokeLater
            DafnyVerificationStatusService.getInstance(project).dispatch(update)
        }, project.disposed)
    }
}

internal class CompilationStatusParams(val uri: String, val status: String)

// Parsing and ResolutionStarted only report progress, so they leave the last outcome in place.
internal fun compilationOutcome(status: String): CompilationOutcome? = when (status) {
    "ParsingFailed", "ResolutionFailed", "InternalException" -> CompilationOutcome.FAILED
    "ResolutionSucceeded" -> CompilationOutcome.SUCCEEDED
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

internal fun Position.toSourcePosition(): SourcePosition? =
    if (line < 0 || character < 0) null else SourcePosition(line, character)

internal fun Range.toSourceRange(): SourceRange? {
    val from = start.toSourcePosition() ?: return null
    val to = end.toSourcePosition() ?: return null
    return if (from <= to) SourceRange(from, to) else null
}
