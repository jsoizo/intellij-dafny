package com.jsoizo.intellij.dafny.domain

@JvmInline
internal value class DocumentUri(val value: String)

internal data class SourcePosition(val line: Int, val character: Int) : Comparable<SourcePosition> {
    init {
        require(line >= 0 && character >= 0)
    }

    override fun compareTo(other: SourcePosition): Int =
        if (line == other.line) character.compareTo(other.character) else line.compareTo(other.line)
}

internal data class SourceRange(val start: SourcePosition, val end: SourcePosition) {
    init {
        require(start <= end)
    }
}
