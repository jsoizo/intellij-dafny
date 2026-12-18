package com.jsoizo.intellij.dafny.run

import com.intellij.execution.ProgramRunnerUtil
import com.intellij.execution.RunManager
import com.intellij.execution.configurations.ConfigurationTypeUtil
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.lineMarker.RunLineMarkerContributor
import com.intellij.icons.AllIcons
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.jsoizo.intellij.dafny.lexer.DafnyTokenTypes
import com.jsoizo.intellij.dafny.psi.DafnyFile

internal class DafnyRunLineMarkerContributor : RunLineMarkerContributor() {
    override fun getInfo(element: PsiElement): Info? {
        if (element.node.elementType != DafnyTokenTypes.FUNCTION_DECLARATION) return null
        val file = element.containingFile as? DafnyFile ?: return null
        val virtualFile = file.virtualFile?.takeIf { it.isValid && it.isInLocalFileSystem } ?: return null
        val test = file.dafnyTests().firstOrNull { it.nameOffset == element.textRange.startOffset } ?: return null
        val tooltip = "Run test ${test.qualifiedName}"
        val action = DumbAwareAction.create(tooltip) { event ->
            val project = event.project ?: return@create
            runDafnyTest(project, virtualFile, test)
        }
        return Info(AllIcons.RunConfigurations.TestState.Run, arrayOf(action)) { _: PsiElement -> tooltip }
    }
}

private fun runDafnyTest(project: Project, file: VirtualFile, test: DafnyTestDeclaration) {
    val configuration = ConfigurationTypeUtil.findConfigurationType(DafnyRunConfigurationType::class.java)
        .createTemplateConfiguration(project)
        .apply { configureTestTarget(file.path, test.qualifiedName) }
    val settings = RunManager.getInstance(project).createConfiguration(configuration, requireNotNull(configuration.factory))
    ProgramRunnerUtil.executeConfiguration(settings, DefaultRunExecutor.getRunExecutorInstance())
}
