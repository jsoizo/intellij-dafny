package io.github.jsoizo.intellij.dafny.lsp

import junit.framework.TestCase

class DafnyServerArgumentsTest : TestCase() {
    fun testDefaultsLeaveEverythingButVerificationTimingToTheServer() {
        assertEquals(listOf("server", "--verify-on", "Save"), serverArguments(DafnySettingsState()))
    }

    fun testEverySettingBecomesAnArgument() {
        val settings = DafnySettingsState(
            verifyOn = DafnyVerifyOn.NEVER,
            cores = 2,
            verificationTimeLimit = 0,
            extraArguments = "--log-location \"/tmp/dafny logs\" --notify-line-verification-status",
        )

        assertEquals(
            listOf(
                "server",
                "--verify-on", "Never",
                "--cores", "2",
                "--verification-time-limit", "0",
                "--log-location", "/tmp/dafny logs",
                "--notify-line-verification-status",
            ),
            serverArguments(settings),
        )
    }

    fun testVerifyOnChange() {
        assertEquals(
            listOf("server", "--verify-on", "Change"),
            serverArguments(DafnySettingsState(verifyOn = DafnyVerifyOn.CHANGE)),
        )
    }
}
