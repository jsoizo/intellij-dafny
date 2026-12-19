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
        val editors = FileDocumentManager.getInstance().getFile(document)?.let { file ->
            FileEditorManager.getInstance(project).getEditors(file).filterIsInstance<TextEditor>().map { it.editor }
        }.orEmpty()
        val byLine = items.groupBy { it.position.line }
        inlays[uri] = editors.flatMap { editor ->
            byLine.mapNotNull { (line, lineItems) ->
                val offset = document.getLineEndOffset(line)
                val text = lineItems.joinToString("   ") { it.assumption }
                editor.inlayModel.addAfterLineEndElement(offset, true, CounterExampleRenderer(text))
            }
        }
    }

    fun clear(uri: DocumentUri) {
        inlays.remove(uri).orEmpty().forEach { if (it.isValid) it.dispose() }
    }
}

private class CounterExampleRenderer(private val text: String) : EditorCustomElementRenderer {
    override fun calcWidthInPixels(inlay: Inlay<*>): Int {
        val font = inlay.editor.colorsScheme.getFont(EditorFontType.PLAIN)
        return inlay.editor.contentComponent.getFontMetrics(font).stringWidth(text) + HORIZONTAL_PADDING * 2
    }

    override fun paint(inlay: Inlay<*>, g: Graphics, targetRegion: Rectangle, textAttributes: TextAttributes) {
        val editor = inlay.editor
        val font = editor.colorsScheme.getFont(EditorFontType.PLAIN)
        val metrics = editor.contentComponent.getFontMetrics(font)
        val oldFont = g.font
        g.font = font
        g.color = textAttributes.foregroundColor ?: editor.colorsScheme.defaultForeground
        g.drawString(text, targetRegion.x + HORIZONTAL_PADDING, targetRegion.y + (targetRegion.height - metrics.height) / 2 + metrics.ascent)
        g.font = oldFont
    }

    override fun toString(): String = text

    private companion object {
        const val HORIZONTAL_PADDING = 8
    }
}
