package com.jsoizo.intellij.dafny.run

import com.intellij.execution.ExecutionException
import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.lsp.DafnySettings
import com.jsoizo.intellij.dafny.lsp.testDafny
import org.junit.Assert.assertThrows
import java.nio.file.Files
import java.nio.file.Path

class DafnyProjectConfigurationProducerTest : BasePlatformTestCase() {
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

    fun testProjectConfigContextProducesVerifyBuildRunAndTestConfigurations() {
        val directory = tempDirectory("dafny-project-producer")
        val configFile = psiFile(write(directory.resolve("project/${DAFNY_PROJECT_FILE_NAME}"), "includes = [\"*.dfy\"]\n"))

        val configurations = projectConfigurations(configFile)

        assertEquals(
            setOf(DafnyOperation.VERIFY, DafnyOperation.BUILD, DafnyOperation.RUN, DafnyOperation.TEST),
            configurations.keys,
        )
        for ((operation, configuration) in configurations) {
            assertEquals(configFile.virtualFile.path, configuration.filePath)
            assertEquals(operation, configuration.operation)
            assertEquals("${operation.label} project", configuration.name)
            configuration.checkConfiguration()
        }
    }

    fun testOtherTomlAndPlainTextDoNotProduceDafnyConfigurations() {
        val directory = tempDirectory("dafny-other-files")
        val paths = listOf("other.toml", "project/dfyconfig.toml.bak", "project/README.txt")
        for (path in paths) {
            val file = psiFile(write(directory.resolve(path), "method Main() {}"))
            assertTrue(path, projectConfigurations(file).isEmpty())
            assertFalse(path, ConfigurationContext(file).configurationsFromContext.orEmpty().any { it.configuration is DafnyRunConfiguration })
        }
    }

    fun testProjectProducersMatchOnlyTheirOperation() {
        val directory = tempDirectory("dafny-project-matching")
        val configFile = psiFile(write(directory.resolve("project/${DAFNY_PROJECT_FILE_NAME}"), "includes = [\"*.dfy\"]\n"))
        val context = ConfigurationContext(configFile)
        val configurations = projectConfigurations(configFile)
        val producers = listOf(
            DafnyOperation.VERIFY to DafnyProjectVerifyConfigurationProducer(),
            DafnyOperation.BUILD to DafnyProjectBuildConfigurationProducer(),
            DafnyOperation.RUN to DafnyProjectRunConfigurationProducer(),
            DafnyOperation.TEST to DafnyProjectTestConfigurationProducer(),
        )

        for ((producerOperation, producer) in producers) {
            for ((configurationOperation, configuration) in configurations) {
                assertEquals(
                    "$producerOperation producer with $configurationOperation configuration",
                    producerOperation == configurationOperation,
                    producer.isConfigurationFromContext(configuration, context),
                )
            }
        }
    }

    fun testProjectTestActionDoesNotReuseSingleMethodConfiguration() {
        val directory = tempDirectory("dafny-project-tests")
        val file = psiFile(write(directory.resolve(DAFNY_PROJECT_FILE_NAME), ""))
        val single = projectConfigurations(file).getValue(DafnyOperation.TEST)
        single.testMethod = "A.T"

        assertFalse(DafnyProjectTestConfigurationProducer().isConfigurationFromContext(single, ConfigurationContext(file)))
    }

    fun testSourceFileProducerOnlyProducesAndMatchesRun() {
        val directory = tempDirectory("dafny-source-producer")
        val source = psiFile(write(directory.resolve("Hello World.dfy"), "method Main() {}"))
        val context = ConfigurationContext(source)

        val produced = ConfigurationContext(source).configurationsFromContext.orEmpty()
            .mapNotNull { it.configuration as? DafnyRunConfiguration }
        assertEquals(1, produced.size)
        val run = produced.single()
        assertEquals(DafnyOperation.RUN, run.operation)
        assertEquals("Hello World", run.name)

        val sourceProducer = DafnyRunConfigurationProducer()
        assertTrue(sourceProducer.isConfigurationFromContext(run, context))
        for (operation in listOf(DafnyOperation.VERIFY, DafnyOperation.BUILD)) {
            val nonRun = configuration().apply {
                filePath = source.virtualFile.path
                this.operation = operation
            }
            assertFalse("$operation source configuration matched Run context", sourceProducer.isConfigurationFromContext(nonRun, context))
        }
        assertFalse(DafnyProjectVerifyConfigurationProducer().isConfigurationFromContext(run, context))
        assertFalse(DafnyProjectBuildConfigurationProducer().isConfigurationFromContext(run, context))
        assertFalse(DafnyProjectRunConfigurationProducer().isConfigurationFromContext(run, context))
        assertFalse(DafnyProjectTestConfigurationProducer().isConfigurationFromContext(run, context))
        assertFalse(DafnyFileTestConfigurationProducer().isConfigurationFromContext(run, context))
    }

    fun testSourceFileTestProducerOnlyProducesAndMatchesAllTestsForFilesWithTests() {
        val directory = tempDirectory("dafny-source-test-producer")
        val source = psiFile(write(directory.resolve("Hello World.dfy"), "method {:test} TestHello() {}\n"))
        val context = ConfigurationContext(source)

        val testConfigurations = ConfigurationContext(source).configurationsFromContext.orEmpty()
            .mapNotNull { it.configuration as? DafnyRunConfiguration }
            .filter { it.operation == DafnyOperation.TEST }
        assertEquals(1, testConfigurations.size)
        val test = testConfigurations.single()
        assertEquals(source.virtualFile.path, test.filePath)
        assertEquals("", test.testMethod)
        assertEquals("Test Hello World", test.name)
        test.checkConfiguration()

        val producer = DafnyFileTestConfigurationProducer()
        assertTrue(producer.isConfigurationFromContext(test, context))
        assertFalse(
            producer.isConfigurationFromContext(
                configuration().apply {
                    filePath = source.virtualFile.path
                    operation = DafnyOperation.TEST
                    testMethod = "TestHello"
                },
                context,
            ),
        )
        assertFalse(
            producer.isConfigurationFromContext(
                configuration().apply {
                    filePath = source.virtualFile.path
                    operation = DafnyOperation.RUN
                },
                context,
            ),
        )

        val plain = psiFile(write(directory.resolve("Plain.dfy"), "method Main() {}\n"))
        val plainContext = ConfigurationContext(plain)
        assertFalse(producer.isConfigurationFromContext(test, plainContext))
        assertTrue(
            ConfigurationContext(plain).configurationsFromContext.orEmpty()
                .none { (it.configuration as? DafnyRunConfiguration)?.operation == DafnyOperation.TEST },
        )
    }

    fun testNonProjectTomlIsRejectedByValidation() {
        val directory = tempDirectory("dafny-other-toml")
        val toml = psiFile(write(directory.resolve("other.toml"), "[options]\n"))
        val config = configuration().apply {
            filePath = toml.virtualFile.path
            operation = DafnyOperation.VERIFY
        }

        assertThrows(RuntimeConfigurationError::class.java) { config.checkConfiguration() }
        assertThrows(ExecutionException::class.java) { config.commandLine() }
    }

    private fun projectConfigurations(file: PsiFile): Map<DafnyOperation, DafnyRunConfiguration> =
        ConfigurationContext(file).configurationsFromContext.orEmpty()
            .mapNotNull { it.configuration as? DafnyRunConfiguration }
            .filter { it.filePath.endsWith(DAFNY_PROJECT_FILE_NAME) }
            .associateBy { it.operation }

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

    private fun psiFile(path: Path): PsiFile {
        val virtualFile = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path))
        return requireNotNull(PsiManager.getInstance(project).findFile(virtualFile))
    }
}
