package com.jsoizo.intellij.dafny.domain

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

internal enum class DafnyVerificationStatus { STALE, QUEUED, RUNNING, ERROR, CORRECT }

internal data class DafnyVerifiable(val nameStart: SourcePosition, val status: DafnyVerificationStatus)

internal enum class CompilationOutcome { SUCCEEDED, FAILED }

internal sealed interface VerificationEvent {
    val uri: DocumentUri

    class Symbols(override val uri: DocumentUri, verifiables: List<DafnyVerifiable>) : VerificationEvent {
        val verifiables = verifiables.toPersistentList()
    }

    class Ghosts(override val uri: DocumentUri, ranges: List<SourceRange>) : VerificationEvent {
        val ranges = ranges.toPersistentList()
    }

    class Compilation(override val uri: DocumentUri, val outcome: CompilationOutcome) : VerificationEvent
}

internal class GhostSnapshot(val ranges: ImmutableList<SourceRange>) {
    class Identity
    val identity = Identity()
}

internal data class VerificationState(
    val verifiables: ImmutableList<DafnyVerifiable> = persistentListOf(),
    val compilation: CompilationOutcome = CompilationOutcome.SUCCEEDED,
    val ghosts: GhostSnapshot? = null,
) {
    fun reduce(event: VerificationEvent): VerificationState = when (event) {
        is VerificationEvent.Symbols -> copy(verifiables = event.verifiables)
        is VerificationEvent.Ghosts -> copy(ghosts = event.ranges.takeIf { it.isNotEmpty() }?.let(::GhostSnapshot))
        is VerificationEvent.Compilation -> if (event.outcome == compilation) this else copy(compilation = event.outcome)
    }

    fun display(): List<DafnyVerifiable> {
        if (compilation != CompilationOutcome.FAILED) return verifiables
        return verifiables.map {
            when (it.status) {
                DafnyVerificationStatus.QUEUED, DafnyVerificationStatus.RUNNING -> it.copy(status = DafnyVerificationStatus.STALE)
                DafnyVerificationStatus.STALE, DafnyVerificationStatus.ERROR, DafnyVerificationStatus.CORRECT -> it
            }
        }
    }

    fun methodAtCaret(caretLine: Int): DafnyVerifiable? =
        verifiables.asSequence().filter { it.nameStart.line <= caretLine }
            .maxByOrNull { it.nameStart }
}
