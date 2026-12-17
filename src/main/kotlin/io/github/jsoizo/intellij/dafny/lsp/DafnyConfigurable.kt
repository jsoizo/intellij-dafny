package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.options.ConfigurationException
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.COLUMNS_SHORT
import com.intellij.ui.dsl.builder.Cell
import com.intellij.ui.dsl.builder.Row
import com.intellij.ui.dsl.builder.bindItem
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer

internal class DafnyConfigurable(private val project: Project) : BoundConfigurable("Dafny") {
    private val settings = DafnySettings.getInstance(project)

    private val settingsPanel: DialogPanel by lazy {
        panel {
            row("Dafny executable:") {
                textFieldWithBrowseButton(FileChooserDescriptorFactory.singleFile().withTitle("Dafny Executable"), project)
                    .bindText({ settings.state.executablePath }, { value -> settings.update { it.copy(executablePath = value) } })
                    .align(AlignX.FILL)
                    .comment("Leave empty to find Dafny on PATH.")
            }
            row("Verify on:") {
                comboBox(
                    listOf(DafnyVerifyOn.SAVE, DafnyVerifyOn.CHANGE, DafnyVerifyOn.NEVER),
                    textListCellRenderer { verifyOn: DafnyVerifyOn? ->
                        when (verifyOn) {
                            DafnyVerifyOn.SAVE -> "On save"
                            DafnyVerifyOn.CHANGE -> "On change"
                            DafnyVerifyOn.NEVER -> "Never"
                            null -> ""
                        }
                    },
                ).bindItem({ settings.state.verifyOn }, { value -> value?.let { settings.update { state -> state.copy(verifyOn = it) } } })
            }
            row("Cores:") {
                optionalNumberField({ settings.state.cores }, { value -> settings.update { it.copy(cores = value) } }, minimum = 1)
                    .comment("Leave empty to use the server default.")
            }
            row("Verification time limit:") {
                optionalNumberField(
                    { settings.state.verificationTimeLimit },
                    { value -> settings.update { it.copy(verificationTimeLimit = value) } },
                    minimum = 0,
                )
                    .comment("In seconds. 0 means no limit. Leave empty to use the server default.")
            }
            row {
                checkBox("Highlight ghost code")
                    .bindSelected({ settings.state.ghostHighlighting }, { value -> settings.update { it.copy(ghostHighlighting = value) } })
                    .comment("Marks statements that exist only for verification. Adds <code>--notify-ghostness</code> to the server command line.")
            }
            row("Extra arguments:") {
                expandableTextField()
                    .bindText({ settings.state.extraArguments }, { value -> settings.update { it.copy(extraArguments = value) } })
                    .align(AlignX.FILL)
                    .comment("Added to the end of the <code>dafny server</code> command line.")
            }
        }
    }

    override fun createPanel(): DialogPanel = settingsPanel

    override fun apply() {
        settingsPanel.validateAll().firstOrNull()?.let { throw ConfigurationException(it.message) }
        super.apply()
        DafnyToolchainService.getInstance(project).reload()
    }
}

private fun Row.optionalNumberField(get: () -> Int?, set: (Int?) -> Unit, minimum: Int): Cell<JBTextField> {
    fun problem(text: String): String? {
        if (text.isBlank()) return null
        val number = text.trim().toIntOrNull()
        return if (number != null && number >= minimum) null else "Enter a whole number of at least $minimum, or leave the field empty"
    }

    return textField()
        .bindText({ get()?.toString().orEmpty() }, { set(it.trim().toIntOrNull()) })
        .columns(COLUMNS_SHORT)
        .validationOnInput { field -> problem(field.text)?.let { error(it) } }
        .validationOnApply { field -> problem(field.text)?.let { error(it) } }
}
