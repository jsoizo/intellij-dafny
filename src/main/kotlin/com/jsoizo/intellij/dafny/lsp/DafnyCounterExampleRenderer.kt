package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.EditorCustomElementRenderer
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import com.jsoizo.intellij.dafny.domain.DocumentUri
import java.awt.Graphics
import java.awt.Rectangle

internal class DafnyCounterExampleRenderer(private val project: Project) {
    private val inlays = mutableMapOf<DocumentUri, List<Inlay<*>>>()

    fun draw(uri: DocumentUri, document: Document, items: List<DafnyCounterExample>) {
        clear(uri)
        val file = FileDocumentManager.getInstance().getFile(document) ?: return
        val editors = FileEditorManager.getInstance(project).getEditors(file)
            .filterIsInstance<TextEditor>()
            .map { it.editor }
        val itemsByLine = items.groupBy { it.position.line }
        val created = editors.flatMap { editor ->
            itemsByLine.mapNotNull { (line, lineItems) ->
                if (line !in 0 until document.lineCount) return@mapNotNull null
                val text = lineItems.joinToString("   ") { it.assumption }
                editor.inlayModel.addAfterLineEndElement(
                    document.getLineEndOffset(line),
                    true,
                    CounterExampleRenderer(text),
                )
            }
        }
        if (created.isNotEmpty()) inlays[uri] = created
    }

    fun clear(uri: DocumentUri) {
        inlays.remove(uri).orEmpty().filter { it.isValid }.forEach { it.dispose() }
    }

    private class CounterExampleRenderer(private val text: String) : EditorCustomElementRenderer {
        override fun calcWidthInPixels(inlay: Inlay<*>): Int {
            val editor = inlay.editor
            val font = editor.colorsScheme.getFont(EditorFontType.PLAIN)
            return editor.contentComponent.getFontMetrics(font).stringWidth(text) + HORIZONTAL_PADDING * 2
        }

        override fun paint(inlay: Inlay<*>, graphics: Graphics, targetRegion: Rectangle, textAttributes: TextAttributes) {
            val editor = inlay.editor
            val font = editor.colorsScheme.getFont(EditorFontType.PLAIN)
            val metrics = graphics.getFontMetrics(font)
            val oldFont = graphics.font
            graphics.font = font
            graphics.color = textAttributes.foregroundColor ?: editor.colorsScheme.defaultForeground
            val baseline = targetRegion.y + (targetRegion.height - metrics.height) / 2 + metrics.ascent
            graphics.drawString(text, targetRegion.x + HORIZONTAL_PADDING, baseline)
            graphics.font = oldFont
        }

        override fun toString(): String = text

        private companion object {
            const val HORIZONTAL_PADDING = 8
        }
    }
}
