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
    val locationEndOffset: Int,
    val locationStartOffset: Int = 0,
)

internal object DafnyDiagnosticParser {
    private val DIAGNOSTIC = Regex(
        """((.+?)\((\d+),(\d+)\)):\s*(?:(?:Error|Warning|Info):.*|Related location(?::.*)?)""",
    )

    fun parse(line: String): DafnyDiagnosticMatch? {
        val match = DIAGNOSTIC.matchEntire(line.removeSuffix("\n").removeSuffix("\r")) ?: return null
        val (location, path, lineNumber, columnNumber) = match.destructured
        if (path.isBlank()) return null
        val reportedLine = lineNumber.toIntOrNull() ?: return null
        val column = columnNumber.toIntOrNull() ?: return null
        if (reportedLine < 1) return null
        return DafnyDiagnosticMatch(
            path = path,
            position = SourcePosition(reportedLine - 1, column),
            locationEndOffset = location.length,
        )
    }
}

internal object DafnyTestFailureParser {
    private val TEST_FAILURE = Regex(
        """(?:^[ \t]+|^\[Program halted][ \t]+)((.+?)\((\d+),(\d+)\)):\s*(?:expectation violation.*|Test failures occurred.*)\s*$""",
    )

    fun parse(line: String): DafnyDiagnosticMatch? {
        val match = TEST_FAILURE.matchEntire(line.removeSuffix("\n").removeSuffix("\r")) ?: return null
        val (location, path, lineNumber, columnNumber) = match.destructured
        if (path.isBlank()) return null
        val reportedLine = lineNumber.toIntOrNull() ?: return null
        val column = columnNumber.toIntOrNull() ?: return null
        if (reportedLine < 1) return null
        val locationStart = match.groups[1]?.range?.first ?: return null
        return DafnyDiagnosticMatch(
            path = path,
            position = SourcePosition(reportedLine - 1, column),
            locationEndOffset = locationStart + location.length,
            locationStartOffset = locationStart,
        )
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
            DafnyDiagnosticParser.parse(text) ?: DafnyTestFailureParser.parse(text)
        } else {
            DafnyDiagnosticParser.parse(text)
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
