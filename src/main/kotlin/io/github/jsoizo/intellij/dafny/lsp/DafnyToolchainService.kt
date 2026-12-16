package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.ui.EditorNotifications
import com.intellij.util.concurrency.annotations.RequiresBackgroundThread

@Service(Service.Level.PROJECT)
class DafnyToolchainService(private val project: Project) {
    @Volatile
    var current: DafnyToolchain? = null
        private set

    @RequiresBackgroundThread
    fun resolve(): DafnyToolchain {
        val executablePath = DafnySettings.getInstance(project).state.executablePath
        val resolved = resolveDafnyToolchain(executablePath, defaultDafnyCandidates())
        val previous = current
        current = resolved
        if (resolved != previous) EditorNotifications.getInstance(project).updateAllNotifications()
        return resolved
    }

    fun reload() {
        current = null
        LspClientManager.getInstance(project).stopAndRestartClientsIfNeeded(DafnyLspIntegrationProvider::class.java)
        EditorNotifications.getInstance(project).updateAllNotifications()
    }

    companion object {
        fun getInstance(project: Project): DafnyToolchainService = project.service()
    }
}
