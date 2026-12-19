package com.jsoizo.intellij.dafny.run

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.actions.LazyRunConfigurationProducer
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile

internal abstract class DafnyProjectConfigurationProducer(
    private val operation: DafnyOperation,
) : LazyRunConfigurationProducer<DafnyRunConfiguration>(), DumbAware {
    override fun getConfigurationFactory() = ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java)

    override fun setupConfigurationFromContext(
        configuration: DafnyRunConfiguration,
        context: ConfigurationContext,
        sourceElement: Ref<PsiElement>,
    ): Boolean {
        val file = projectFile(context) ?: return false
        configuration.filePath = file.virtualFile.path
        configuration.operation = operation
        if (operation == DafnyOperation.TEST) configuration.testMethod = ""
        configuration.setGeneratedName()
        sourceElement.set(file)
        return true
    }

    override fun isConfigurationFromContext(configuration: DafnyRunConfiguration, context: ConfigurationContext): Boolean {
        val file = projectFile(context) ?: return false
        return configuration.resolvedOperation() == operation &&
            configuration.filePath == file.virtualFile.path &&
            (operation != DafnyOperation.TEST || configuration.testMethod.isBlank())
    }

    private fun projectFile(context: ConfigurationContext): PsiFile? =
        context.psiLocation?.containingFile?.takeIf { it.virtualFile?.isDafnyProjectFile() == true }
}

internal class DafnyProjectVerifyConfigurationProducer : DafnyProjectConfigurationProducer(DafnyOperation.VERIFY)

internal class DafnyProjectBuildConfigurationProducer : DafnyProjectConfigurationProducer(DafnyOperation.BUILD)

internal class DafnyProjectRunConfigurationProducer : DafnyProjectConfigurationProducer(DafnyOperation.RUN)

internal class DafnyProjectTestConfigurationProducer : DafnyProjectConfigurationProducer(DafnyOperation.TEST)
