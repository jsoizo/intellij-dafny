package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.Disposable
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.platform.lsp.api.LspServerNotificationsHandler
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.runInEdtAndGet
import com.intellij.testFramework.runInEdtAndWait
import com.jsoizo.intellij.dafny.domain.DafnyVerificationStatus
import com.jsoizo.intellij.dafny.highlighting.GHOST_CODE
import org.eclipse.lsp4j.ApplyWorkspaceEditParams
import org.eclipse.lsp4j.ApplyWorkspaceEditResponse
import org.eclipse.lsp4j.ConfigurationParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializedParams
import org.eclipse.lsp4j.LogTraceParams
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.ProgressParams
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.RegistrationParams
import org.eclipse.lsp4j.ShowDocumentParams
import org.eclipse.lsp4j.ShowDocumentResult
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.TextDocumentPositionParams
import org.eclipse.lsp4j.UnregistrationParams
import org.eclipse.lsp4j.WorkDoneProgressCreateParams
import org.eclipse.lsp4j.WorkspaceFolder
import org.eclipse.lsp4j.jsonrpc.Launcher
import org.eclipse.lsp4j.services.LanguageServer
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import javax.swing.Icon
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText

class DafnyVerificationServerTest : BasePlatformTestCase() {
    private lateinit var directory: Path
    private lateinit var server: LanguageServer
    private val lsp4jWarnings = CopyOnWriteArrayList<String>()

    override fun runInDispatchThread(): Boolean = false

    override fun setUp() {
        super.setUp()
        directory = createTempDirectory("dafny-verification").toRealPath()
        VfsRootAccess.allowRootAccess(testRootDisposable, directory.toString())
        DafnySettings.getInstance(project).loadState(DafnySettingsState(executablePath = testDafny.toString()))
        val lsp4jLogger = Logger.getLogger("org.eclipse.lsp4j.jsonrpc")
        val recorder = object : Handler() {
            override fun publish(record: LogRecord) {
                if (record.level.intValue() >= Level.WARNING.intValue()) lsp4jWarnings += record.message
            }

            override fun flush() = Unit

            override fun close() = Unit
        }
        lsp4jLogger.addHandler(recorder)
        Disposer.register(testRootDisposable, Disposable { lsp4jLogger.removeHandler(recorder) })
    }

    override fun tearDown() {
        try {
            DafnySettings.getInstance(project).loadState(DafnySettingsState())
        } finally {
            super.tearDown()
            if (::directory.isInitialized) directory.toFile().deleteRecursively()
        }
    }

    fun testRenameInvalidatesPendingAndAppliedNotifications() {
        val path = directory.resolve("before.dfy").also { it.writeText(TWO_METHODS) }
        val file = requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path))
        val descriptor = DafnyLspClientDescriptor(project)
        val client = DafnyLsp4jClient(IgnoringNotificationsHandler, descriptor)
        val valid = NamedVerifiable(Range(Position(0, 7), Position(0, 10)), 2)
        val invalid = NamedVerifiable(Range(Position(-1, 0), Position(0, 10)), 2)
        val params = SymbolStatusParams(file.uri, listOf(invalid, valid))
        runInEdtAndWait {
            val service = DafnyVerificationStatusService.getInstance(project)
            client.symbolStatus(params)
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
            assertEquals(0, service.verifiables(file).single().nameStart.line)

            client.symbolStatus(params)
            WriteCommandAction.runWriteCommandAction(project) { file.rename(this, "after.dfy") }
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
            WriteCommandAction.runWriteCommandAction(project) { file.rename(this, "before.dfy") }
            assertEmpty(service.verifiables(file))
        }
    }

    fun testSavingVerifiesEveryMethodAndShowsTheOutcome() {
        startServer()
        val file = openInEditor("abs.dfy", TWO_METHODS)
        awaitEveryMethodStale(file)

        server.textDocumentService.didSave(DidSaveTextDocumentParams(TextDocumentIdentifier(file.uri)))

        await("Abs to fail and Good to pass") {
            gutterIcons(file).takeIf { it == mapOf(0 to DafnyVerificationStatus.ERROR.icon, 6 to DafnyVerificationStatus.CORRECT.icon) }
        }
        assertEmpty(lsp4jWarnings)
    }

    fun testVerifyingAtANameStartVerifiesOnlyThatMethod() {
        startServer()
        val file = openInEditor("abs.dfy", TWO_METHODS)
        awaitEveryMethodStale(file)

        val started = (server as DafnyLanguageServer).verifySymbol(TextDocumentPositionParams(TextDocumentIdentifier(file.uri), Position(0, 7)))

        assertTrue(started.get(1, TimeUnit.MINUTES))
        await("Abs to fail while Good stays stale") {
            gutterIcons(file).takeIf { it == mapOf(0 to DafnyVerificationStatus.ERROR.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }
    }

    fun testVerifyingInsideABodyDoesNothing() {
        startServer()
        val file = openInEditor("abs.dfy", TWO_METHODS)
        awaitEveryMethodStale(file)

        val started = (server as DafnyLanguageServer).verifySymbol(TextDocumentPositionParams(TextDocumentIdentifier(file.uri), Position(3, 2)))

        assertFalse(started.get(1, TimeUnit.MINUTES))
    }

    fun testAGhostVariableIsMarkedAsGhostCode() {
        startServer()
        val file = openInEditor("ghost.dfy", "method M(x: int) returns (y: int)\n{\n  ghost var g := x;\n  y := x;\n}\n")

        val ghostLines = await("the ghost ranges") {
            runInEdtAndGet {
                val document = FileDocumentManager.getInstance().getDocument(file)!!
                DocumentMarkupModel.forDocument(document, project, true).allHighlighters
                    .filter { it.textAttributesKey == GHOST_CODE }
                    .map { document.getLineNumber(it.startOffset) }
            }.takeIf { it.isNotEmpty() }
        }
        assertEquals(listOf(2), ghostLines)
    }

    private fun awaitEveryMethodStale(file: VirtualFile) = await("every method to be stale after opening") {
        gutterIcons(file).takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
    }

    private fun startServer() {
        val descriptor = DafnyLspClientDescriptor(project)
        val process = descriptor.createCommandLine()
            .withWorkDirectory(directory.toString())
            .toProcessBuilder()
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val launcher = Launcher.Builder<LanguageServer>()
            .setLocalService(descriptor.createLsp4jClient(IgnoringNotificationsHandler))
            .setRemoteInterface(descriptor.lsp4jServerClass)
            .setInput(process.inputStream)
            .setOutput(process.outputStream)
            .create()
        launcher.startListening()
        server = launcher.remoteProxy
        Disposer.register(testRootDisposable, Disposable {
            try {
                server.shutdown().get(30, TimeUnit.SECONDS)
                server.exit()
            } finally {
                process.descendants().forEach { it.destroyForcibly() }
                process.destroyForcibly().waitFor(30, TimeUnit.SECONDS)
            }
        })
        val params = InitializeParams().apply {
            processId = ProcessHandle.current().pid().toInt()
            workspaceFolders = listOf(WorkspaceFolder(directory.toUri().toString(), directory.fileName.toString()))
            capabilities = descriptor.clientCapabilities
        }
        server.initialize(params).get(2, TimeUnit.MINUTES)
        server.initialized(InitializedParams())
    }

    private fun openInEditor(name: String, text: String): VirtualFile {
        val path = directory.resolve(name).also { it.writeText(text) }
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)!!
        runInEdtAndWait { myFixture.openFileInEditor(file) }
        val languageId = DafnyLspClientDescriptor(project).getLanguageId(file)
        server.textDocumentService.didOpen(DidOpenTextDocumentParams(TextDocumentItem(file.uri, languageId, 1, path.readText())))
        return file
    }

    private val VirtualFile.uri: String get() = DafnyLspClientDescriptor(project).getFileUri(this)

    private fun gutterIcons(file: VirtualFile): Map<Int, Icon> = runInEdtAndGet {
        gutterMarksByLine(project, FileDocumentManager.getInstance().getDocument(file)!!).mapValues { it.value.icon }
    }

    private fun <T : Any> await(what: String, probe: () -> T?): T {
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(2)
        while (System.nanoTime() < deadline) {
            probe()?.let { return it }
            Thread.sleep(50)
        }
        throw AssertionError("Timed out waiting for $what")
    }

    private companion object {
        val TWO_METHODS = """
            method Abs(x: int) returns (y: int)
              ensures y >= 0
            {
              y := x;
            }

            method Good(x: int) returns (y: int)
              ensures y == x
            {
              y := x;
            }
        """.trimIndent()
    }
}

fun gutterMarksByLine(project: Project, document: Document): Map<Int, GutterIconRenderer> =
    DocumentMarkupModel.forDocument(document, project, true).allHighlighters
        .filter { it.isValid }
        .mapNotNull { highlighter -> highlighter.gutterIconRenderer?.let { document.getLineNumber(highlighter.startOffset) to it } }
        .toMap()

object IgnoringNotificationsHandler : LspServerNotificationsHandler {
    override fun applyEdit(params: ApplyWorkspaceEditParams): CompletableFuture<ApplyWorkspaceEditResponse> =
        CompletableFuture.completedFuture(ApplyWorkspaceEditResponse(false))

    override fun registerCapability(params: RegistrationParams): CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    override fun unregisterCapability(params: UnregistrationParams): CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    override fun telemetryEvent(`object`: Any) = Unit

    override fun publishDiagnostics(params: PublishDiagnosticsParams) = Unit

    override fun showMessage(params: MessageParams) = Unit

    override fun showMessageRequest(params: ShowMessageRequestParams): CompletableFuture<MessageActionItem> =
        CompletableFuture.completedFuture(null)

    override fun showDocument(params: ShowDocumentParams): CompletableFuture<ShowDocumentResult> =
        CompletableFuture.completedFuture(ShowDocumentResult(false))

    override fun logMessage(params: MessageParams) = Unit

    override fun workspaceFolders(): CompletableFuture<List<WorkspaceFolder>> = CompletableFuture.completedFuture(emptyList())

    override fun configuration(params: ConfigurationParams): CompletableFuture<List<Any?>> =
        CompletableFuture.completedFuture(params.items.map { null })

    override fun createProgress(params: WorkDoneProgressCreateParams): CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    override fun notifyProgress(params: ProgressParams) = Unit

    override fun logTrace(params: LogTraceParams) = Unit

    override fun refreshSemanticTokens(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    override fun refreshCodeLenses(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    override fun refreshInlayHints(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    override fun refreshInlineValues(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    override fun refreshDiagnostics(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
}
