package com.jsoizo.intellij.dafny.lsp

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.ui.AnimatedIcon
import com.jsoizo.intellij.dafny.domain.DafnyVerifiable
import com.jsoizo.intellij.dafny.domain.DafnyVerificationStatus
import com.jsoizo.intellij.dafny.domain.DocumentUri
import javax.swing.Icon

internal class DafnyVerificationRenderer(private val project: Project) {
    fun draw(document: Document, uri: DocumentUri, verifiables: List<DafnyVerifiable>) {
        clear(document)
        if (verifiables.isEmpty()) return
        val markup = DocumentMarkupModel.forDocument(document, project, true)
        verifiables.filter { it.nameStart.line < document.lineCount }.forEach {
            markup.addLineHighlighter(it.nameStart.line, HighlighterLayer.FIRST, null).gutterIconRenderer = DafnyStatusIcon(uri, it)
        }
    }

    fun clear(document: Document) {
        DocumentMarkupModel.forDocument(document, project, false)?.removeHighlighters { it.gutterIconRenderer is DafnyStatusIcon }
    }
}

internal val DafnyVerificationStatus.icon: Icon
    get() = when (this) {
        DafnyVerificationStatus.STALE -> AllIcons.RunConfigurations.TestState.Run
        DafnyVerificationStatus.QUEUED -> AllIcons.RunConfigurations.TestPaused
        DafnyVerificationStatus.RUNNING -> AnimatedIcon.Default.INSTANCE
        DafnyVerificationStatus.ERROR -> AllIcons.RunConfigurations.TestState.Red2
        DafnyVerificationStatus.CORRECT -> AllIcons.RunConfigurations.TestState.Green2
    }

internal data class DafnyStatusIcon(val uri: DocumentUri, val verifiable: DafnyVerifiable) : GutterIconRenderer() {
    override fun getIcon(): Icon = verifiable.status.icon

    override fun getTooltipText(): String = verifiable.status.tooltip

    override fun isNavigateAction(): Boolean = true

    override fun getClickAction(): AnAction = DumbAwareAction.create { e ->
        e.project?.let { sendSymbolRequest(it, uri, verifiable.nameStart, DafnyLanguageServer::verifySymbol) }
    }
}

internal val DafnyVerificationStatus.tooltip: String
    get() = when (this) {
        DafnyVerificationStatus.STALE -> "Not verified since the last change"
        DafnyVerificationStatus.QUEUED -> "Waiting to be verified"
        DafnyVerificationStatus.RUNNING -> "Verifying"
        DafnyVerificationStatus.ERROR -> "Verification failed"
        DafnyVerificationStatus.CORRECT -> "Verified"
    }
