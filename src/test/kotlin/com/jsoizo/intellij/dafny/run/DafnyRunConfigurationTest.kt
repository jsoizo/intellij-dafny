package com.jsoizo.intellij.dafny.run

import com.intellij.execution.ExecutionException
import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.runners.ProgramRunner
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.lsp.DafnySettings
import com.jsoizo.intellij.dafny.lsp.testDafny
import org.junit.Assert.assertThrows
import java.nio.file.Files
import java.nio.file.Path

class DafnyRunConfigurationTest : BasePlatformTestCase() {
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

    fun testRunFromEditorUsesConfiguredExecutableAndSourceDirectory() {
        val directory = tempDirectory("dafny-run")
        val source = write(directory.resolve("Hello World.dfy"), "method Main() {}")
        val virtualFile = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(source))
        val file = requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))

        val config = assertInstanceOf(ConfigurationContext(file).configuration?.configuration, DafnyRunConfiguration::class.java)
        config.dafnyOptions = "--target java"
        config.checkConfiguration()

        val command = config.commandLine()
        assertEquals("Hello World", config.name)
        assertEquals(DafnyOperation.RUN, config.operation)
        assertEquals(testDafny.toString(), command.exePath)
        assertEquals(listOf("run", "--target", "java", "--use-basename-for-filename=false", source.toString()), command.parametersList.list)
        assertEquals(directory, command.workingDirectory)
        assertNotNull(ProgramRunner.getRunner(DefaultRunExecutor.EXECUTOR_ID, config))
    }

    fun testTextFilesDoNotProduceDafnyConfigurations() {
        val file = myFixture.addFileToProject("README.txt", "method Main() {}")

        assertFalse(ConfigurationContext(file).configurationsFromContext.orEmpty().any { it.configuration is DafnyRunConfiguration })
    }

    fun testMissingOperationDefaultsToRunAndKeepsPersistedFilePath() {
        val directory = tempDirectory("dafny-compat")
        val source = write(directory.resolve("Hello World.dfy"), "method Main() {}")
        val config = configuration()
        config.loadState(DafnyRunOptions().apply {
            filePath = source.toString()
            dafnyOptions = "--target java"
        })

        config.checkConfiguration()
        config.setGeneratedName()
        val command = config.commandLine()

        assertEquals(DafnyOperation.RUN, config.operation)
        assertEquals("Hello World", config.name)
        assertEquals(listOf("run", "--target", "java", "--use-basename-for-filename=false", source.toString()), command.parametersList.list)
        assertEquals(directory, command.workingDirectory)
    }

    fun testEveryOperationBuildsTheDocumentedCommandLineForSourceAndProjectTargets() {
        val directory = tempDirectory("dafny-commands")
        val source = write(directory.resolve("Main.dfy"), "method Main() {}")
        val project = write(directory.resolve(DAFNY_PROJECT_FILE_NAME), "includes = [\"Main.dfy\"]\n")

        for (targetPath in listOf(source, project)) {
            for (selectedOperation in DafnyOperation.entries) {
                val config = configuration().apply {
                    filePath = targetPath.toString()
                    operation = selectedOperation
                    dafnyOptions = "--target py"
                }

                config.checkConfiguration()
                val command = config.commandLine()

                assertEquals(selectedOperation, config.operation)
                assertEquals(testDafny.toString(), command.exePath)
                assertEquals(
                    listOf(selectedOperation.id, "--target", "py", "--use-basename-for-filename=false", targetPath.toString()),
                    command.parametersList.list,
                )
                assertEquals(directory, command.workingDirectory)
            }
        }
    }

    fun testTestMethodPatternIsAnchoredAndEscapesRegexMetacharacters() {
        assertEquals("^A\\.Inner\\.T'\\?\$", dafnyTestMethodPattern("A.Inner.T'?"))
        assertEquals("^Top\$", dafnyTestMethodPattern("Top"))
        assertEquals("^A\\.B_C\$", dafnyTestMethodPattern("A.B_C"))
        assertEquals(
            "^a\\+b\\*\\(c\\)\\[d\\]\\{e\\}\\|f\\^g\\\$h\\\\i\$",
            dafnyTestMethodPattern("a+b*(c)[d]{e}|f^g\$h\\i"),
        )
    }

    fun testTestMethodFiltersDafnyTestCommandForSourceAndProjectTargets() {
        val directory = tempDirectory("dafny-test-command")
        val source = write(directory.resolve("Main.dfy"), "method {:test} T() {}")
        val project = write(directory.resolve(DAFNY_PROJECT_FILE_NAME), "includes = [\"Main.dfy\"]\n")

        for (targetPath in listOf(source, project)) {
            val config = configuration().apply {
                filePath = targetPath.toString()
                operation = DafnyOperation.TEST
                dafnyOptions = "--no-verify --target java"
                testMethod = "A.Inner.T'?"
            }

            config.checkConfiguration()
            val command = config.commandLine()

            assertEquals(testDafny.toString(), command.exePath)
            assertEquals(
                listOf(
                    "test",
                    "--no-verify",
                    "--target",
                    "java",
                    "--methods-to-test",
                    "^A\\.Inner\\.T'\\?\$",
                    "--use-basename-for-filename=false",
                    targetPath.toString(),
                ),
                command.parametersList.list,
            )
            assertEquals(directory, command.workingDirectory)
        }
    }

    fun testTestMethodIsIgnoredOutsideTestOperation() {
        val directory = tempDirectory("dafny-test-ignored")
        val source = write(directory.resolve("Main.dfy"), "method Main() {}")

        for (selectedOperation in listOf(DafnyOperation.VERIFY, DafnyOperation.BUILD, DafnyOperation.RUN)) {
            val config = configuration().apply {
                filePath = source.toString()
                operation = selectedOperation
                testMethod = "A.Inner.T"
            }

            config.checkConfiguration()
            assertEquals(
                listOf(selectedOperation.id, "--use-basename-for-filename=false", source.toString()),
                config.commandLine().parametersList.list,
            )
        }
    }

    fun testPersistedTestOperationWithoutTestMethodRunsAllTests() {
        val directory = tempDirectory("dafny-test-compat")
        val source = write(directory.resolve("Main.dfy"), "method {:test} T() {}")
        val config = configuration()
        config.loadState(DafnyRunOptions().apply {
            filePath = source.toString()
            operation = "test"
        })

        config.checkConfiguration()
        assertEquals(DafnyOperation.TEST, config.operation)
        assertEquals("", config.testMethod)
        config.setGeneratedName()
        assertEquals("Test Main", config.name)
        assertEquals(
            listOf("test", "--use-basename-for-filename=false", source.toString()),
            config.commandLine().parametersList.list,
        )

        config.testMethod = "   "
        config.setGeneratedName()
        assertEquals("Test Main", config.name)
        assertEquals(
            listOf("test", "--use-basename-for-filename=false", source.toString()),
            config.commandLine().parametersList.list,
        )
        assertEquals(directory, config.commandLine().workingDirectory)
    }

    fun testSuggestedNamesForTestOperation() {
        val directory = tempDirectory("dafny-test-names")
        val source = write(directory.resolve("Main.dfy"), "method {:test} T() {}")
        val project = write(directory.resolve("project/${DAFNY_PROJECT_FILE_NAME}"), "includes = [\"*.dfy\"]\n")

        val allTests = configuration().apply {
            filePath = source.toString()
            operation = DafnyOperation.TEST
        }
        assertEquals("Test Main", allTests.suggestedName())

        val selectedTest = configuration().apply {
            filePath = source.toString()
            operation = DafnyOperation.TEST
            testMethod = " A.Inner.T'? "
        }
        assertEquals("Test A.Inner.T'?", selectedTest.suggestedName())

        val projectTests = configuration().apply {
            filePath = project.toString()
            operation = DafnyOperation.TEST
            testMethod = "A.Inner.T'?"
        }
        assertEquals("Test project", projectTests.suggestedName())
    }

    fun testNewConfigurationDefaultsToRunWithNoTestMethod() {
        val config = configuration()

        assertEquals(DafnyOperation.RUN, config.operation)
        assertEquals("", config.testMethod)
        assertNull(config.suggestedName())
    }

    fun testSettingsEditorPreservesOperationFilePathOptionsAndTestMethod() {
        val directory = tempDirectory("dafny-test-editor")
        val source = write(directory.resolve("Tests.dfy"), "method {:test} T() {}")
        val original = configuration().apply {
            filePath = source.toString()
            operation = DafnyOperation.TEST
            dafnyOptions = "--target java"
            testMethod = " A.Inner.T'? "
        }

        val editor = original.getConfigurationEditor()
        editor.resetFrom(original)
        val copy = configuration()
        editor.applyTo(copy)

        assertEquals(source.toString(), copy.filePath)
        assertEquals(DafnyOperation.TEST, copy.operation)
        assertEquals("--target java", copy.dafnyOptions)
        assertEquals("A.Inner.T'?", copy.testMethod)
    }

    fun testUnknownPersistedOperationIsAConfigurationError() {
        val directory = tempDirectory("dafny-unknown-operation")
        val source = write(directory.resolve("Main.dfy"), "method Main() {}")
        val config = configuration()
        config.loadState(DafnyRunOptions().apply {
            filePath = source.toString()
            operation = "explode"
        })

        assertThrows(RuntimeConfigurationError::class.java) { config.checkConfiguration() }
        assertThrows(ExecutionException::class.java) { config.commandLine() }
    }

    fun testInvalidTargetsAreRejectedBeforeRunning() {
        val directory = tempDirectory("dafny-invalid-target")
        write(directory.resolve("Main.dfy"), "method Main() {}")
        write(directory.resolve("other.toml"), "")
        write(directory.resolve("notes.txt"), "")
        Files.createDirectory(directory.resolve("nested"))
        Files.createDirectory(directory.resolve(DAFNY_PROJECT_FILE_NAME))

        val invalidPaths = listOf(
            directory.resolve("missing.dfy").toString(),
            directory.resolve("nested").toString(),
            directory.resolve("other.toml").toString(),
            directory.resolve("notes.txt").toString(),
            directory.resolve(DAFNY_PROJECT_FILE_NAME).toString(),
            "relative/Main.dfy",
            "bad\u0000path",
        )

        for (invalidPath in invalidPaths) {
            val config = configuration().apply {
                filePath = invalidPath
                operation = DafnyOperation.VERIFY
            }
            assertThrows(invalidPath, RuntimeConfigurationError::class.java) { config.checkConfiguration() }
            assertThrows(invalidPath, ExecutionException::class.java) { config.commandLine() }
        }
    }

    private fun configuration(): DafnyRunConfiguration =
        ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java).createTemplateConfiguration(project)

    private fun tempDirectory(prefix: String): Path =
        Files.createTempDirectory(prefix).toRealPath().also {
            VfsRootAccess.allowRootAccess(testRootDisposable, it.toString())
            directories.add(it)
        }

    private fun write(path: Path, content: String): Path {
        Files.createDirectories(path.parent)
        return Files.writeString(path, content)
    }
}
