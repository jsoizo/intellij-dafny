package com.jsoizo.intellij.dafny.run

import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.impl.ConsoleViewImpl
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.runners.ProgramRunner
import com.intellij.execution.util.ExecUtil
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.lsp.DafnySettings
import com.jsoizo.intellij.dafny.lsp.testDafny
import java.nio.file.Files
import java.nio.file.Path

class DafnyProjectCommandIntegrationTest : BasePlatformTestCase() {
    private val directories = mutableListOf<Path>()

    override fun setUp() {
        super.setUp()
        DafnySettings.getInstance(project).update { it.copy(executablePath = testDafny.toString()) }
    }

    override fun tearDown() {
        try {
            directories.forEach { it.toFile().deleteRecursively() }
        } finally {
            super.tearDown()
        }
    }

    fun testVerifyProjectUsesIncludesOptionsAndExcludes() {
        val directory = tempProject("dafny-project-success")
        writeConfig(directory)
        write(directory.resolve("src/Excluded.dfy"), "method ExcludedFailure() {\n  assert false;\n}\n")
        write(
            directory.resolve("src/Library.dfy"),
            """
                function method Value(): int {
                  42
                }

                method LibraryCheck() {
                  assert Value() == 42;
                }
            """.trimIndent() + "\n",
        )
        write(
            directory.resolve("src/Main.dfy"),
            """
                method IncludedSuccess() {
                  var x := Value();
                  assert x == 42;
                }
            """.trimIndent() + "\n",
        )

        val config = verifyConfiguration(directory)
        config.checkConfiguration()
        val output = ExecUtil.execAndGetOutput(config.commandLine(), 120_000)
        val text = output.stdout + output.stderr

        assertEquals(text, 0, output.exitCode)
        assertTrue(text, text.contains("2 verified, 0 errors"))
        assertFalse(text, text.contains("Excluded"))
    }

    fun testVerifyConsoleLinksErrorAndRelatedLocation() {
        val directory = tempProject("dafny-project-failure")
        writeConfig(directory)
        write(directory.resolve("src/Excluded.dfy"), "method ExcludedFailure() {\n  assert false;\n}\n")
        write(
            directory.resolve("src/Related.dfy"),
            """
                method PostconditionFailure()
                ${'\t'}ensures false
                {
                }
            """.trimIndent() + "\n",
        )

        val config = verifyConfiguration(directory).apply {
            dafnyOptions = "--use-basename-for-filename=true"
        }
        val source = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory.resolve("src/Related.dfy")))
        val editorManager = FileEditorManager.getInstance(project)
        assertFalse(editorManager.isFileOpen(source))
        val executor = DefaultRunExecutor.getRunExecutorInstance()
        val environment = ExecutionEnvironmentBuilder.create(executor, config).build()
        val runner = requireNotNull(ProgramRunner.getRunner(executor.id, config))
        val execution = config.getState(executor, environment).execute(executor, runner)
        val console = assertInstanceOf(execution.executionConsole, ConsoleViewImpl::class.java)
        try {
            console.component
            execution.processHandler.startNotify()
            assertTrue("Dafny process did not finish", execution.processHandler.waitFor(30_000))
            assertEquals(4, execution.processHandler.exitCode)
            console.flushDeferredText()
            console.waitAllRequests()
            val text = console.text
            assertFalse(text, text.contains("Excluded"))
            val hyperlinks = requireNotNull(console.getHyperlinks())
            hyperlinks.waitForPendingFilters(5_000)

            val diagnosticStart = text.indexOf("src/Related.dfy(3,0): Error:")
            val relatedStart = text.indexOf("src/Related.dfy(2,9): Related location:")
            assertTrue(text, diagnosticStart >= 0)
            assertTrue(text, relatedStart >= 0)
            val errorLink = requireNotNull(hyperlinks.getHyperlinkAt(diagnosticStart))
            val relatedLink = requireNotNull(hyperlinks.getHyperlinkAt(relatedStart))

            errorLink.navigate(project)
            assertTrue(editorManager.isFileOpen(source))
            assertDescriptorOpensAt(descriptorFrom(errorLink), source, 2, 0)
            relatedLink.navigate(project)
            val editor = requireNotNull(editorManager.selectedTextEditor)
            assertDescriptorOpensAt(descriptorFrom(relatedLink), source, 1, 9)
            val offset = editor.caretModel.offset
            assertEquals("false", editor.document.text.substring(offset, offset + 5))
        } finally {
            editorManager.closeFile(source)
            console.dispose()
        }
    }

    private fun writeConfig(directory: Path) {
        write(
            directory.resolve(DAFNY_PROJECT_FILE_NAME),
            """
                includes = ["src/**/*.dfy"]
                excludes = ["src/Excluded.dfy"]

                [options]
                function-syntax = "3"
            """.trimIndent() + "\n",
        )
    }

    private fun verifyConfiguration(directory: Path): DafnyRunConfiguration =
        ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java)
            .createTemplateConfiguration(project)
            .apply {
                filePath = directory.resolve(DAFNY_PROJECT_FILE_NAME).toString()
                operation = DafnyOperation.VERIFY
            }

    private fun tempProject(prefix: String): Path =
        Files.createTempDirectory(prefix).toRealPath().also {
            VfsRootAccess.allowRootAccess(testRootDisposable, it.toString())
            directories.add(it)
        }

    private fun write(path: Path, content: String): Path {
        Files.createDirectories(path.parent)
        return Files.writeString(path, content)
    }
}
