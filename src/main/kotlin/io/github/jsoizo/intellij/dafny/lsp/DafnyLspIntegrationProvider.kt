package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.fileTypes.FileTypeRegistry
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClient
import com.intellij.platform.lsp.api.LspIntegrationProvider
import com.intellij.platform.lsp.api.LspServerListener
import com.intellij.platform.lsp.api.ProjectWideLspClientDescriptor
import com.intellij.platform.lsp.api.customization.LspCompletionCustomizer
import com.intellij.platform.lsp.api.customization.LspCompletionSupport
import com.intellij.platform.lsp.api.customization.LspCustomization
import com.intellij.platform.lsp.api.customization.LspFormattingCustomizer
import com.intellij.platform.lsp.api.customization.LspFormattingSupport
import com.intellij.platform.lsp.api.lsWidget.LspClientWidgetItem
import com.intellij.ui.EditorNotifications
import io.github.jsoizo.intellij.dafny.DafnyFileType
import org.eclipse.lsp4j.InitializeResult

class DafnyLspIntegrationProvider : LspIntegrationProvider {
    override fun fileOpened(project: Project, file: VirtualFile, clientStarter: LspIntegrationProvider.LspClientStarter) {
        if (isDafnyServerFile(file)) clientStarter.ensureClientStarted(DafnyLspClientDescriptor(project))
    }

    override fun createWidgetItem(lspClient: LspClient, currentFile: VirtualFile?): LspClientWidgetItem =
        LspClientWidgetItem(lspClient, currentFile, DafnyFileType.icon, DafnyConfigurable::class.java)
}

class DafnyLspClientDescriptor(project: Project) : ProjectWideLspClientDescriptor(project, "Dafny") {
    override fun isSupportedFile(file: VirtualFile): Boolean = isDafnyServerFile(file)

    override fun getLanguageId(file: VirtualFile): String =
        if (isDafnyFile(file)) "dafny" else super.getLanguageId(file)

    override fun createCommandLine(): GeneralCommandLine {
        val executable = when (val toolchain = DafnyToolchainService.getInstance(project).resolve()) {
            is DafnyToolchain.Ready -> toolchain.executable
            is DafnyToolchain.Problem -> {
                val searched = if (toolchain is DafnyToolchain.NotFound) " Searched: ${toolchain.searched.joinToString()}" else ""
                throw ExecutionException(
                    "${toolchain.describe()}. Install Dafny 4, or set the path to the Dafny executable " +
                        "in Settings | Languages & Frameworks | Dafny.$searched"
                )
            }
        }
        val arguments = serverArguments(DafnySettings.getInstance(project).state)
        return GeneralCommandLine(listOf(executable.toString()) + arguments).withWorkDirectory(project.basePath)
    }

    override val lspServerListener: LspServerListener = object : LspServerListener {
        override fun serverInitialized(params: InitializeResult) = updateBanners()

        override fun serverStopped(shutdownNormally: Boolean) = updateBanners()

        private fun updateBanners() = EditorNotifications.getInstance(project).updateAllNotifications()
    }

    override val lspCustomization: LspCustomization = CompletionAndFormattingForDafnySourcesOnly
}

private object CompletionAndFormattingForDafnySourcesOnly : LspCustomization() {
    override val completionCustomizer: LspCompletionCustomizer = object : LspCompletionSupport() {
        override fun shouldRunCodeCompletion(parameters: CompletionParameters): Boolean =
            parameters.originalFile.virtualFile?.let(::isDafnyFile) == true
    }

    override val formattingCustomizer: LspFormattingCustomizer = object : LspFormattingSupport() {
        override fun shouldFormatThisFileExclusivelyByServer(
            file: VirtualFile,
            ideCanFormatThisFileItself: Boolean,
            serverExplicitlyWantsToFormatThisFile: Boolean,
        ): Boolean = isDafnyFile(file) &&
            super.shouldFormatThisFileExclusivelyByServer(file, ideCanFormatThisFileItself, serverExplicitlyWantsToFormatThisFile)
    }
}

fun isDafnyFile(file: VirtualFile): Boolean = FileTypeRegistry.getInstance().isFileOfType(file, DafnyFileType)

fun isDafnyServerFile(file: VirtualFile): Boolean = isDafnyFile(file) || file.name == "dfyconfig.toml"
