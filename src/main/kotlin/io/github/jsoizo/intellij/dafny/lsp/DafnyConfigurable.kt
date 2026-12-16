package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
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
import com.intellij.ui.dsl.builder.bindText
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.builder.toNullableProperty
import com.intellij.ui.dsl.listCellRenderer.textListCellRenderer
import javax.swing.JLabel
import kotlin.reflect.KMutableProperty0

class DafnyConfigurable(private val project: Project) : BoundConfigurable("Dafny") {
    private lateinit var settingsPanel: DialogPanel

    override fun createPanel(): DialogPanel {
        val settings = DafnySettings.getInstance(project).state
        lateinit var detected: Cell<JLabel>
        settingsPanel = panel {
            row("Dafny executable:") {
                textFieldWithBrowseButton(FileChooserDescriptorFactory.singleFile().withTitle("Dafny Executable"), project)
                    .bindText(settings::executablePath)
                    .align(AlignX.FILL)
                    .comment("Leave empty to find Dafny on PATH or in the usual installation directories.")
            }
            row("Found automatically:") {
                detected = label("Searching…")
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
                ).bindItem(settings::verifyOn.toNullableProperty())
            }
            row("Cores:") {
                optionalNumberField(settings::cores, minimum = 1)
                    .comment("Leave empty to use the server default.")
            }
            row("Verification time limit:") {
                optionalNumberField(settings::verificationTimeLimit, minimum = 0)
                    .comment("In seconds. 0 means no limit. Leave empty to use the server default.")
            }
            row("Extra arguments:") {
                expandableTextField()
                    .bindText(settings::extraArguments)
                    .align(AlignX.FILL)
                    .comment("Added to the end of the <code>dafny server</code> command line.")
            }
        }
        ApplicationManager.getApplication().executeOnPooledThread {
            val text = when (val found = resolveDafnyToolchain("", defaultDafnyCandidates())) {
                is DafnyToolchain.Ready -> "Dafny ${found.version} at ${found.executable}"
                is DafnyToolchain.Problem -> found.describe()
            }
            ApplicationManager.getApplication().invokeLater({ detected.component.text = text }, ModalityState.any())
        }
        return settingsPanel
    }

    override fun apply() {
        settingsPanel.validateAll().firstOrNull()?.let { throw ConfigurationException(it.message) }
        super.apply()
        DafnyToolchainService.getInstance(project).reload()
    }
}

private fun Row.optionalNumberField(property: KMutableProperty0<Int?>, minimum: Int): Cell<JBTextField> {
    fun problem(text: String): String? {
        if (text.isBlank()) return null
        val number = text.trim().toIntOrNull()
        return if (number != null && number >= minimum) null else "Enter a whole number of at least $minimum, or leave the field empty"
    }

    return textField()
        .bindText({ property.get()?.toString().orEmpty() }, { property.set(it.trim().toIntOrNull()) })
        .columns(COLUMNS_SHORT)
        .validationOnInput { field -> problem(field.text)?.let { error(it) } }
        .validationOnApply { field -> problem(field.text)?.let { error(it) } }
}
