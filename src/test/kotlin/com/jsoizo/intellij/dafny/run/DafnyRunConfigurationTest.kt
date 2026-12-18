package com.jsoizo.intellij.dafny.run

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.runners.ProgramRunner
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.lsp.DafnySettings
import com.jsoizo.intellij.dafny.lsp.testDafny
import java.nio.file.Files

class DafnyRunConfigurationTest : BasePlatformTestCase() {
    fun testRunFromEditorUsesConfiguredExecutableAndSourceDirectory() {
        val directory = Files.createTempDirectory("dafny-run").toRealPath()
        VfsRootAccess.allowRootAccess(testRootDisposable, directory.toString())
        try {
            val source = Files.writeString(directory.resolve("Hello World.dfy"), "method Main() {}")
            val virtualFile = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(source))
            val file = requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))
            DafnySettings.getInstance(project).update { it.copy(executablePath = testDafny.toString()) }

            val config = assertInstanceOf(ConfigurationContext(file).configuration?.configuration, DafnyRunConfiguration::class.java)
            config.dafnyOptions = "--target java"
            config.checkConfiguration()

            val command = config.commandLine()
            assertEquals("Hello World", config.name)
            assertEquals(testDafny.toString(), command.exePath)
            assertEquals(listOf("run", "--target", "java", source.toString()), command.parametersList.list)
            assertEquals(directory, command.workingDirectory)
            assertNotNull(ProgramRunner.getRunner(DefaultRunExecutor.EXECUTOR_ID, config))
        } finally {
            FileUtil.delete(directory.toFile())
        }
    }

    fun testTextFilesDoNotProduceDafnyConfigurations() {
        val file = myFixture.addFileToProject("README.txt", "method Main() {}")

        assertFalse(ConfigurationContext(file).configurationsFromContext.orEmpty().any { it.configuration is DafnyRunConfiguration })
    }
}
