package com.jsoizo.intellij.dafny.domain

import kotlinx.collections.immutable.ImmutableList

internal class DafnyCounterExample private constructor(val position: SourcePosition, val assumption: String) {
    companion object {
        fun create(line: Int, character: Int, assumption: String): DafnyCounterExample? {
            if (line < 0 || character < 0 || assumption.isBlank()) return null
            return DafnyCounterExample(SourcePosition(line, character), assumption)
        }
    }
}

internal class CounterExampleTrace private constructor(val items: ImmutableList<DafnyCounterExample>) {
    companion object {
        fun from(items: ImmutableList<DafnyCounterExample>): CounterExampleTrace? =
            if (items.isEmpty()) null else CounterExampleTrace(items)
    }
}
