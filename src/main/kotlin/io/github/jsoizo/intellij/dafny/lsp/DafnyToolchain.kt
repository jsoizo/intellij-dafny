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
    val executable = findDafny(executablePath) ?: return DafnyToolchain.NotFound
    val version = readVersion(executable)
    return when {
        version == null -> DafnyToolchain.Unusable(executable)
        version.major == 4 -> DafnyToolchain.Ready(executable, version)
        else -> DafnyToolchain.Unsupported(executable, version)
    }
}

private fun findDafny(executablePath: String): Path? =
    if (executablePath.isBlank()) PathEnvironmentVariableUtil.findExecutableInPathOnAnyOS("dafny")?.toPath()
    else Path.of(executablePath.trim())

private fun readVersion(executable: Path): DafnyVersion? {
    val output = try {
        ExecUtil.execAndGetOutput(GeneralCommandLine(executable.toString(), "--version"), 10_000)
    } catch (_: ExecutionException) {
        null
    }
    return output
        ?.takeIf { !it.isTimeout && it.exitCode == 0 }
        ?.let { VERSION.find(it.stdout.trim()) }
        ?.destructured
        ?.let { (major, minor, patch) -> DafnyVersion(major.toInt(), minor.toInt(), patch.toInt()) }
}
