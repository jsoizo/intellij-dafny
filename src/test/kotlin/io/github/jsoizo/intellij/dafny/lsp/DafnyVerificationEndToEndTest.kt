package io.github.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.platform.lsp.api.LspClientManager
import com.intellij.testFramework.EdtTestUtil
import com.intellij.testFramework.builders.EmptyModuleFixtureBuilder
import com.intellij.testFramework.fixtures.CodeInsightFixtureTestCase
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import javax.swing.Icon

// Drives IntelliJ's own LSP client, which serves only local files inside the project content.
class DafnyVerificationEndToEndTest : CodeInsightFixtureTestCase<EmptyModuleFixtureBuilder<*>>() {
    override fun runInDispatchThread(): Boolean = false

    override fun setUp() {
        super.setUp()
        Files.createDirectories(Path.of(project.basePath!!))
        DafnySettings.getInstance(project).loadState(DafnySettingsState(executablePath = testDafny.toString()))
    }

    override fun tearDown() {
        try {
            LspClientManager.getInstance(project).stopClients(DafnyLspIntegrationProvider::class.java)
            DafnySettings.getInstance(project).loadState(DafnySettingsState())
        } finally {
            super.tearDown()
        }
    }

    fun testVerifyActionVerifiesOnlyTheMethodAtTheCaret() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("abs.dfy", TWO_METHODS) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }

        EdtTestUtil.runInEdtAndWait<Throwable> {
            myFixture.editor.caretModel.moveToLogicalPosition(LogicalPosition(3, 2))
            myFixture.testAction(DafnyVerifyMethodAction())
        }

        await("Abs to fail while Good stays stale") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.ERROR.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }
    }

    fun testVerifyActionWorksAfterAnUnsavedEdit() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("abs.dfy", TWO_METHODS) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }

        EdtTestUtil.runInEdtAndWait<Throwable> {
            WriteCommandAction.runWriteCommandAction(project) { myFixture.editor.document.insertString(0, "// edited\n") }
        }
        await("every method to be stale again on its new line") {
            gutterIcons().takeIf { it == mapOf(1 to DafnyVerificationStatus.STALE.icon, 7 to DafnyVerificationStatus.STALE.icon) }
        }
        EdtTestUtil.runInEdtAndWait<Throwable> {
            myFixture.editor.caretModel.moveToLogicalPosition(LogicalPosition(4, 2))
            myFixture.testAction(DafnyVerifyMethodAction())
        }

        await("Abs to fail while Good stays stale") {
            gutterIcons().takeIf { it == mapOf(1 to DafnyVerificationStatus.ERROR.icon, 7 to DafnyVerificationStatus.STALE.icon) }
        }
    }

    fun testClickingAGutterIconVerifiesThatMethod() {
        EdtTestUtil.runInEdtAndWait<Throwable> { myFixture.configureByText("my abs (1).dfy", TWO_METHODS) }
        await("every method to be stale after opening") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.STALE.icon) }
        }

        EdtTestUtil.runInEdtAndWait<Throwable> {
            myFixture.testAction(gutterMarksByLine(project, myFixture.editor.document).getValue(6).clickAction!!)
        }

        await("Good to pass while Abs stays stale") {
            gutterIcons().takeIf { it == mapOf(0 to DafnyVerificationStatus.STALE.icon, 6 to DafnyVerificationStatus.CORRECT.icon) }
        }
    }

    private fun gutterIcons(): Map<Int, Icon> = EdtTestUtil.runInEdtAndGet<Map<Int, Icon>, Throwable> {
        gutterMarksByLine(project, myFixture.editor.document).mapValues { it.value.icon }
    }

    private fun <T : Any> await(what: String, probe: () -> T?): T {
        val deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(2)
        while (System.nanoTime() < deadline) {
            probe()?.let { return it }
            Thread.sleep(50)
        }
        throw AssertionError("Timed out waiting for $what. Gutter icons: ${gutterIcons()}")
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
