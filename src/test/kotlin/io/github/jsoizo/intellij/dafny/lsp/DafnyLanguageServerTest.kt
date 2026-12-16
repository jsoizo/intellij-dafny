package io.github.jsoizo.intellij.dafny.lsp

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.intellij.openapi.Disposable
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import org.eclipse.lsp4j.ConfigurationParams
import org.eclipse.lsp4j.Diagnostic
import org.eclipse.lsp4j.DiagnosticSeverity
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.InitializedParams
import org.eclipse.lsp4j.MessageActionItem
import org.eclipse.lsp4j.MessageParams
import org.eclipse.lsp4j.ProgressParams
import org.eclipse.lsp4j.PublishDiagnosticsParams
import org.eclipse.lsp4j.Registration
import org.eclipse.lsp4j.RegistrationParams
import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.ShowMessageRequestParams
import org.eclipse.lsp4j.TextDocumentContentChangeEvent
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.UnregistrationParams
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier
import org.eclipse.lsp4j.WorkDoneProgressCreateParams
import org.eclipse.lsp4j.WorkspaceFolder
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification
import org.eclipse.lsp4j.launch.LSPLauncher
import org.eclipse.lsp4j.services.LanguageClient
import org.eclipse.lsp4j.services.LanguageServer
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText

class DafnyLanguageServerTest : BasePlatformTestCase() {
    private val directory: Path by lazy { createTempDirectory("dafny-server").toRealPath() }
    private val client = RecordingClient()

    override fun runInDispatchThread(): Boolean = false

    override fun setUp() {
        super.setUp()
        DafnySettings.getInstance(project).loadState(DafnySettingsState(executablePath = testDafny.toString()))
    }

    override fun tearDown() {
        try {
            DafnySettings.getInstance(project).loadState(DafnySettingsState())
        } finally {
            super.tearDown()
            directory.toFile().deleteRecursively()
        }
    }

    fun testServerOffersTheFeaturesThePluginUses() {
        val capabilities = startServer().capabilities
        val static = mapOf<String, (ServerCapabilities) -> Boolean>(
            "textDocument/hover" to { it.hoverProvider.isOn() },
            "textDocument/definition" to { it.definitionProvider.isOn() },
            "textDocument/references" to { it.referencesProvider.isOn() },
            "textDocument/completion" to { it.completionProvider != null },
            "textDocument/documentSymbol" to { it.documentSymbolProvider.isOn() },
            "textDocument/rename" to { it.renameProvider.isOn() },
            "textDocument/formatting" to { it.documentFormattingProvider.isOn() },
            "textDocument/signatureHelp" to { it.signatureHelpProvider != null },
        )

        for ((method, isStatic) in static) {
            await("the server to offer $method") {
                method.takeIf { isStatic(capabilities) || client.registrations.any { it.method == method } }
            }
        }
    }

    fun testResolutionErrorIsReported() {
        val server = startServer()
        val file = write("resolution.dfy", "method M() {\n  var x: int := y;\n}\n")

        server.open(file)

        val error = await("a resolution error") { diagnosticsFor(file).firstOrNull { it.severity == DiagnosticSeverity.Error } }
        assertEquals(error.toString(), 1, error.range.start.line)
    }

    fun testVerificationWaitsForSaveByDefault() {
        val server = startServer()
        val file = write("abs.dfy", FAILING_POSTCONDITION)

        server.open(file)

        val statuses = await("the symbol status after opening") { symbolStatusesFor(file).lastOrNull { it.isNotEmpty() } }
        assertEquals("every method is stale, so nothing is verified", listOf(STALE), statuses.distinct())
        assertNull(diagnosticsFor(file).firstOrNull { it.isFailedPostcondition() })

        server.languageServer.textDocumentService.didSave(DidSaveTextDocumentParams(TextDocumentIdentifier(file.uri), file.readText()))

        await("the failed postcondition after saving") { diagnosticsFor(file).firstOrNull { it.isFailedPostcondition() } }
    }

    fun testVerificationOnChangeStartsWhenTheFileOpens() {
        DafnySettings.getInstance(project).update { it.copy(verifyOn = DafnyVerifyOn.CHANGE) }
        val server = startServer()
        val file = write("abs.dfy", FAILING_POSTCONDITION)

        server.open(file)

        await("the failed postcondition without saving") { diagnosticsFor(file).firstOrNull { it.isFailedPostcondition() } }
    }

    // The .dfy stays closed: Dafny 4.11 does not apply a dfyconfig.toml change that arrives right after a project file opens.
    fun testUnsavedDfyconfigEditsChangeTheDiagnostics() {
        val config = write("dfyconfig.toml", "[options]\n")
        val source = write("shadow.dfy", "method M() {\n  var x := 1;\n  if true {\n    var x := 2;\n  }\n}\n")
        val server = startServer()

        server.open(config)
        await("the project summary on dfyconfig.toml") { diagnosticsFor(config).firstOrNull() }
        assertNull(diagnosticsFor(source).firstOrNull { it.isShadowingWarning() })

        server.languageServer.textDocumentService.didChange(
            DidChangeTextDocumentParams(
                VersionedTextDocumentIdentifier(config.uri, 2),
                listOf(TextDocumentContentChangeEvent("[options]\nwarn-shadowing = true\n")),
            )
        )

        await("the shadowing warning that only the unsaved dfyconfig.toml enables") {
            diagnosticsFor(source).firstOrNull { it.isShadowingWarning() }
        }
    }

    @Suppress("DEPRECATION") // IntelliJ also sends rootUri.
    private fun startServer(): StartedServer {
        val descriptor = DafnyLspClientDescriptor(project)
        val process = descriptor.createCommandLine()
            .withWorkDirectory(directory.toString())
            .toProcessBuilder()
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val launcher = LSPLauncher.createClientLauncher(client, process.inputStream, process.outputStream)
        launcher.startListening()
        val server = launcher.remoteProxy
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
            rootUri = directory.toUri().toString()
            workspaceFolders = listOf(WorkspaceFolder(rootUri, directory.fileName.toString()))
            capabilities = descriptor.clientCapabilities
        }
        val result = server.initialize(params).get(2, TimeUnit.MINUTES)
        server.initialized(InitializedParams())
        return StartedServer(server, result.capabilities)
    }

    private fun write(name: String, text: String): Path = directory.resolve(name).also { it.writeText(text) }

    private fun StartedServer.open(file: Path) {
        val languageId = DafnyLspClientDescriptor(project).getLanguageId(LightVirtualFile(file.fileName.toString()))
        languageServer.textDocumentService.didOpen(DidOpenTextDocumentParams(TextDocumentItem(file.uri, languageId, 1, file.readText())))
    }

    private fun diagnosticsFor(file: Path): List<Diagnostic> =
        client.diagnostics.filter { Path.of(URI(it.uri)) == file }.flatMap { it.diagnostics }

    private fun symbolStatusesFor(file: Path): List<List<Int>> =
        client.symbolStatuses
            .filter { Path.of(URI(it["uri"].asString)) == file }
            .map { status -> status.getAsJsonArray("namedVerifiables").map { it.asJsonObject["status"].asInt } }

    private fun <T : Any> await(what: String, probe: () -> T?): T {
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(2)
        while (System.nanoTime() < deadline) {
            probe()?.let { return it }
            Thread.sleep(50)
        }
        throw AssertionError("Timed out waiting for $what. Diagnostics: ${client.diagnostics}")
    }

    private companion object {
        const val STALE = 0

        val FAILING_POSTCONDITION = """
            method Abs(x: int) returns (y: int)
              ensures y >= 0
            {
              y := x;
            }
        """.trimIndent()

        val Path.uri: String get() = toUri().toString()

        fun Either<Boolean, *>?.isOn(): Boolean = this != null && (isRight || left)

        fun Diagnostic.isFailedPostcondition(): Boolean =
            severity == DiagnosticSeverity.Error && message.contains("postcondition could not be proved")

        fun Diagnostic.isShadowingWarning(): Boolean =
            severity == DiagnosticSeverity.Warning && message.contains("Shadowed local-variable name: x")
    }
}

private class StartedServer(val languageServer: LanguageServer, val capabilities: ServerCapabilities)

class RecordingClient : LanguageClient {
    val diagnostics = CopyOnWriteArrayList<PublishDiagnosticsParams>()
    val symbolStatuses = CopyOnWriteArrayList<JsonObject>()
    val registrations = CopyOnWriteArrayList<Registration>()

    override fun publishDiagnostics(diagnostics: PublishDiagnosticsParams) {
        this.diagnostics += diagnostics
    }

    @JsonNotification("dafny/textDocument/symbolStatus")
    fun symbolStatus(params: JsonObject) {
        symbolStatuses += params
    }

    @JsonNotification("dafny/compilation/status")
    fun compilationStatus(params: JsonObject) = Unit

    @JsonNotification("serverStarted")
    fun serverStarted(params: JsonElement) = Unit

    @JsonNotification("dafnyLanguageServerVersionReceived")
    fun versionReceived(params: JsonElement) = Unit

    override fun telemetryEvent(`object`: Any?) = Unit

    override fun showMessage(messageParams: MessageParams) = Unit

    override fun showMessageRequest(requestParams: ShowMessageRequestParams): CompletableFuture<MessageActionItem> =
        CompletableFuture.completedFuture(null)

    override fun logMessage(message: MessageParams) = Unit

    override fun registerCapability(params: RegistrationParams): CompletableFuture<Void> {
        registrations += params.registrations
        return CompletableFuture.completedFuture(null)
    }

    override fun unregisterCapability(params: UnregistrationParams): CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    override fun createProgress(params: WorkDoneProgressCreateParams): CompletableFuture<Void> = CompletableFuture.completedFuture(null)

    override fun notifyProgress(params: ProgressParams) = Unit

    override fun configuration(configurationParams: ConfigurationParams): CompletableFuture<List<Any?>> =
        CompletableFuture.completedFuture(configurationParams.items.map { null })
}
