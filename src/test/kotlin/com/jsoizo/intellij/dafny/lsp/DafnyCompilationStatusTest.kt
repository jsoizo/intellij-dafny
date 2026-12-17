package com.jsoizo.intellij.dafny.lsp

import junit.framework.TestCase

class DafnyCompilationStatusTest : TestCase() {
    fun testOnlyAFinishedCompilationDecidesWhetherItFailed() {
        val statuses = listOf("Parsing", "InternalException", "ParsingFailed", "ResolutionStarted", "ResolutionFailed", "ResolutionSucceeded")

        assertEquals(listOf(null, true, true, null, true, false), statuses.map(::compilationFailed))
    }
}
