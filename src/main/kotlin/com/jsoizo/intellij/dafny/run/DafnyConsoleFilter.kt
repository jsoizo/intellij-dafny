package com.jsoizo.intellij.dafny.run

import com.intellij.execution.filters.FileHyperlinkInfo
import com.intellij.execution.filters.Filter
import com.intellij.execution.filters.HyperlinkInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.jsoizo.intellij.dafny.domain.SourcePosition
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

internal data class DafnyDiagnosticMatch(
    val path: String,
    val position: SourcePosition,
    val locationStartOffset: Int,
    val locationEndOffset: Int,
)

private const val LOCATION = """((.+?)\((\d+),(\d+)\))"""

internal enum class DafnyDiagnosticParser(private val pattern: Regex) {
    DIAGNOSTIC(Regex("""$LOCATION:\s*(?:(?:Error|Warning|Info):.*|Related location(?::.*)?)""")),
    TEST_FAILURE(Regex("""(?:[ \t]+|\[Program halted][ \t]+)$LOCATION:\s*\S.*"""));

    fun parse(line: String): DafnyDiagnosticMatch? {
        val match = pattern.matchEntire(line.removeSuffix("\n").removeSuffix("\r")) ?: return null
        val (_, path, lineNumber, columnNumber) = match.destructured
        if (path.isBlank()) return null
        val reportedLine = lineNumber.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val column = columnNumber.toIntOrNull() ?: return null
        val location = match.groups[1]?.range ?: return null
        return DafnyDiagnosticMatch(path, SourcePosition(reportedLine - 1, column), location.first, location.last + 1)
    }
}

internal fun interface DafnyFileResolver {
    fun resolve(path: Path): VirtualFile?
}

internal class DafnyConsoleFilter(
    private val project: Project,
    private val workingDirectory: Path,
    private val resolver: DafnyFileResolver = DafnyFileResolver { LocalFileSystem.getInstance().findFileByNioFile(it) },
    private val matchTestFailures: Boolean = false,
) : Filter, DumbAware {
    override fun applyFilter(text: String, entireLength: Int): Filter.Result? {
        val match = if (matchTestFailures) {
            DafnyDiagnosticParser.TEST_FAILURE.parse(text) ?: DafnyDiagnosticParser.DIAGNOSTIC.parse(text)
        } else {
            DafnyDiagnosticParser.DIAGNOSTIC.parse(text)
        } ?: return null
        val path = resolveLocalPath(match.path, workingDirectory) ?: return null
        val file = resolver.resolve(path)
        val hyperlink = when {
            file != null -> sourceDescriptor(project, file, match.position)?.let(::DafnySourceHyperlink)
            Files.isRegularFile(path) -> refreshOnNavigation(project, path, match.position)
            else -> null
        } ?: return null
        val lineStart = entireLength - text.length
        return Filter.Result(
            lineStart + match.locationStartOffset,
            lineStart + match.locationEndOffset,
            hyperlink,
        )
    }
}

private class DafnySourceHyperlink(private val target: OpenFileDescriptor) : FileHyperlinkInfo {
    override fun getDescriptor(): OpenFileDescriptor? = target.takeIf { it.file.isValid }

    override fun navigate(project: Project) {
        getDescriptor()?.navigate(true)
    }
}

private fun sourceDescriptor(project: Project, file: VirtualFile, position: SourcePosition): OpenFileDescriptor? {
    if (!file.isValid || !file.isInLocalFileSystem || file.isDirectory) return null
    val document = FileDocumentManager.getInstance().getDocument(file) ?: return null
    if (position.line >= document.lineCount) return null
    val start = document.getLineStartOffset(position.line)
    val length = document.getLineEndOffset(position.line) - start
    return OpenFileDescriptor(project, file, start + position.character.coerceAtMost(length))
}

private fun refreshOnNavigation(project: Project, path: Path, position: SourcePosition): HyperlinkInfo =
    HyperlinkInfo {
        ApplicationManager.getApplication().invokeLater({
            val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)
            if (file != null) sourceDescriptor(project, file, position)?.navigate(true)
        }, project.disposed)
    }

private fun resolveLocalPath(path: String, workingDirectory: Path): Path? =
    try {
        workingDirectory.resolve(Path.of(path)).normalize()
    } catch (_: InvalidPathException) {
        null
    }
