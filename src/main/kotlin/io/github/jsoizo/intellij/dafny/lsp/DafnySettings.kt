package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.components.StoragePathMacros
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.util.execution.ParametersListUtil

enum class DafnyVerifyOn(val argument: String) {
    CHANGE("Change"),
    SAVE("Save"),
    NEVER("Never"),
}

data class DafnySettingsState(
    var executablePath: String = "",
    var verifyOn: DafnyVerifyOn = DafnyVerifyOn.SAVE,
    var cores: Int? = null,
    var verificationTimeLimit: Int? = null,
    var extraArguments: String = "",
)

@Service(Service.Level.PROJECT)
@State(name = "DafnySettings", storages = [Storage(StoragePathMacros.WORKSPACE_FILE)])
class DafnySettings : PersistentStateComponent<DafnySettingsState> {
    private var current = DafnySettingsState()

    override fun getState(): DafnySettingsState = current

    override fun loadState(state: DafnySettingsState) {
        current = state
    }

    companion object {
        fun getInstance(project: Project): DafnySettings = project.service()
    }
}

fun serverArguments(settings: DafnySettingsState): List<String> =
    listOf("server", "--verify-on", settings.verifyOn.argument) +
        settings.cores?.let { listOf("--cores", it.toString()) }.orEmpty() +
        settings.verificationTimeLimit?.let { listOf("--verification-time-limit", it.toString()) }.orEmpty() +
        ParametersListUtil.parse(settings.extraArguments)
