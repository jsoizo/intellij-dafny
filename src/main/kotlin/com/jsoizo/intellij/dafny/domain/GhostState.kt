package com.jsoizo.intellij.dafny.domain

import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentHashMapOf

internal class GhostSnapshot(ranges: List<SourceRange>) {
    val ranges = ranges.toList()
}

internal sealed interface GhostEvent {
    data class Diagnostics(val uri: DocumentUri, val ranges: List<SourceRange>) : GhostEvent
    data object ServerStopped : GhostEvent
}

internal class GhostState private constructor(private val documents: PersistentMap<DocumentUri, GhostSnapshot>) {
    constructor() : this(persistentHashMapOf())

    fun reduce(event: GhostEvent): GhostState = when (event) {
        is GhostEvent.Diagnostics -> GhostState(documents.put(event.uri, GhostSnapshot(event.ranges)))
        GhostEvent.ServerStopped -> GhostState()
    }

    fun snapshot(uri: DocumentUri): GhostSnapshot? = documents[uri]
}
