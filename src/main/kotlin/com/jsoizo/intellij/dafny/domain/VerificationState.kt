package com.jsoizo.intellij.dafny.domain

import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentHashMapOf

internal enum class DafnyVerificationStatus { STALE, QUEUED, RUNNING, ERROR, CORRECT }

internal data class DafnyVerifiable(val nameStart: SourcePosition, val status: DafnyVerificationStatus)

internal enum class CompilationOutcome { SUCCEEDED, FAILED }

internal sealed interface VerificationEvent {
    data class Symbols(val uri: DocumentUri, val verifiables: List<DafnyVerifiable>) : VerificationEvent
    data class Compilation(val uri: DocumentUri, val outcome: CompilationOutcome) : VerificationEvent
    data object ServerStopped : VerificationEvent
}

internal class VerificationState private constructor(
    private val documents: PersistentMap<DocumentUri, DocumentVerification>,
) {
    constructor() : this(persistentHashMapOf())

    fun reduce(event: VerificationEvent): VerificationState = when (event) {
        is VerificationEvent.Symbols -> {
            val previous = documents[event.uri] ?: DocumentVerification()
            VerificationState(documents.put(event.uri, previous.copy(verifiables = event.verifiables.toList())))
        }
        is VerificationEvent.Compilation -> {
            val previous = documents[event.uri] ?: DocumentVerification()
            if (previous.compilation == event.outcome) this
            else VerificationState(documents.put(event.uri, previous.copy(compilation = event.outcome)))
        }
        VerificationEvent.ServerStopped -> VerificationState()
    }

    fun verifiables(uri: DocumentUri): List<DafnyVerifiable> = documents[uri]?.verifiables.orEmpty()

    fun display(uri: DocumentUri): List<DafnyVerifiable> {
        val document = documents[uri] ?: return emptyList()
        if (document.compilation != CompilationOutcome.FAILED) return document.verifiables
        return document.verifiables.map {
            when (it.status) {
                DafnyVerificationStatus.QUEUED, DafnyVerificationStatus.RUNNING -> it.copy(status = DafnyVerificationStatus.STALE)
                DafnyVerificationStatus.STALE, DafnyVerificationStatus.ERROR, DafnyVerificationStatus.CORRECT -> it
            }
        }
    }

    fun methodAtCaret(uri: DocumentUri, caretLine: Int): DafnyVerifiable? =
        verifiables(uri).filter { it.nameStart.line <= caretLine }
            .maxWithOrNull(compareBy({ it.nameStart.line }, { it.nameStart.character }))
}

private data class DocumentVerification(
    val verifiables: List<DafnyVerifiable> = emptyList(),
    val compilation: CompilationOutcome = CompilationOutcome.SUCCEEDED,
)
