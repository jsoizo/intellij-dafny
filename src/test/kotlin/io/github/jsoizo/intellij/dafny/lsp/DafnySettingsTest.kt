package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.util.xmlb.XmlSerializer
import junit.framework.TestCase

class DafnySettingsTest : TestCase() {
    fun testEverySettingSurvivesSavingAndLoading() {
        val state = DafnySettingsState(
            executablePath = "/opt/dafny/dafny",
            verifyOn = DafnyVerifyOn.NEVER,
            cores = 3,
            verificationTimeLimit = 0,
            extraArguments = "--allow-warnings",
            ghostHighlighting = false,
        )

        val saved = XmlSerializer.serialize(state)

        assertEquals(state, XmlSerializer.deserialize(saved, DafnySettingsState::class.java))
    }

    fun testUnsetNumbersStayUnset() {
        val saved = XmlSerializer.serialize(DafnySettingsState(executablePath = "/opt/dafny/dafny"))

        assertEquals(DafnySettingsState(executablePath = "/opt/dafny/dafny"), XmlSerializer.deserialize(saved, DafnySettingsState::class.java))
    }
}
