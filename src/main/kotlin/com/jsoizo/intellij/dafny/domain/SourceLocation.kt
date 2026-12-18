package com.jsoizo.intellij.dafny.domain

@JvmInline
internal value class DocumentUri(val value: String)

internal data class SourcePosition(val line: Int, val character: Int)

internal data class SourceRange(val start: SourcePosition, val end: SourcePosition)
