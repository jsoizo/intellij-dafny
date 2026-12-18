package com.jsoizo.intellij.dafny.run

import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.util.ExecUtil
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.lsp.DafnySettings
import com.jsoizo.intellij.dafny.lsp.testDafny
import java.nio.file.Files
import java.nio.file.Path

class DafnyProjectCommandIntegrationTest : BasePlatformTestCase() {
    private val directories = mutableListOf<Path>()

    override fun runInDispatchThread(): Boolean = false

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

    fun testVerifyFailureReportsDirectoryDiagnosticsAndExitCode4() {
        val directory = tempProject("dafny-project-failure")
        writeConfig(directory)
        write(directory.resolve("src/Excluded.dfy"), "method ExcludedFailure() {\n  assert false;\n}\n")
        write(
            directory.resolve("src/Related.dfy"),
            """
                method PostconditionFailure()
                  ensures false
                {
                }
            """.trimIndent() + "\n",
        )

        val config = verifyConfiguration(directory)
        config.checkConfiguration()
        val output = ExecUtil.execAndGetOutput(config.commandLine(), 120_000)
        val text = output.stdout + output.stderr

        assertEquals(text, 4, output.exitCode)
        assertTrue(text, Regex("""src/Related\.dfy\(\d+,\d+\): Error:""").containsMatchIn(text))
        assertFalse(text, text.contains("Excluded"))
    }

    private fun writeConfig(directory: Path) {
        write(
            directory.resolve(DafnyTarget.PROJECT_FILE_NAME),
            """
                includes = ["src/**/*.dfy"]
                excludes = ["src/Excluded.dfy"]

                [options]
                function-syntax = "3"
                use-basename-for-filename = true
            """.trimIndent() + "\n",
        )
    }

    private fun verifyConfiguration(directory: Path): DafnyRunConfiguration =
        ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java)
            .createTemplateConfiguration(project)
            .apply {
                filePath = directory.resolve(DafnyTarget.PROJECT_FILE_NAME).toString()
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
