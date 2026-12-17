package io.github.jsoizo.intellij.dafny.lsp

import junit.framework.TestCase

class DafnyServerArgumentsTest : TestCase() {
    fun testDefaultsLeaveEverythingButVerificationTimingAndGhostsToTheServer() {
        assertEquals(listOf("server", "--verify-on", "Save", "--notify-ghostness"), serverArguments(DafnySettingsState()))
    }

    fun testGhostNotificationsAreRequestedOnlyWhileGhostHighlightingIsOn() {
        assertEquals(listOf("server", "--verify-on", "Save"), serverArguments(DafnySettingsState(ghostHighlighting = false)))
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
                "--notify-ghostness",
                "--log-location", "/tmp/dafny logs",
                "--notify-line-verification-status",
            ),
            serverArguments(settings),
        )
    }

    fun testVerifyOnChange() {
        assertEquals(
            listOf("server", "--verify-on", "Change", "--notify-ghostness"),
            serverArguments(DafnySettingsState(verifyOn = DafnyVerifyOn.CHANGE)),
        )
    }
}
