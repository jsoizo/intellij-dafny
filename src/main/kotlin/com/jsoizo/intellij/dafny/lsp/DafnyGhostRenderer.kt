package com.jsoizo.intellij.dafny.lsp

import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.jsoizo.intellij.dafny.domain.GhostSnapshot
import com.jsoizo.intellij.dafny.domain.SourcePosition
import com.jsoizo.intellij.dafny.highlighting.GHOST_CODE

internal class DafnyGhostRenderer(private val project: Project) {
    fun reopen(document: Document, snapshot: GhostSnapshot?) {
        // Existing highlighters have already followed edits since this snapshot arrived.
        if (DocumentMarkupModel.forDocument(document, project, false)?.getUserData(DRAWN_SNAPSHOT) !== snapshot?.identity) {
            draw(document, snapshot)
        }
    }

    fun draw(document: Document, snapshot: GhostSnapshot?) {
        clear(document)
        if (snapshot == null) return
        val markup = DocumentMarkupModel.forDocument(document, project, true)
        markup.putUserData(DRAWN_SNAPSHOT, snapshot.identity)
        snapshot.ranges.forEach { range ->
            val start = document.offsetOf(range.start) ?: return@forEach
            val end = document.offsetOf(range.end) ?: return@forEach
            markup.addRangeHighlighter(GHOST_CODE, start, end, HighlighterLayer.ADDITIONAL_SYNTAX, HighlighterTargetArea.EXACT_RANGE)
        }
    }

    fun clear(document: Document) {
        val markup = DocumentMarkupModel.forDocument(document, project, false) ?: return
        markup.removeHighlighters { it.textAttributesKey == GHOST_CODE }
        markup.putUserData(DRAWN_SNAPSHOT, null)
    }
}

private val DRAWN_SNAPSHOT = Key.create<GhostSnapshot.Identity>("dafny.ghost.drawnSnapshot")

private fun Document.offsetOf(position: SourcePosition): Int? {
    if (position.line >= lineCount) return null
    val start = getLineStartOffset(position.line)
    return start + position.character.coerceAtMost(getLineEndOffset(position.line) - start)
}
