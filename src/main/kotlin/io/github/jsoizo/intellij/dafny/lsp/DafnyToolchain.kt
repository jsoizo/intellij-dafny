package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.PathEnvironmentVariableUtil
import com.intellij.execution.util.ExecUtil
import com.intellij.util.concurrency.annotations.RequiresBackgroundThread
import java.nio.file.Path

data class DafnyVersion(val major: Int, val minor: Int, val patch: Int) {
    override fun toString(): String = "$major.$minor.$patch"
}

sealed interface DafnyToolchain {
    data class Ready(val executable: Path, val version: DafnyVersion) : DafnyToolchain

    sealed interface Problem : DafnyToolchain {
        fun describe(): String = when (this) {
            DafnyToolchain.NotFound -> "Dafny was not found on PATH"
            is DafnyToolchain.Unsupported -> "Dafny $version at $executable is not supported. The plugin requires Dafny 4"
            is DafnyToolchain.Unusable -> "Dafny at $executable cannot be run"
        }
    }

    data object NotFound : Problem

    data class Unsupported(val executable: Path, val version: DafnyVersion) : Problem

    data class Unusable(val executable: Path) : Problem
}

private val VERSION = Regex("""^(\d+)\.(\d+)\.(\d+)""")

@RequiresBackgroundThread
fun resolveDafnyToolchain(executablePath: String): DafnyToolchain {
    val executable =
        if (executablePath.isBlank()) {
            PathEnvironmentVariableUtil.findExecutableInPathOnAnyOS("dafny")?.toPath() ?: return DafnyToolchain.NotFound
        } else {
            Path.of(executablePath.trim())
        }
    val output = try {
        ExecUtil.execAndGetOutput(GeneralCommandLine(executable.toString(), "--version"), 10_000)
    } catch (_: ExecutionException) {
        return DafnyToolchain.Unusable(executable)
    }
    if (output.isTimeout || output.exitCode != 0) return DafnyToolchain.Unusable(executable)
    val (major, minor, patch) = VERSION.find(output.stdout.trim())?.destructured ?: return DafnyToolchain.Unusable(
        executable
    )
    val version = DafnyVersion(major.toInt(), minor.toInt(), patch.toInt())
    return if (version.major == 4) DafnyToolchain.Ready(executable, version) else DafnyToolchain.Unsupported(
        executable,
        version
    )
}
