package com.jsoizo.intellij.dafny.run

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.runners.ProgramRunner
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.lsp.DafnySettings
import java.nio.file.Files
import java.nio.file.Path

class DafnyRunProcessCountTest : BasePlatformTestCase() {
    private val directories = mutableListOf<Path>()

    override fun tearDown() {
        try {
            directories.forEach { it.toFile().deleteRecursively() }
        } finally {
            super.tearDown()
        }
    }

    fun testConfigurationCreationAndProducerMatchingStartNoSelectedDafnyProcess() {
        val directory = tempDirectory("dafny-process-count-config")
        val log = directory.resolve("invocations.log")
        DafnySettings.getInstance(project).update { it.copy(executablePath = fakeDafny(directory, log).toString()) }

        val configFile = psiFile(write(directory.resolve("project/${DAFNY_PROJECT_FILE_NAME}"), "includes = [\"*.dfy\"]\n"))
        val sourceFile = psiFile(write(directory.resolve("Hello World.dfy"), "method Main() {}"))
        val projectContext = ConfigurationContext(configFile)
        val projectConfigurations = projectContext.configurationsFromContext.orEmpty()
            .mapNotNull { it.configuration as? DafnyRunConfiguration }
        assertEquals(4, projectConfigurations.size)
        val sourceContext = ConfigurationContext(sourceFile)
        val sourceConfigurations = sourceContext.configurationsFromContext.orEmpty()
            .mapNotNull { it.configuration as? DafnyRunConfiguration }
        assertEquals(1, sourceConfigurations.size)

        val projectProducers = listOf(
            DafnyOperation.VERIFY to DafnyProjectVerifyConfigurationProducer(),
            DafnyOperation.BUILD to DafnyProjectBuildConfigurationProducer(),
            DafnyOperation.RUN to DafnyProjectRunConfigurationProducer(),
            DafnyOperation.TEST to DafnyProjectTestConfigurationProducer(),
        )
        for (configuration in projectConfigurations) {
            configuration.checkConfiguration()
            configuration.commandLine()
            for ((operation, producer) in projectProducers) {
                assertEquals(
                    operation == configuration.operation,
                    producer.isConfigurationFromContext(configuration, projectContext),
                )
            }
        }
        val sourceProducer = DafnyRunConfigurationProducer()
        for (configuration in sourceConfigurations) {
            configuration.checkConfiguration()
            configuration.commandLine()
            assertTrue(sourceProducer.isConfigurationFromContext(configuration, sourceContext))
        }

        assertTrue("Selected Dafny processes were started: ${selectedCalls(log)}", selectedCalls(log).isEmpty())
    }

    fun testEachExecutionStartsExactlyOneSelectedDafnyProcess() {
        val directory = tempDirectory("dafny-process-count-run")
        val log = directory.resolve("invocations.log")
        val source = write(directory.resolve("Hello World.dfy"), "method Main() {}")
        val projectFile = write(directory.resolve(DAFNY_PROJECT_FILE_NAME), "includes = [\"*.dfy\"]\n")
        DafnySettings.getInstance(project).update { it.copy(executablePath = fakeDafny(directory, log).toString()) }

        val executions = listOf(
            DafnyOperation.RUN to source,
            DafnyOperation.TEST to source,
            DafnyOperation.VERIFY to projectFile,
            DafnyOperation.BUILD to projectFile,
            DafnyOperation.RUN to projectFile,
            DafnyOperation.TEST to projectFile,
        )
        var previousCallCount = 0
        for ((operation, target) in executions) {
            val config = configuration().apply {
                filePath = target.toString()
                this.operation = operation
            }
            config.checkConfiguration()

            execute(config)

            val selectedCalls = selectedCalls(log)
            val newCalls = selectedCalls.drop(previousCallCount)
            assertEquals("$operation on $target: $newCalls", 1, newCalls.size)
            assertEquals(
                listOf(operation.id, "--use-basename-for-filename=false", target.toString()),
                newCalls.single(),
            )
            previousCallCount = selectedCalls.size
        }
    }

    private fun execute(config: DafnyRunConfiguration) {
        val executor = DefaultRunExecutor.getRunExecutorInstance()
        val environment = ExecutionEnvironmentBuilder.create(executor, config).build()
        val runner = requireNotNull(ProgramRunner.getRunner(DefaultRunExecutor.EXECUTOR_ID, config))
        val state = config.getState(executor, environment)
        val result = state.execute(executor, runner)
        result.processHandler.startNotify()
        assertTrue("Dafny process did not finish", result.processHandler.waitFor(30_000))
        assertEquals(0, result.processHandler.exitCode ?: -1)
    }

    private fun configuration(): DafnyRunConfiguration =
        ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java).createTemplateConfiguration(project)

    private fun fakeDafny(directory: Path, log: Path): Path {
        val script = directory.resolve("fake-dafny")
        val quotedLog = "'" + log.toString().replace("'", "'\\''") + "'"
        val body = "#!/bin/sh\n" +
            "{\n" +
            "  printf '%s' \"\$1\"\n" +
            "  shift\n" +
            "  for arg in \"\$@\"; do printf '\\t%s' \"\$arg\"; done\n" +
            "  printf '\\n'\n" +
            "} >> $quotedLog\n"
        Files.writeString(script, body)
        script.toFile().setExecutable(true)
        assertTrue(Files.isExecutable(script))
        return script
    }

    private fun selectedCalls(log: Path): List<List<String>> =
        calls(log).filter { it.firstOrNull() in DafnyOperation.entries.map { operation -> operation.id } }

    private fun calls(log: Path): List<List<String>> =
        if (!Files.exists(log)) emptyList()
        else Files.readAllLines(log).filter { it.isNotEmpty() }.map { it.split('\t') }

    private fun psiFile(path: Path): PsiFile {
        val virtualFile = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path))
        return requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))
    }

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
