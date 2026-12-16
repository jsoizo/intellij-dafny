package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.platform.lsp.api.LspServerState
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotificationProvider
import java.util.function.Function
import javax.swing.JComponent

internal enum class DafnyBannerAction(val text: String) {
    TRY_AGAIN("Try Again"),
    RESTART("Restart"),
    OPEN_SETTINGS("Open Settings"),
}

internal data class DafnyBanner(val message: String, val actions: List<DafnyBannerAction>)

internal fun dafnyBanner(toolchain: DafnyToolchain?, serverState: LspServerState?): DafnyBanner? = when (toolchain) {
    null -> null
    is DafnyToolchain.Problem ->
        DafnyBanner(toolchain.describe(), listOf(DafnyBannerAction.TRY_AGAIN, DafnyBannerAction.OPEN_SETTINGS))
    is DafnyToolchain.Ready ->
        if (serverState == LspServerState.ShutdownUnexpectedly) {
            DafnyBanner(
                "The Dafny language server stopped unexpectedly",
                listOf(DafnyBannerAction.RESTART, DafnyBannerAction.OPEN_SETTINGS),
            )
        } else {
            null
        }
}

internal class DafnyEditorNotificationProvider : EditorNotificationProvider, DumbAware {
    override fun collectNotificationData(project: Project, file: VirtualFile): Function<in FileEditor, out JComponent?>? {
        if (!isDafnyServerFile(file)) return null
        val serverState = LspClientManager.getInstance(project)
            .getClients(DafnyLspIntegrationProvider::class.java)
            .firstOrNull()
            ?.state
        val banner = dafnyBanner(DafnyToolchainService.getInstance(project).current, serverState) ?: return null
        return Function { fileEditor ->
            EditorNotificationPanel(fileEditor, EditorNotificationPanel.Status.Warning).apply {
                text = banner.message
                banner.actions.forEach { action ->
                    createActionLabel(action.text) {
                        when (action) {
                            DafnyBannerAction.TRY_AGAIN, DafnyBannerAction.RESTART ->
                                DafnyToolchainService.getInstance(project).reload()
                            DafnyBannerAction.OPEN_SETTINGS ->
                                ShowSettingsUtil.getInstance().showSettingsDialog(project, DafnyConfigurable::class.java)
                        }
                    }
                }
            }
        }
    }
}
