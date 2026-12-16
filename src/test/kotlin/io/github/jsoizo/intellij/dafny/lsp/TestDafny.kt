package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.util.SystemInfo
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

val testDafny: Path by lazy {
    val configured = System.getenv("DAFNY_EXECUTABLE")
    if (!configured.isNullOrBlank()) return@lazy Path.of(configured)
    val name = if (SystemInfo.isWindows) "dafny.exe" else "dafny"
    System.getenv("PATH").orEmpty().split(File.pathSeparator)
        .filter { it.isNotBlank() }
        .map { Path.of(it, name) }
        .firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }
        ?: throw AssertionError("The tests need Dafny 4. Install it on PATH, or set DAFNY_EXECUTABLE to the dafny executable.")
}
