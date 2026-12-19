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
    RUN("run", "Run"),
    TEST("test", "Test");

    override fun toString(): String = label

    companion object {
        fun fromId(id: String?): DafnyOperation? = entries.firstOrNull { it.id == id }
    }
}

private val REGEX_METACHARACTERS = setOf(
    '\\', '.', '^', '$', '|', '?', '*', '+', '(', ')', '[', ']', '{', '}',
)

internal fun dafnyTestMethodPattern(qualifiedName: String): String = buildString {
    append('^')
    for (c in qualifiedName) {
        if (c in REGEX_METACHARACTERS) append('\\')
        append(c)
    }
    append('$')
}

internal const val DAFNY_PROJECT_FILE_NAME = "dfyconfig.toml"

internal fun VirtualFile.isDafnyProjectFile(): Boolean =
    isValid && isInLocalFileSystem && !isDirectory && name == DAFNY_PROJECT_FILE_NAME

private const val INVALID_TARGET = "Choose an existing Dafny source file or dfyconfig.toml."

internal class DafnyRunConfigurationType : SimpleConfigurationType(
    "DafnyRun",
    "Dafny",
    "Verify, build, run, or test a Dafny file or project",
    NotNullLazyValue.lazy { DafnyFileType.icon },
), DumbAware {
    override fun createTemplateConfiguration(project: Project) = DafnyRunConfiguration(project, this)

    override fun getOptionsClass() = DafnyRunOptions::class.java
}

internal class DafnyRunOptions : LocatableRunConfigurationOptions() {
    var filePath by string()
    var dafnyOptions by string()
    var operation by string()
    var testMethod by string()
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

    var testMethod: String
        get() = options.testMethod.orEmpty()
        set(value) { options.testMethod = value }

    override fun suggestedName(): String? {
        val name = PathUtil.getFileName(filePath).takeIf(String::isNotBlank) ?: return null
        val selected = operation
        if (name == DAFNY_PROJECT_FILE_NAME) {
            val directory = PathUtil.getFileName(PathUtil.getParentPath(filePath)).ifEmpty { name }
            return "${selected.label} $directory"
        }
        val stem = FileUtilRt.getNameWithoutExtension(name)
        val method = testMethod.trim()
        if (selected == DafnyOperation.TEST && method.isNotEmpty()) return "${selected.label} $method"
        return if (selected == DafnyOperation.RUN) stem else "${selected.label} $stem"
    }

    override fun getConfigurationEditor(): SettingsEditor<DafnyRunConfiguration> = DafnyRunEditor(project)

    override fun checkConfiguration() {
        if (resolvedOperation() == null) throw RuntimeConfigurationError(unknownOperationMessage())
        if (targetPath() == null) throw RuntimeConfigurationError(INVALID_TARGET)
    }

    override fun getState(executor: Executor, environment: ExecutionEnvironment): CommandLineState {
        val command = commandLine()
        val workingDirectory = requireNotNull(command.workingDirectory)
        val matchTestFailures = resolvedOperation() == DafnyOperation.TEST
        return object : CommandLineState(environment) {
            init {
                addConsoleFilters(DafnyConsoleFilter(project, workingDirectory, matchTestFailures = matchTestFailures))
            }

            override fun startProcess() = ProcessHandlerFactory.getInstance().createColoredProcessHandler(command)
                .also { ProcessTerminatedListener.attach(it) }
        }
    }

    internal fun commandLine(): GeneralCommandLine {
        val selected = resolvedOperation() ?: throw ExecutionException(unknownOperationMessage())
        val target = targetPath() ?: throw ExecutionException(INVALID_TARGET)
        val configuredPath = DafnySettings.getInstance(project).state.executablePath
        val executable = findDafny(configuredPath) ?: throw ExecutionException(
            "Dafny was not found on PATH. Install Dafny 4, or set its path in Settings | Languages & Frameworks | Dafny."
        )
        val command = GeneralCommandLine(executable.toString(), selected.id)
            .withParameters(ParametersListUtil.parse(dafnyOptions))
        if (selected == DafnyOperation.TEST) {
            testMethod.trim().takeIf(String::isNotEmpty)?.let {
                command.withParameters("--methods-to-test", dafnyTestMethodPattern(it))
            }
        }
        return command
            .withParameters("--use-basename-for-filename=false", target.toString())
            .withWorkingDirectory(target.parent)
    }

    private fun targetPath(): Path? {
        val path = try {
            Path.of(filePath)
        } catch (_: InvalidPathException) {
            return null
        }
        if (!path.isAbsolute) return null
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path) ?: return null
        return file.takeIf { it.isDafnyTargetFile() }?.toNioPath()
    }

    private fun unknownOperationMessage() = "Unknown Dafny operation: ${options.operation}"

    internal fun resolvedOperation(): DafnyOperation? {
        val raw = options.operation
        return if (raw.isNullOrBlank()) DafnyOperation.RUN else DafnyOperation.fromId(raw)
    }
}

private fun VirtualFile.isDafnyTargetFile(): Boolean =
    isDafnyProjectFile() || (isValid && isInLocalFileSystem && !isDirectory && fileType == DafnyFileType)

private class DafnyRunEditor(project: Project) : SettingsEditor<DafnyRunConfiguration>() {
    private val operation = ComboBox(DafnyOperation.entries.toTypedArray())
    private val source = TextFieldWithBrowseButton().apply {
        addBrowseFolderListener(project, FileChooserDescriptorFactory.singleFile()
            .withTitle("Dafny File")
            .withFileFilter { it.isDafnyTargetFile() })
    }
    private val arguments = JBTextField()
    private val testMethod = JBTextField()
    private val form = panel {
        row("Operation:") { cell(operation).align(AlignX.FILL) }
        row("Dafny file:") { cell(source).align(AlignX.FILL) }
        row("Dafny options:") { cell(arguments).align(AlignX.FILL).comment("For example, --target js") }
        row("Test method:") {
            cell(testMethod).align(AlignX.FILL).comment("Optional qualified method name. Leave empty to run all tests")
        }
    }

    override fun createEditor() = form

    override fun resetEditorFrom(configuration: DafnyRunConfiguration) {
        operation.selectedItem = configuration.operation
        source.text = configuration.filePath
        arguments.text = configuration.dafnyOptions
        testMethod.text = configuration.testMethod
    }

    override fun applyEditorTo(configuration: DafnyRunConfiguration) {
        configuration.operation = operation.selectedItem as? DafnyOperation ?: DafnyOperation.RUN
        configuration.filePath = source.text.trim()
        configuration.dafnyOptions = arguments.text.trim()
        configuration.testMethod = testMethod.text.trim()
    }
}

internal fun DafnyRunConfiguration.configureTestTarget(filePath: String, testMethod: String = "") {
    this.filePath = filePath
    operation = DafnyOperation.TEST
    this.testMethod = testMethod
    setGeneratedName()
}
