package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.editor.EditorCustomElementRenderer
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.jsoizo.intellij.dafny.domain.CounterExampleTrace
import java.awt.Graphics
import java.awt.Rectangle

internal class DafnyCounterExampleRenderer(private val project: Project) {
    fun draw(file: VirtualFile, trace: CounterExampleTrace) {
        clear(file)
        val byLine = trace.items.groupBy { it.position.line }
        for (editor in editors(file)) {
            for ((line, items) in byLine) {
                val text = items.joinToString("   ") { it.assumption }
                editor.inlayModel.addAfterLineEndElement(
                    editor.document.getLineEndOffset(line),
                    true,
                    CounterExampleRenderer(text),
                )
            }
        }
    }

    fun clear(file: VirtualFile) {
        for (editor in editors(file)) {
            editor.inlayModel.getAfterLineEndElementsInRange(0, editor.document.textLength)
                .filter { it.renderer is CounterExampleRenderer }
                .forEach { it.dispose() }
        }
    }

    private fun editors(file: VirtualFile) = FileEditorManager.getInstance(project).getEditors(file)
        .filterIsInstance<TextEditor>()
        .map { it.editor }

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
