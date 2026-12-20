package com.jsoizo.intellij.dafny.lsp

import com.jsoizo.intellij.dafny.domain.CompilationOutcome.FAILED
import com.jsoizo.intellij.dafny.domain.CompilationOutcome.SUCCEEDED
import junit.framework.TestCase

class DafnyCompilationStatusTest : TestCase() {
    fun testOnlyAFinishedCompilationDecidesWhetherItFailed() {
        val statuses = listOf("Parsing", "InternalException", "ParsingFailed", "ResolutionStarted", "ResolutionFailed", "ResolutionSucceeded")

        assertEquals(listOf(null, FAILED, FAILED, null, FAILED, SUCCEEDED), statuses.map(::compilationOutcome))
    }
}
