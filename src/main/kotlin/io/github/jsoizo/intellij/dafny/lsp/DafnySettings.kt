package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.components.SerializablePersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.util.execution.ParametersListUtil
import com.intellij.util.xmlb.annotations.Property

internal enum class DafnyVerifyOn(val argument: String) {
    CHANGE("Change"),
    SAVE("Save"),
    NEVER("Never"),
}

internal data class DafnySettingsState(
    @Property val executablePath: String = "",
    @Property val verifyOn: DafnyVerifyOn = DafnyVerifyOn.SAVE,
    @Property val cores: Int? = null,
    @Property val verificationTimeLimit: Int? = null,
    @Property val extraArguments: String = "",
    @Property val ghostHighlighting: Boolean = true,
)

@Service(Service.Level.PROJECT)
@State(name = "DafnySettings", storages = [Storage(StoragePathMacros.WORKSPACE_FILE)])
internal class DafnySettings : SerializablePersistentStateComponent<DafnySettingsState>(DafnySettingsState()) {
    fun update(change: (DafnySettingsState) -> DafnySettingsState) {
        updateState(change)
    }

    companion object {
        fun getInstance(project: Project): DafnySettings = project.service()
    }
}

internal fun serverArguments(settings: DafnySettingsState): List<String> =
    listOf("server", "--verify-on", settings.verifyOn.argument) +
        settings.cores?.let { listOf("--cores", it.toString()) }.orEmpty() +
        settings.verificationTimeLimit?.let { listOf("--verification-time-limit", it.toString()) }.orEmpty() +
        listOf("--notify-ghostness").takeIf { settings.ghostHighlighting }.orEmpty() +
        ParametersListUtil.parse(settings.extraArguments)
