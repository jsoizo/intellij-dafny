package com.jsoizo.intellij.dafny.run

import com.intellij.execution.RunManager
import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.impl.ConsoleViewImpl
import com.intellij.execution.impl.EditorHyperlinkSupport
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.runners.ProgramRunner
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.lsp.DafnySettings
import com.jsoizo.intellij.dafny.lsp.testDafny
import java.nio.file.Files
import java.nio.file.Path

class DafnyTestCommandIntegrationTest : BasePlatformTestCase() {
    private val directories = mutableListOf<Path>()

    private val sameNameTests = """
        module A { method {:test} T() {} }
        module A.B { method {:test} T() { expect false; } }
    """.trimIndent()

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

    fun testGutterUsesTemplateOptionsAndRunsOnlyTheSelectedMethod() {
        val directory = tempDirectory("dafny-gutter")
        val source = write(directory.resolve("Tests.dfy"), sameNameTests)
        val file = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(source))
        val factory = ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java)
        val template = RunManager.getInstance(project).getConfigurationTemplate(factory).configuration as DafnyRunConfiguration
        val original = template.dafnyOptions
        try {
            template.dafnyOptions = "--no-verify --target java"
            val test = findDafnyTests(sameNameTests).single { it.qualifiedName == "A.T" }
            val config = gutterTestSettings(project, file, test).configuration as DafnyRunConfiguration
            assertEquals(template.dafnyOptions, config.dafnyOptions)
            assertResults(config, 0, "A.T: PASSED")
        } finally {
            template.dafnyOptions = original
        }
    }

    fun testFileAndProjectActionsRunExactlyTheIncludedTests() {
        val directory = tempDirectory("dafny-all-tests")
        val source = write(directory.resolve("src/Tests.dfy"), sameNameTests)
        write(directory.resolve("src/Other.dfy"), "method {:test} Other() {}")
        write(directory.resolve("src/Excluded.dfy"), "method {:test} Excluded() {}")
        write(directory.resolve("Outside.dfy"), "method {:test} Outside() {}")
        val config = write(directory.resolve(DAFNY_PROJECT_FILE_NAME), """
            includes = ["src/*.dfy"]
            excludes = ["src/Excluded.dfy"]
        """.trimIndent())

        assertResults(contextTestConfiguration(source), 3, "A.T: PASSED", "A.B.T: FAILED")
        assertResults(contextTestConfiguration(config), 3, "A.T: PASSED", "A.B.T: FAILED", "Other: PASSED")
    }

    private fun contextTestConfiguration(path: Path): DafnyRunConfiguration {
        val file = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path))
        val psi = requireNotNull(PsiManager.getInstance(project).findFile(file))
        return ConfigurationContext(psi).configurationsFromContext.orEmpty()
            .mapNotNull { it.configuration as? DafnyRunConfiguration }
            .single { it.operation == DafnyOperation.TEST }
            .apply { dafnyOptions = "--no-verify --target java" }
    }

    private fun assertResults(config: DafnyRunConfiguration, exitCode: Int, vararg expected: String) {
        val result = execute(config)
        try {
            assertEquals(result.text, exitCode, result.exitCode)
            val statuses = result.text.lines().filter { it.endsWith(": PASSED") || it.endsWith(": FAILED") }
            assertEquals(result.text, expected.sorted(), statuses.sorted())
        } finally {
            result.console.dispose()
        }
    }

    fun testSelectedFailingTestLinksFailureAndPassingTestRunsAlone() {
        val directory = tempDirectory("dafny-test-command")
        val sourceFile = write(
            directory.resolve("T.dfy"),
            """
                method {:test} Failing() {
                  expect false, "custom failure text";
                }

                method {:test} Passing() {
                  expect true;
                }
            """.trimIndent() + "\n",
        )
        val source = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(sourceFile))

        val failing = execute(testConfiguration(sourceFile, "Failing"))
        try {
            assertEquals(3, failing.exitCode)
            val text = failing.text
            assertTrue(text, text.contains("Failing: FAILED"))
            assertFalse(text, text.contains("Passing"))
            val failureStart = text.indexOf("T.dfy(2,2): custom failure text")
            assertTrue(text, failureStart >= 0)
            val failureLink = requireNotNull(failing.hyperlinks.getHyperlinkAt(failureStart))
            val haltedStart = text.indexOf("T.dfy(1,0): Test failures occurred")
            assertTrue(text, haltedStart >= 0)
            val haltedLink = requireNotNull(failing.hyperlinks.getHyperlinkAt(haltedStart))

            val editorManager = FileEditorManager.getInstance(project)
            assertFalse(editorManager.isFileOpen(source))
            failureLink.navigate(project)
            assertTrue(editorManager.isFileOpen(source))
            assertDescriptorOpensAt(descriptorFrom(failureLink), source, 1, 2)
            val editor = requireNotNull(editorManager.selectedTextEditor)
            val offset = editor.caretModel.offset
            assertEquals("expect", editor.document.text.substring(offset, offset + "expect".length))
            assertDescriptorOpensAt(descriptorFrom(haltedLink), source, 0, 0)
        } finally {
            FileEditorManager.getInstance(project).closeFile(source)
            failing.console.dispose()
        }

        val passing = execute(testConfiguration(sourceFile, "Passing"))
        try {
            assertEquals(0, passing.exitCode)
            assertTrue(passing.text, passing.text.contains("Passing: PASSED"))
            assertFalse(passing.text, passing.text.contains("Failing"))
        } finally {
            passing.console.dispose()
        }
    }

    private fun testConfiguration(source: Path, method: String): DafnyRunConfiguration =
        ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java)
            .createTemplateConfiguration(project)
            .apply {
                filePath = source.toString()
                operation = DafnyOperation.TEST
                dafnyOptions = "--no-verify --target java"
                testMethod = method
            }

    private fun execute(config: DafnyRunConfiguration): ExecutionResult {
        config.checkConfiguration()
        val executor = DefaultRunExecutor.getRunExecutorInstance()
        val environment = ExecutionEnvironmentBuilder.create(executor, config).build()
        val runner = requireNotNull(ProgramRunner.getRunner(executor.id, config))
        val execution = config.getState(executor, environment).execute(executor, runner)
        val console = assertInstanceOf(execution.executionConsole, ConsoleViewImpl::class.java)
        console.component
        execution.processHandler.startNotify()
        assertTrue("Dafny process did not finish", execution.processHandler.waitFor(60_000))
        val exitCode = execution.processHandler.exitCode ?: -1
        console.flushDeferredText()
        console.waitAllRequests()
        val hyperlinks = requireNotNull(console.getHyperlinks())
        hyperlinks.waitForPendingFilters(5_000)
        return ExecutionResult(console, exitCode, console.text, hyperlinks)
    }

    private data class ExecutionResult(
        val console: ConsoleViewImpl,
        val exitCode: Int,
        val text: String,
        val hyperlinks: EditorHyperlinkSupport,
    )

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
