package com.jsoizo.intellij.dafny.run

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.psi.PsiFile

class DafnyProjectConfigurationProducerTest : DafnyRunTestCase() {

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
            assertFalse(path, ConfigurationContext(file).configurationsFromContext.orEmpty().any { it.configuration is DafnyRunConfiguration })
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

        val produced = context.configurationsFromContext.orEmpty()
            .mapNotNull { it.configuration as? DafnyRunConfiguration }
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

        val testConfigurations = context.configurationsFromContext.orEmpty()
            .mapNotNull { it.configuration as? DafnyRunConfiguration }
            .filter { it.operation == DafnyOperation.TEST }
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
    }

    private fun projectConfigurations(file: PsiFile): Map<DafnyOperation, DafnyRunConfiguration> =
        ConfigurationContext(file).configurationsFromContext.orEmpty()
            .mapNotNull { it.configuration as? DafnyRunConfiguration }
            .filter { it.filePath.endsWith(DAFNY_PROJECT_FILE_NAME) }
            .associateBy { it.operation }
}
