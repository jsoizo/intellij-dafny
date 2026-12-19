package com.jsoizo.intellij.dafny.run

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.actions.LazyRunConfigurationProducer
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.jsoizo.intellij.dafny.psi.DafnyFile

internal sealed class DafnyConfigurationProducer(
    private val operation: DafnyOperation,
) : LazyRunConfigurationProducer<DafnyRunConfiguration>(), DumbAware {
    override fun getConfigurationFactory() = ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java)

    override fun setupConfigurationFromContext(
        configuration: DafnyRunConfiguration,
        context: ConfigurationContext,
        sourceElement: Ref<PsiElement>,
    ): Boolean {
        val file = target(context) ?: return false
        configuration.filePath = file.virtualFile.path
        configuration.operation = operation
        if (operation == DafnyOperation.TEST) configuration.testMethod = ""
        configuration.setGeneratedName()
        sourceElement.set(file)
        return true
    }

    override fun isConfigurationFromContext(configuration: DafnyRunConfiguration, context: ConfigurationContext): Boolean {
        val file = target(context) ?: return false
        return configuration.resolvedOperation() == operation &&
            configuration.filePath == file.virtualFile.path &&
            (operation != DafnyOperation.TEST || configuration.testMethod.isBlank())
    }

    private fun target(context: ConfigurationContext): PsiFile? =
        context.psiLocation?.containingFile?.takeIf(::accepts)

    protected abstract fun accepts(file: PsiFile): Boolean
}

internal class DafnyRunConfigurationProducer : DafnyConfigurationProducer(DafnyOperation.RUN) {
    override fun accepts(file: PsiFile) = file is DafnyFile && file.virtualFile?.isInLocalFileSystem == true
}

internal class DafnyFileTestConfigurationProducer : DafnyConfigurationProducer(DafnyOperation.TEST) {
    override fun accepts(file: PsiFile) =
        file is DafnyFile && file.virtualFile?.isInLocalFileSystem == true && file.dafnyTests().isNotEmpty()
}

internal sealed class DafnyProjectConfigurationProducer(operation: DafnyOperation) : DafnyConfigurationProducer(operation) {
    override fun accepts(file: PsiFile) = file.virtualFile?.isDafnyProjectFile() == true
}

internal class DafnyProjectVerifyConfigurationProducer : DafnyProjectConfigurationProducer(DafnyOperation.VERIFY)

internal class DafnyProjectBuildConfigurationProducer : DafnyProjectConfigurationProducer(DafnyOperation.BUILD)

internal class DafnyProjectRunConfigurationProducer : DafnyProjectConfigurationProducer(DafnyOperation.RUN)

internal class DafnyProjectTestConfigurationProducer : DafnyProjectConfigurationProducer(DafnyOperation.TEST)
