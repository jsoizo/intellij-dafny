package com.jsoizo.intellij.dafny.run

import com.intellij.execution.filters.Filter
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.jsoizo.intellij.dafny.domain.SourcePosition
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

class DafnyConsoleFilterTest : BasePlatformTestCase() {
    private val directories = mutableListOf<Path>()

    override fun tearDown() {
        try {
            directories.forEach { it.toFile().deleteRecursively() }
        } finally {
            super.tearDown()
        }
    }

    fun testParserAcceptsAllDiagnosticKindsAndConvertsOneBasedLines() {
        for (kind in DIAGNOSTIC_KINDS) {
            val line = "src/Related.dfy(3,10): $kind message"
            val match = requireNotNull(DafnyDiagnosticParser.parse(line)) { line }

            assertEquals("src/Related.dfy", match.path)
            assertEquals(SourcePosition(2, 10), match.position)
            assertEquals("src/Related.dfy(3,10)".length, match.locationEndOffset)
        }
        val firstLine = requireNotNull(DafnyDiagnosticParser.parse("src/Main.dfy(1,0): Error: failure"))
        assertEquals("src/Main.dfy", firstLine.path)
        assertEquals(SourcePosition(0, 0), firstLine.position)
    }

    fun testParserKeepsSpacesParenthesesAndWindowsDrivePaths() {
        val spacedPath = "/tmp/My Project (v2)/src/Hello (World) File.dfy"
        val spaced = requireNotNull(
            DafnyDiagnosticParser.parse("$spacedPath(12,34): Warning: a warning"),
        )
        assertEquals(spacedPath, spaced.path)
        assertEquals(SourcePosition(11, 34), spaced.position)
        assertEquals("$spacedPath(12,34)".length, spaced.locationEndOffset)

        val windowsPath = """C:\Users\Jane Doe\My Project (1)\src\Main.dfy"""
        val windows = requireNotNull(
            DafnyDiagnosticParser.parse("$windowsPath(1,0): Error: an error"),
        )
        assertEquals(windowsPath, windows.path)
        assertEquals(SourcePosition(0, 0), windows.position)
        assertEquals("$windowsPath(1,0)".length, windows.locationEndOffset)

        val forwardSlashPath = "D:/work with space/src/Other (2).dfy"
        val forwardSlash = requireNotNull(
            DafnyDiagnosticParser.parse("$forwardSlashPath(7,8): Info: an info"),
        )
        assertEquals(forwardSlashPath, forwardSlash.path)
        assertEquals(SourcePosition(6, 8), forwardSlash.position)
    }

    fun testParserKeepsTheLeadingLocationWhenTheMessageMentionsAnotherLocation() {
        val location = "src/Main.dfy(1,0)"
        val match = requireNotNull(
            DafnyDiagnosticParser.parse("$location: Error: see src/Other.dfy(2,3): Info: details\r\n"),
        )

        assertEquals("src/Main.dfy", match.path)
        assertEquals(SourcePosition(0, 0), match.position)
        assertEquals(location.length, match.locationEndOffset)
    }

    fun testParserRejectsNonDiagnosticIncompleteAndOtherSeverityLines() {
        val rejectedLines = listOf(
            "src/Main.dfy(1,0): ordinary output",
            "src/Main.dfy(1,0): Fatal: message",
            "src/Main.dfy(1,0): Error",
            "src/Main.dfy(1,0): ",
            "src/Main.dfy(1,): Error: message",
            "src/Main.dfy(,0): Error: message",
            "src/Main.dfy(1): Error: message",
            "src/Main.dfy(1,0) Error: message",
            "(1,0): Error: message",
            "src/Main.dfy(0,0): Error: message",
            "src/Main.dfy(-1,0): Error: message",
            "src/Main.dfy(1,-1): Error: message",
            "src/Main.dfy(1,0): error: message",
            "src/Main.dfy(1,0): Errors: message",
            "src/Main.dfy(1,0): Related: message",
            "src/Main.dfy(1,0): Related location without a separator",
            "Verifying src/Main.dfy...",
            "  |",
            "3 | {",
            "  | ^",
            "2 |   ensures false",
            "Boogie program verifier finished with 1 verified, 1 error",
            "  [0.001 s]",
        )

        for (line in rejectedLines) {
            assertNull(line, DafnyDiagnosticParser.parse(line))
        }
    }

    fun testTestFailureParserMatchesFailureAndHaltedLinesWithLocationOffsets() {
        val indented = "\tT.dfy(16,2): expectation violation"
        val failure = requireNotNull(DafnyTestFailureParser.parse(indented))
        assertEquals("T.dfy", failure.path)
        assertEquals(SourcePosition(15, 2), failure.position)
        assertEquals(1, failure.locationStartOffset)
        assertEquals(indented.indexOf("T.dfy") + "T.dfy(16,2)".length, failure.locationEndOffset)

        val halted = "[Program halted] T.dfy(1,0): Test failures occurred: see above.\r\n"
        val program = requireNotNull(DafnyTestFailureParser.parse(halted))
        assertEquals("T.dfy", program.path)
        assertEquals(SourcePosition(0, 0), program.position)
        assertEquals(halted.indexOf("T.dfy"), program.locationStartOffset)
        assertEquals(halted.indexOf("T.dfy") + "T.dfy(1,0)".length, program.locationEndOffset)

        val spacedPath = "  src/My Project (2).dfy(7,8): custom failure text\n"
        val spaced = requireNotNull(DafnyTestFailureParser.parse(spacedPath))
        assertEquals("src/My Project (2).dfy", spaced.path)
        assertEquals(SourcePosition(6, 8), spaced.position)
        assertEquals(spacedPath.indexOf("src/"), spaced.locationStartOffset)

        val custom = requireNotNull(DafnyTestFailureParser.parse("\tT.dfy(2,2): custom failure text"))
        assertEquals("T.dfy", custom.path)
        assertEquals(SourcePosition(1, 2), custom.position)

        val haltedOther = requireNotNull(DafnyTestFailureParser.parse("[Program halted] T.dfy(1,0): Something else"))
        assertEquals("T.dfy", haltedOther.path)
        assertEquals(SourcePosition(0, 0), haltedOther.position)
    }

    fun testTestFailureParserRejectsUnrelatedLines() {
        val rejected = listOf(
            "T.dfy(16,2): expectation violation",
            "\tT.dfy(16,2):",
            "\tT.dfy(16,2):   ",
            "\tT.dfy(16,2) failure",
            "[Program halted] T.dfy(1,0):",
            "\tT.dfy(0,2): expectation violation",
            "\t(2): expectation violation",
        )

        for (line in rejected) {
            assertNull(line, DafnyTestFailureParser.parse(line))
        }
    }

    fun testFilterLinksTestFailureLocationsOnlyWhenTestFailuresAreEnabled() {
        val directory = tempDirectory("dafny test failures")
        val sourceContent = buildString { repeat(20) { append("// line ${it + 1}\n") } }
        val source = localFile(write(directory.resolve("T.dfy"), sourceContent))
        val line = "\tT.dfy(16,2): expectation violation"
        val halted = "[Program halted] T.dfy(1,0): Test failures occurred: see above.\n"

        val normalFilter = DafnyConsoleFilter(project, directory)
        assertNull(normalFilter.applyFilter(line, 300))
        assertNull(normalFilter.applyFilter(halted, 300))

        val customLine = "\tT.dfy(2,2): custom failure text"
        assertNull(normalFilter.applyFilter(customLine, 300))

        val testFilter = DafnyConsoleFilter(project, directory, matchTestFailures = true)
        val failureItem = requireNotNull(testFilter.applyFilter(line, 300)).resultItems.single()
        assertEquals(300 - line.length + 1, failureItem.highlightStartOffset)
        assertEquals(300 - line.length + 1 + "T.dfy(16,2)".length, failureItem.highlightEndOffset)
        assertDescriptorOpensAt(descriptorFrom(failureItem.hyperlinkInfo), source, 15, 2)

        val customItem = requireNotNull(testFilter.applyFilter(customLine, 300)).resultItems.single()
        assertEquals(300 - customLine.length + 1, customItem.highlightStartOffset)
        assertDescriptorOpensAt(descriptorFrom(customItem.hyperlinkInfo), source, 1, 2)

        val errorLine = "\tT.dfy(2,2): Error: custom failure"
        val errorItem = requireNotNull(testFilter.applyFilter(errorLine, 300)).resultItems.single()
        assertDescriptorOpensAt(descriptorFrom(errorItem.hyperlinkInfo), source, 1, 2)

        val haltedItem = requireNotNull(testFilter.applyFilter(halted, 400)).resultItems.single()
        val haltedLocationStart = halted.indexOf("T.dfy")
        assertEquals(400 - halted.length + haltedLocationStart, haltedItem.highlightStartOffset)
        assertEquals(400 - halted.length + haltedLocationStart + "T.dfy(1,0)".length, haltedItem.highlightEndOffset)
        assertDescriptorOpensAt(descriptorFrom(haltedItem.hyperlinkInfo), source, 0, 0)

        val diagnosticLine = "T.dfy(1,0): Error: failure\n"
        val diagnosticItem = requireNotNull(testFilter.applyFilter(diagnosticLine, diagnosticLine.length)).resultItems.single()
        assertDescriptorOpensAt(descriptorFrom(diagnosticItem.hyperlinkInfo), source, 0, 0)

        assertNull(testFilter.applyFilter("T.dfy(1,0): ordinary output", 0))
        assertNull(testFilter.applyFilter("src/Main.dfy(1,0): Fatal: failure", 0))
    }

    fun testFilterLinksAllDiagnosticKinds() {
        val directory = tempDirectory("dafny filter kinds ")
        val source = write(directory.resolve("src/Related.dfy"), RELATED_FIXTURE)
        val virtualFile = localFile(source)
        val filter = DafnyConsoleFilter(project, directory)

        for (kind in DIAGNOSTIC_KINDS) {
            val line = "src/Related.dfy(3,0): $kind message"
            val result = requireNotNull(filter.applyFilter(line, 500)) { line }
            val item = result.resultItems.single()

            assertEquals(500 - line.length, item.highlightStartOffset)
            assertEquals(500 - line.length + "src/Related.dfy(3,0)".length, item.highlightEndOffset)
            assertDescriptorOpensAt(descriptorFrom(item.hyperlinkInfo), virtualFile, 2, 0)
        }
    }

    fun testFilterLinksRelatedLocationWithoutAMessage() {
        val directory = tempDirectory("dafny related location")
        val source = localFile(write(directory.resolve("src/A.dfy"), "module M {}\n"))
        val location = "src/A.dfy(1,7)"
        val line = "$location: Related location\n"
        val filter = DafnyConsoleFilter(project, directory)

        val link = requireNotNull(filter.applyFilter(line, line.length)).resultItems.single()
        assertEquals(location.length, link.highlightEndOffset)
        assertDescriptorOpensAt(descriptorFrom(link.hyperlinkInfo), source, 0, 7)
    }

    fun testFilterLinksAFileCreatedAfterVfsListedItsDirectory() {
        val directory = tempDirectory("dafny generated source")
        val sourceDirectory = Files.createDirectory(directory.resolve("src"))
        assertEmpty(localFile(sourceDirectory).children)
        val source = write(sourceDirectory.resolve("Generated.dfy"), RELATED_FIXTURE)
        val fileSystem = LocalFileSystem.getInstance()
        assertNull(fileSystem.findFileByNioFile(source))
        val line = "src/Generated.dfy(2,10): Error: failure\n"
        val filter = DafnyConsoleFilter(project, directory)

        val result = ApplicationManager.getApplication().executeOnPooledThread<Filter.Result?> {
            ReadAction.compute<Filter.Result?, RuntimeException> {
                filter.applyFilter(line, line.length)
            }
        }.get(10, TimeUnit.SECONDS)
        val link = requireNotNull(requireNotNull(result).resultItems.single().hyperlinkInfo)
        assertNull(fileSystem.findFileByNioFile(source))

        val editorManager = FileEditorManager.getInstance(project)
        link.navigate(project)
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        val file = requireNotNull(fileSystem.findFileByNioFile(source))
        try {
            val editor = requireNotNull(editorManager.selectedTextEditor)
            assertEquals(file, editor.virtualFile)
            val offset = editor.caretModel.offset
            assertEquals("false", editor.document.text.substring(offset, offset + "false".length))
        } finally {
            editorManager.closeFile(file)
        }
    }

    fun testFilterResolvesRelativeAndAbsolutePathsWithSpacesAndParentheses() {
        val directory = tempDirectory("dafny console filter ")
        val source = write(directory.resolve("src with space/Related (copy).dfy"), RELATED_FIXTURE)
        val virtualFile = localFile(source)
        val filter = DafnyConsoleFilter(project, directory)

        val relativeLocation = "src with space/Related (copy).dfy(2,10)"
        val relativeLine = "$relativeLocation: Related location: related"
        val relative = requireNotNull(filter.applyFilter(relativeLine, relativeLine.length + 40)) { relativeLine }.resultItems.single()
        assertEquals(40, relative.highlightStartOffset)
        assertEquals(40 + relativeLocation.length, relative.highlightEndOffset)
        assertDescriptorOpensAt(descriptorFrom(relative.hyperlinkInfo), virtualFile, 1, 10)

        assertTrue(source.toString(), source.toString().contains(" "))
        val absoluteLine = "${source}(3,0): Error: failure"
        val absolute = requireNotNull(filter.applyFilter(absoluteLine, absoluteLine.length)) { absoluteLine }.resultItems.single()
        assertEquals(0, absolute.highlightStartOffset)
        assertEquals("${source}(3,0)".length, absolute.highlightEndOffset)
        assertDescriptorOpensAt(descriptorFrom(absolute.hyperlinkInfo), virtualFile, 2, 0)

        val parentLine = "src with space/../src with space/Related (copy).dfy(2,10): Error: parent path"
        val parent = requireNotNull(filter.applyFilter(parentLine, parentLine.length)).resultItems.single()
        assertDescriptorOpensAt(descriptorFrom(parent.hyperlinkInfo), virtualFile, 1, 10)
    }

    fun testFilterOpensUnopenedRelatedFixtureAtReportedLocations() {
        val directory = tempDirectory("dafny related fixture")
        val source = write(directory.resolve("src/Related.dfy"), RELATED_FIXTURE)
        val virtualFile = localFile(source)
        val filter = DafnyConsoleFilter(project, directory)

        val errorLine = "src/Related.dfy(3,0): Error: a postcondition could not be proved on this return path"
        val errorDescriptor = descriptorFrom(requireNotNull(filter.applyFilter(errorLine, errorLine.length)).resultItems.single().hyperlinkInfo)
        assertDescriptorOpensAt(errorDescriptor, virtualFile, 2, 0)

        val relatedLine = "src/Related.dfy(2,10): Related location: this is the postcondition that could not be proved"
        val relatedDescriptor = descriptorFrom(requireNotNull(filter.applyFilter(relatedLine, relatedLine.length)).resultItems.single().hyperlinkInfo)
        assertDescriptorOpensAt(relatedDescriptor, virtualFile, 1, 10)
        val document = requireNotNull(FileDocumentManager.getInstance().getDocument(virtualFile))
        val relatedOffset = relatedDescriptor.offset
        assertEquals("false", document.text.substring(relatedOffset, relatedOffset + 5))
    }

    fun testFilterDoesNotLinkOrdinaryOutputWithLocationSyntax() {
        val directory = tempDirectory("dafny ordinary output")
        write(directory.resolve("src/Main.dfy"), "method Main() {}\n")
        val filter = DafnyConsoleFilter(project, directory)

        val lines = listOf(
            "src/Main.dfy(1,0): ordinary output",
            "src/Main.dfy(1,0): Fatal: failure",
            "Verifying src/Main.dfy(1,0)...",
            "  |",
            "2 |   ensures false",
            "  | ^",
        )

        for (line in lines) {
            assertNull(line, filter.applyFilter(line, 0))
        }
    }

    fun testFilterDoesNotLinkMissingDeletedOrNonLocalPaths() {
        val directory = tempDirectory("dafny missing files")
        val deleted = write(directory.resolve("src/Deleted.dfy"), RELATED_FIXTURE)
        Files.delete(deleted)
        val filter = DafnyConsoleFilter(project, directory)

        val missingLines = listOf(
            "src/Missing.dfy(1,0): Error: missing",
            "src/Deleted.dfy(3,0): Error: deleted",
            "bad\u0000path.dfy(1,0): Error: invalid",
        )
        for (line in missingLines) {
            assertNull(line, filter.applyFilter(line, 0))
        }

        val nonLocalFile = LightVirtualFile("src/NonLocal.dfy", RELATED_FIXTURE)
        val nonLocalFilter = DafnyConsoleFilter(project, directory, DafnyFileResolver { nonLocalFile })
        assertNull(nonLocalFilter.applyFilter("src/NonLocal.dfy(3,0): Error: non-local", 0))
    }

    fun testOrdinaryLinesResolveNothingAndDiagnosticsResolveAtMostOnce() {
        val directory = tempDirectory("dafny console lookup count")
        val source = write(directory.resolve("src/Main.dfy"), RELATED_FIXTURE)
        val virtualFile = localFile(source)
        var calls = 0
        val resolver = DafnyFileResolver {
            calls++
            virtualFile
        }
        val filter = DafnyConsoleFilter(project, directory, resolver)
        val ordinaryLines = listOf(
            "Verifying src/Main.dfy...",
            "src/Main.dfy(1,0): ordinary output",
            "  |",
            "3 | {",
            "  | ^",
            "Boogie program verifier finished with 1 verified, 1 error",
        )

        for (i in 0 until 10_000) {
            val line = ordinaryLines[i % ordinaryLines.size] + if (i >= ordinaryLines.size) " $i" else ""
            assertNull(line, filter.applyFilter(line, i * 64))
        }
        assertEquals("Ordinary output performed file resolver calls", 0, calls)

        for (i in 0 until 100) {
            val before = calls
            val line = "src/Main.dfy(1,${i % 5}): ${DIAGNOSTIC_KINDS[i % DIAGNOSTIC_KINDS.size]} diagnostic $i"
            val result = requireNotNull(filter.applyFilter(line, line.length + i * 64)) { line }.resultItems.single()

            assertEquals("Resolver calls for diagnostic line: $line", 1, calls - before)
            assertNotNull(result.hyperlinkInfo)
        }
        assertEquals(100, calls)
    }

    private fun tempDirectory(prefix: String): Path =
        Files.createTempDirectory(prefix).toRealPath().also {
            VfsRootAccess.allowRootAccess(testRootDisposable, it.toString())
            directories.add(it)
        }

    private fun localFile(path: Path): VirtualFile =
        requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path))

    private fun write(path: Path, content: String): Path {
        Files.createDirectories(path.parent)
        return Files.writeString(path, content)
    }

    companion object {
        private val DIAGNOSTIC_KINDS = listOf("Error:", "Warning:", "Info:", "Related location:")
        private val RELATED_FIXTURE = """
            method PostconditionFailure()
              ensures false
            {
            }
        """.trimIndent() + "\n"
    }
}
