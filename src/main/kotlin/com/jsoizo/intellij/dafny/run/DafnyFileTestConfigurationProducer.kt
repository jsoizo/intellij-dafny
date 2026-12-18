package com.jsoizo.intellij.dafny.run

import com.intellij.execution.actions.ConfigurationContext
import com.intellij.execution.actions.LazyRunConfigurationProducer
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.Ref
import com.intellij.psi.PsiElement
import com.jsoizo.intellij.dafny.psi.DafnyFile

internal class DafnyFileTestConfigurationProducer : LazyRunConfigurationProducer<DafnyRunConfiguration>(), DumbAware {
    override fun getConfigurationFactory() = ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java)

    override fun setupConfigurationFromContext(
        configuration: DafnyRunConfiguration,
        context: ConfigurationContext,
        sourceElement: Ref<PsiElement>,
    ): Boolean {
        val file = sourceFile(context) ?: return false
        configuration.configureTestTarget(file.virtualFile.path)
        sourceElement.set(file)
        return true
    }

    override fun isConfigurationFromContext(configuration: DafnyRunConfiguration, context: ConfigurationContext): Boolean {
        val file = sourceFile(context) ?: return false
        return configuration.resolvedOperation() == DafnyOperation.TEST &&
            configuration.filePath == file.virtualFile.path &&
            configuration.testMethod.isBlank()
    }

    private fun sourceFile(context: ConfigurationContext): DafnyFile? =
        (context.psiLocation?.containingFile as? DafnyFile)
            ?.takeIf { it.virtualFile?.isInLocalFileSystem == true && it.dafnyTests().isNotEmpty() }
}
