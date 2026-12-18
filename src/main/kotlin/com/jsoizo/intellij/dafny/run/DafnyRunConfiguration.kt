package com.jsoizo.intellij.dafny.run

import com.intellij.execution.ExecutionException
import com.intellij.execution.Executor
import com.intellij.execution.configurations.CommandLineState
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.LocatableConfigurationBase
import com.intellij.execution.configurations.LocatableRunConfigurationOptions
import com.intellij.execution.configurations.RuntimeConfigurationError
import com.intellij.execution.configurations.SimpleConfigurationType
import com.intellij.execution.process.ProcessHandlerFactory
import com.intellij.execution.process.ProcessTerminatedListener
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SettingsEditor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.util.NotNullLazyValue
import com.intellij.openapi.util.io.FileUtilRt
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.util.PathUtil
import com.intellij.util.execution.ParametersListUtil
import com.jsoizo.intellij.dafny.DafnyFileType
import com.jsoizo.intellij.dafny.lsp.DafnySettings
import com.jsoizo.intellij.dafny.lsp.findDafny
import java.nio.file.InvalidPathException
import java.nio.file.Path

internal class DafnyRunConfigurationType : SimpleConfigurationType(
    "DafnyRun",
    "Dafny",
    "Run a Dafny source file",
    NotNullLazyValue.lazy { DafnyFileType.icon },
), DumbAware {
    override fun createTemplateConfiguration(project: Project) = DafnyRunConfiguration(project, this)

    override fun getOptionsClass() = DafnyRunOptions::class.java
}

internal class DafnyRunOptions : LocatableRunConfigurationOptions() {
    var filePath by string()
    var dafnyOptions by string()
}

internal class DafnyRunConfiguration(project: Project, factory: DafnyRunConfigurationType) :
    LocatableConfigurationBase<DafnyRunOptions>(project, factory) {

    override fun getOptions() = super.getOptions() as DafnyRunOptions

    var filePath: String
        get() = options.filePath.orEmpty()
        set(value) { options.filePath = value }

    var dafnyOptions: String
        get() = options.dafnyOptions.orEmpty()
        set(value) { options.dafnyOptions = value }

    override fun suggestedName(): String? =
        filePath.takeIf(String::isNotBlank)?.let { FileUtilRt.getNameWithoutExtension(PathUtil.getFileName(it)) }

    override fun getConfigurationEditor(): SettingsEditor<DafnyRunConfiguration> = DafnyRunEditor(project)

    override fun checkConfiguration() {
        if (sourceFile() == null) throw RuntimeConfigurationError("Choose an existing Dafny source file.")
    }

    override fun getState(executor: Executor, environment: ExecutionEnvironment) = object : CommandLineState(environment) {
        override fun startProcess() = ProcessHandlerFactory.getInstance().createColoredProcessHandler(commandLine())
            .also { ProcessTerminatedListener.attach(it) }
    }

    internal fun commandLine(): GeneralCommandLine {
        val source = sourceFile()?.toNioPath() ?: throw ExecutionException("Choose an existing Dafny source file.")
        val configuredPath = DafnySettings.getInstance(project).state.executablePath
        val executable = findDafny(configuredPath) ?: throw ExecutionException(
            "Dafny was not found on PATH. Install Dafny 4, or set its path in Settings | Languages & Frameworks | Dafny."
        )
        return GeneralCommandLine(executable.toString(), "run")
            .withParameters(ParametersListUtil.parse(dafnyOptions))
            .withParameters(source.toString())
            .withWorkingDirectory(source.parent)
    }

    private fun sourceFile(): VirtualFile? {
        val path = try {
            Path.of(filePath)
        } catch (_: InvalidPathException) {
            return null
        }
        return LocalFileSystem.getInstance().findFileByNioFile(path)
            ?.takeIf { !it.isDirectory && it.fileType == DafnyFileType }
    }
}

private class DafnyRunEditor(project: Project) : SettingsEditor<DafnyRunConfiguration>() {
    private val source = TextFieldWithBrowseButton().apply {
        addBrowseFolderListener(project, FileChooserDescriptorFactory.singleFile()
            .withTitle("Dafny Source File")
            .withFileFilter { it.fileType == DafnyFileType })
    }
    private val arguments = JBTextField()
    private val form = panel {
        row("Dafny file:") { cell(source).align(AlignX.FILL) }
        row("Dafny options:") { cell(arguments).align(AlignX.FILL).comment("For example, --target js") }
    }

    override fun createEditor() = form

    override fun resetEditorFrom(configuration: DafnyRunConfiguration) {
        source.text = configuration.filePath
        arguments.text = configuration.dafnyOptions
    }

    override fun applyEditorTo(configuration: DafnyRunConfiguration) {
        configuration.filePath = source.text.trim()
        configuration.dafnyOptions = arguments.text.trim()
    }
}
