package com.jsoizo.intellij.dafny.lsp

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileTypes.FileTypeRegistry
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.Lsp4jClient
import com.intellij.platform.lsp.api.LspClient
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.platform.lsp.api.LspServerListener
import com.intellij.platform.lsp.api.LspServerNotificationsHandler
import com.intellij.platform.lsp.api.ProjectWideLspClientDescriptor
import com.intellij.platform.lsp.api.customization.LspCompletionCustomizer
import com.intellij.platform.lsp.api.customization.LspCompletionSupport
import com.intellij.platform.lsp.api.customization.LspCustomization
import com.intellij.platform.lsp.api.lsWidget.LspClientWidgetItem
import com.intellij.ui.EditorNotifications
import com.jsoizo.intellij.dafny.DafnyFileType
import com.jsoizo.intellij.dafny.domain.GhostEvent
import com.jsoizo.intellij.dafny.domain.VerificationEvent
import org.eclipse.lsp4j.InitializeResult
import org.eclipse.lsp4j.services.LanguageServer

internal class DafnyLspIntegrationProvider : LspIntegrationProvider {
    override fun fileOpened(project: Project, file: VirtualFile, clientStarter: LspIntegrationProvider.LspClientStarter) {
        if (isDafnyServerFile(file)) clientStarter.ensureClientStarted(DafnyLspClientDescriptor(project))
    }

    override fun createWidgetItem(lspClient: LspClient, currentFile: VirtualFile?): LspClientWidgetItem =
        LspClientWidgetItem(lspClient, currentFile, DafnyFileType.icon, DafnyConfigurable::class.java)
}

internal class DafnyLspClientDescriptor(project: Project) : ProjectWideLspClientDescriptor(project, "Dafny") {
    override fun isSupportedFile(file: VirtualFile): Boolean = isDafnyServerFile(file)

    override fun getLanguageId(file: VirtualFile): String =
        if (isDafnyFile(file)) "dafny" else super.getLanguageId(file)

    override fun createCommandLine(): GeneralCommandLine {
        val executable = when (val toolchain = DafnyToolchainService.getInstance(project).resolve()) {
            is DafnyToolchain.Ready -> toolchain.executable
            is DafnyToolchain.Problem -> throw ExecutionException(
                "${toolchain.describe()}. Install Dafny 4, or set the path to the Dafny executable " +
                    "in Settings | Languages & Frameworks | Dafny."
            )
        }
        val arguments = serverArguments(DafnySettings.getInstance(project).state)
        return GeneralCommandLine(listOf(executable.toString()) + arguments)
    }

    override fun createLsp4jClient(handler: LspServerNotificationsHandler): Lsp4jClient = DafnyLsp4jClient(handler, this)

    override val lsp4jServerClass: Class<out LanguageServer> = DafnyLanguageServer::class.java

    override val lspServerListener: LspServerListener = object : LspServerListener {
        override fun serverInitialized(params: InitializeResult) = updateBanners()

        override fun serverStopped(shutdownNormally: Boolean) {
            updateBanners()
            ApplicationManager.getApplication().invokeLater(
                {
                    DafnyVerificationStatusService.getInstance(project).dispatch(VerificationEvent.ServerStopped)
                    DafnyGhostHighlighter.getInstance(project).dispatch(GhostEvent.ServerStopped)
                    DafnyCounterExampleTraceService.getInstance(project).clear()
                },
                project.disposed,
            )
        }

        private fun updateBanners() = EditorNotifications.getInstance(project).updateAllNotifications()
    }

    override val lspCustomization: LspCustomization = CompletionForDafnySourcesOnly
}

private object CompletionForDafnySourcesOnly : LspCustomization() {
    override val completionCustomizer: LspCompletionCustomizer = object : LspCompletionSupport() {
        override fun shouldRunCodeCompletion(parameters: CompletionParameters): Boolean =
            parameters.originalFile.virtualFile?.let(::isDafnyFile) == true
    }
}

internal fun isDafnyFile(file: VirtualFile): Boolean = FileTypeRegistry.getInstance().isFileOfType(file, DafnyFileType)

internal fun isDafnyServerFile(file: VirtualFile): Boolean = isDafnyFile(file) || file.name == "dfyconfig.toml"
