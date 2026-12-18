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
import com.intellij.openapi.ui.ComboBox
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

internal enum class DafnyOperation(val id: String, val label: String) {
    VERIFY("verify", "Verify"),
    BUILD("build", "Build"),
    RUN("run", "Run");

    override fun toString(): String = label

    companion object {
        fun fromId(id: String?): DafnyOperation? = entries.firstOrNull { it.id == id }
    }
}

internal sealed class DafnyTarget {
    abstract val file: VirtualFile
    val path: Path get() = file.toNioPath()
    val workingDirectory: Path get() = path.parent

    data class SourceFile(override val file: VirtualFile) : DafnyTarget() {
        init {
            require(isValidFile(file) && file.fileType == DafnyFileType) { "Not a Dafny source file: ${file.path}" }
        }
    }

    data class ProjectFile(override val file: VirtualFile) : DafnyTarget() {
        init {
            require(isValidFile(file) && file.name == PROJECT_FILE_NAME) { "Not a Dafny project file: ${file.path}" }
        }
    }

    companion object {
        const val PROJECT_FILE_NAME = "dfyconfig.toml"

        fun resolve(filePath: String): DafnyTarget? {
            if (filePath.isBlank()) return null
            val path = try {
                Path.of(filePath)
            } catch (_: InvalidPathException) {
                return null
            }
            if (!path.isAbsolute) return null
            val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path) ?: return null
            if (!isValidFile(file)) return null
            return when {
                file.name == PROJECT_FILE_NAME -> ProjectFile(file)
                file.fileType == DafnyFileType -> SourceFile(file)
                else -> null
            }
        }

        private fun isValidFile(file: VirtualFile): Boolean =
            file.isValid && file.isInLocalFileSystem && !file.isDirectory && file.toNioPath().isAbsolute
    }
}

internal class DafnyRunConfigurationType : SimpleConfigurationType(
    "DafnyRun",
    "Dafny",
    "Verify, build, or run a Dafny file or project",
    NotNullLazyValue.lazy { DafnyFileType.icon },
), DumbAware {
    override fun createTemplateConfiguration(project: Project) = DafnyRunConfiguration(project, this)

    override fun getOptionsClass() = DafnyRunOptions::class.java
}

internal class DafnyRunOptions : LocatableRunConfigurationOptions() {
    var filePath by string()
    var dafnyOptions by string()
    var operation by string()
}

internal data class DafnyInvocation(
    val operation: DafnyOperation,
    val target: DafnyTarget,
    val options: List<String>,
    val executable: Path,
) {
    fun toCommandLine(): GeneralCommandLine =
        GeneralCommandLine(executable.toString(), operation.id)
            .withParameters(options)
            .withParameters("--use-basename-for-filename=false")
            .withParameters(target.path.toString())
            .withWorkingDirectory(target.workingDirectory)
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

    var operation: DafnyOperation
        get() = resolvedOperation() ?: DafnyOperation.RUN
        set(value) { options.operation = value.id }

    override fun suggestedName(): String? {
        val target = resolveTarget()
        if (target != null) {
            val selected = resolvedOperation() ?: DafnyOperation.RUN
            return when (target) {
                is DafnyTarget.ProjectFile -> "${selected.label} ${target.workingDirectory.fileName}"
                is DafnyTarget.SourceFile -> {
                    val stem = FileUtilRt.getNameWithoutExtension(PathUtil.getFileName(target.path.toString()))
                    if (selected == DafnyOperation.RUN) stem else "${selected.label} $stem"
                }
            }
        }
        return filePath.takeIf(String::isNotBlank)?.let { FileUtilRt.getNameWithoutExtension(PathUtil.getFileName(it)) }
    }

    override fun getConfigurationEditor(): SettingsEditor<DafnyRunConfiguration> = DafnyRunEditor(project)

    override fun checkConfiguration() {
        val rawOperation = options.operation
        if (!rawOperation.isNullOrBlank() && DafnyOperation.fromId(rawOperation) == null) {
            throw RuntimeConfigurationError("Unknown Dafny operation: $rawOperation")
        }
        if (resolveTarget() == null) {
            throw RuntimeConfigurationError("Choose an existing Dafny source file or dfyconfig.toml.")
        }
    }

    override fun getState(executor: Executor, environment: ExecutionEnvironment) = object : CommandLineState(environment) {
        override fun startProcess() = ProcessHandlerFactory.getInstance().createColoredProcessHandler(commandLine())
            .also { ProcessTerminatedListener.attach(it) }
    }

    internal fun commandLine(): GeneralCommandLine = invocation().toCommandLine()

    internal fun invocation(): DafnyInvocation {
        val selected = resolvedOperation()
            ?: throw ExecutionException("Unknown Dafny operation: ${options.operation}")
        val target = resolveTarget()
            ?: throw ExecutionException("Choose an existing Dafny source file or dfyconfig.toml.")
        val configuredPath = DafnySettings.getInstance(project).state.executablePath
        val executable = findDafny(configuredPath) ?: throw ExecutionException(
            "Dafny was not found on PATH. Install Dafny 4, or set its path in Settings | Languages & Frameworks | Dafny."
        )
        return DafnyInvocation(selected, target, ParametersListUtil.parse(dafnyOptions), executable)
    }

    internal fun resolveTarget(): DafnyTarget? = DafnyTarget.resolve(filePath)

    internal fun resolvedOperation(): DafnyOperation? {
        val raw = options.operation
        return if (raw.isNullOrBlank()) DafnyOperation.RUN else DafnyOperation.fromId(raw)
    }
}

private class DafnyRunEditor(project: Project) : SettingsEditor<DafnyRunConfiguration>() {
    private val operation = ComboBox(DafnyOperation.entries.toTypedArray())
    private val source = TextFieldWithBrowseButton().apply {
        addBrowseFolderListener(project, FileChooserDescriptorFactory.singleFile()
            .withTitle("Dafny File")
            .withFileFilter { it.fileType == DafnyFileType || it.name == DafnyTarget.PROJECT_FILE_NAME })
    }
    private val arguments = JBTextField()
    private val form = panel {
        row("Operation:") { cell(operation).align(AlignX.FILL) }
        row("Dafny file:") { cell(source).align(AlignX.FILL) }
        row("Dafny options:") { cell(arguments).align(AlignX.FILL).comment("For example, --target js") }
    }

    override fun createEditor() = form

    override fun resetEditorFrom(configuration: DafnyRunConfiguration) {
        operation.selectedItem = configuration.operation
        source.text = configuration.filePath
        arguments.text = configuration.dafnyOptions
    }

    override fun applyEditorTo(configuration: DafnyRunConfiguration) {
        configuration.operation = operation.selectedItem as? DafnyOperation ?: DafnyOperation.RUN
        configuration.filePath = source.text.trim()
        configuration.dafnyOptions = arguments.text.trim()
    }
}
