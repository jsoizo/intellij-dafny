package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.execution.ExecutionException
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.junit.Assert

class DafnyLspClientDescriptorTest : BasePlatformTestCase() {
    override fun runInDispatchThread(): Boolean = false

    override fun tearDown() {
        try {
            DafnySettings.getInstance(project).loadState(DafnySettingsState())
        } finally {
            super.tearDown()
        }
    }

    fun testServerHandlesDafnySourcesAndProjectFiles() {
        val descriptor = DafnyLspClientDescriptor(project)

        assertTrue(descriptor.isSupportedFile(LightVirtualFile("a.dfy")))
        assertTrue(descriptor.isSupportedFile(LightVirtualFile("dfyconfig.toml")))
        assertFalse(descriptor.isSupportedFile(LightVirtualFile("Cargo.toml")))
        assertFalse(descriptor.isSupportedFile(LightVirtualFile("a.txt")))
    }

    fun testDafnySourcesUseTheDafnyLanguageId() {
        assertEquals("dafny", DafnyLspClientDescriptor(project).getLanguageId(LightVirtualFile("a.dfy")))
    }

    fun testCommandLineRunsTheResolvedDafnyWithTheSettings() {
        val settings = DafnySettingsState(executablePath = testDafny.toString(), verifyOn = DafnyVerifyOn.CHANGE, cores = 3)
        DafnySettings.getInstance(project).loadState(settings)

        val commandLine = DafnyLspClientDescriptor(project).createCommandLine()

        assertEquals(testDafny.toString(), commandLine.exePath)
        assertEquals(serverArguments(settings), commandLine.parametersList.list)
    }

    fun testMissingDafnyStopsTheStartWithTheReason() {
        DafnySettings.getInstance(project).loadState(DafnySettingsState(executablePath = "/missing/dafny"))

        val error = Assert.assertThrows(ExecutionException::class.java) { DafnyLspClientDescriptor(project).createCommandLine() }

        assertTrue(error.message, error.message!!.startsWith("Dafny at /missing/dafny cannot be used"))
        assertTrue(error.message, error.message!!.contains("Settings | Languages & Frameworks | Dafny"))
    }
}
