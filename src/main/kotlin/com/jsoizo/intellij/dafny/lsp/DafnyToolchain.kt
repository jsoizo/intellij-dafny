package com.jsoizo.intellij.dafny.lsp

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.PathEnvironmentVariableUtil
import com.intellij.execution.util.ExecUtil
import com.intellij.util.concurrency.annotations.RequiresBackgroundThread
import java.nio.file.Path

internal data class DafnyVersion(val major: Int, val minor: Int, val patch: Int) {
    override fun toString(): String = "$major.$minor.$patch"
}

internal sealed interface DafnyToolchain {
    data class Ready(val executable: Path, val version: DafnyVersion) : DafnyToolchain

    sealed interface Problem : DafnyToolchain {
        fun describe(): String = when (this) {
            NotFound -> "Dafny was not found on PATH"
            is Unsupported -> "Dafny $version at $executable is not supported. The plugin requires Dafny 4"
            is Unusable -> "Dafny at $executable cannot be run"
        }
    }

    data object NotFound : Problem

    data class Unsupported(val executable: Path, val version: DafnyVersion) : Problem

    data class Unusable(val executable: Path) : Problem
}

private val VERSION = Regex("""^(\d+)\.(\d+)\.(\d+)""")

@RequiresBackgroundThread
internal fun resolveDafnyToolchain(executablePath: String): DafnyToolchain {
    val executable = findDafny(executablePath) ?: return DafnyToolchain.NotFound
    val version = readVersion(executable)
    return when {
        version == null -> DafnyToolchain.Unusable(executable)
        version.major == 4 -> DafnyToolchain.Ready(executable, version)
        else -> DafnyToolchain.Unsupported(executable, version)
    }
}

internal fun findDafny(executablePath: String): Path? =
    if (executablePath.isBlank()) PathEnvironmentVariableUtil.findExecutableInPathOnAnyOS("dafny")?.toPath()
    else Path.of(executablePath.trim())

private fun readVersion(executable: Path): DafnyVersion? {
    val output = try {
        ExecUtil.execAndGetOutput(GeneralCommandLine(executable.toString(), "--version"), 10_000)
    } catch (_: ExecutionException) {
        return null
    }
    if (output.isTimeout || output.exitCode != 0) return null
    val (major, minor, patch) = VERSION.find(output.stdout.trim())?.destructured ?: return null
    return DafnyVersion(
        major.toIntOrNull() ?: return null,
        minor.toIntOrNull() ?: return null,
        patch.toIntOrNull() ?: return null,
    )
}
