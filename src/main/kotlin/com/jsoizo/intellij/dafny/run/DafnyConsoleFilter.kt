package com.jsoizo.intellij.dafny.run

import com.intellij.execution.filters.FileHyperlinkInfo
import com.intellij.execution.filters.Filter
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.jsoizo.intellij.dafny.domain.SourcePosition
import java.nio.file.InvalidPathException
import java.nio.file.Path

internal data class DafnyDiagnosticMatch(
    val path: String,
    val position: SourcePosition,
    val locationEndOffset: Int,
)

internal object DafnyDiagnosticParser {
    private val DIAGNOSTIC = Regex(
        """((.+?)\((\d+),(\d+)\)):\s*(?:Error:|Warning:|Info:|Related location:).*""",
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

internal fun interface DafnyFileResolver {
    fun resolve(path: String, workingDirectory: Path): VirtualFile?
}

internal class DafnyConsoleFilter(
    private val project: Project,
    private val workingDirectory: Path,
    private val resolver: DafnyFileResolver = DafnyFileResolver(::resolveLocalFile),
) : Filter, DumbAware {
    override fun applyFilter(text: String, entireLength: Int): Filter.Result? {
        val match = DafnyDiagnosticParser.parse(text) ?: return null
        val file = resolver.resolve(match.path, workingDirectory) ?: return null
        if (!file.isValid || !file.isInLocalFileSystem || file.isDirectory) return null
        val position = match.position
        val document = FileDocumentManager.getInstance().getDocument(file) ?: return null
        if (position.line >= document.lineCount) return null
        val start = document.getLineStartOffset(position.line)
        val length = document.getLineEndOffset(position.line) - start
        val descriptor = OpenFileDescriptor(project, file, start + position.character.coerceAtMost(length))
        val lineStart = entireLength - text.length
        return Filter.Result(
            lineStart,
            lineStart + match.locationEndOffset,
            DafnySourceHyperlink(descriptor),
        )
    }
}

private class DafnySourceHyperlink(private val target: OpenFileDescriptor) : FileHyperlinkInfo {
    override fun getDescriptor(): OpenFileDescriptor? = target.takeIf { it.file.isValid }

    override fun navigate(project: Project) {
        getDescriptor()?.navigate(true)
    }
}

private fun resolveLocalFile(path: String, workingDirectory: Path): VirtualFile? =
    try {
        val candidate = Path.of(path)
        val resolved = if (candidate.isAbsolute) candidate else workingDirectory.resolve(candidate)
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(resolved.normalize())
    } catch (_: InvalidPathException) {
        null
    }
