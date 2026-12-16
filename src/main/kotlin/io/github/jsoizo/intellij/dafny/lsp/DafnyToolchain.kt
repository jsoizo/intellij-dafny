package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.util.ExecUtil
import com.intellij.openapi.util.SystemInfo
import com.intellij.util.EnvironmentUtil
import com.intellij.util.SystemProperties
import com.intellij.util.concurrency.annotations.RequiresBackgroundThread
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

data class DafnyVersion(val major: Int, val minor: Int, val patch: Int) {
    override fun toString(): String = "$major.$minor.$patch"
}

sealed interface DafnyToolchain {
    data class Ready(val executable: Path, val version: DafnyVersion) : DafnyToolchain

    sealed interface Problem : DafnyToolchain

    data class NotFound(val searched: List<Path>) : Problem

    data class Unsupported(val executable: Path, val version: DafnyVersion) : Problem

    data class Unusable(val executable: String, val reason: String) : Problem
}

fun DafnyToolchain.Problem.describe(): String = when (this) {
    is DafnyToolchain.NotFound -> "Dafny was not found on PATH or in the usual installation directories"
    is DafnyToolchain.Unsupported -> "Dafny $version at $executable is not supported. The plugin requires Dafny 4"
    is DafnyToolchain.Unusable -> "Dafny at $executable cannot be used: $reason"
}

private val VERSION = Regex("""^(\d+)\.(\d+)\.(\d+)""")

private fun parseDafnyVersion(output: String): DafnyVersion? =
    VERSION.find(output.trim())?.destructured?.let { (major, minor, patch) ->
        DafnyVersion(major.toInt(), minor.toInt(), patch.toInt())
    }

fun dafnyCandidates(pathVariable: String?, home: Path, isWindows: Boolean): List<Path> {
    fun toPathOrNull(directory: String): Path? =
        try {
            Path.of(directory.trim().removeSurrounding("\""), if (isWindows) "dafny.exe" else "dafny")
        } catch (_: InvalidPathException) {
            null
        }

    val onPath = pathVariable.orEmpty()
        .split(if (isWindows) ';' else ':')
        .filter { it.isNotBlank() }
        .mapNotNull(::toPathOrNull)
    val installLocations =
        if (isWindows) emptyList()
        else listOf(Path.of("/opt/homebrew/bin/dafny"), Path.of("/usr/local/bin/dafny"), home.resolve(".dotnet/tools/dafny"))
    return (onPath + installLocations).distinct()
}

fun defaultDafnyCandidates(): List<Path> =
    dafnyCandidates(EnvironmentUtil.getValue("PATH"), Path.of(SystemProperties.getUserHome()), SystemInfo.isWindows)

@RequiresBackgroundThread
fun resolveDafnyToolchain(executablePath: String, candidates: List<Path>): DafnyToolchain {
    if (executablePath.isBlank()) {
        val found = candidates.firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }
            ?: return DafnyToolchain.NotFound(candidates)
        return probe(found)
    }
    val configured = try {
        Path.of(executablePath.trim())
    } catch (e: InvalidPathException) {
        return DafnyToolchain.Unusable(executablePath, "the path is not valid (${e.reason})")
    }
    if (!Files.isRegularFile(configured)) {
        return DafnyToolchain.Unusable(configured.toString(), "no file exists at this path")
    }
    return probe(configured)
}

private const val VERSION_TIMEOUT_MS = 10_000

private fun probe(executable: Path): DafnyToolchain {
    fun unusable(reason: String) = DafnyToolchain.Unusable(executable.toString(), reason)

    val output = try {
        ExecUtil.execAndGetOutput(GeneralCommandLine(executable.toString(), "--version"), VERSION_TIMEOUT_MS)
    } catch (e: ExecutionException) {
        return unusable("it cannot be started (${e.message})")
    }
    if (output.isTimeout) return unusable("`dafny --version` did not finish in ${VERSION_TIMEOUT_MS / 1000} seconds")
    if (output.exitCode != 0) return unusable("`dafny --version` exited with code ${output.exitCode}")
    val version = parseDafnyVersion(output.stdout)
        ?: return unusable("`dafny --version` printed \"${output.stdout.trim()}\", which is not a version")
    return if (version.major == 4) DafnyToolchain.Ready(executable, version) else DafnyToolchain.Unsupported(executable, version)
}
