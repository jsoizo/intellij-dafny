package com.jsoizo.intellij.dafny.run

import com.intellij.execution.filters.FileHyperlinkInfo
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.vfs.VirtualFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

internal fun descriptorFrom(hyperlinkInfo: Any?): OpenFileDescriptor {
    val hyperlink = hyperlinkInfo as? FileHyperlinkInfo
        ?: throw AssertionError("Expected FileHyperlinkInfo, got $hyperlinkInfo")
    return requireNotNull(hyperlink.descriptor) { "FileHyperlinkInfo has no descriptor" }
}

internal fun assertDescriptorOpensAt(descriptor: OpenFileDescriptor, file: VirtualFile, line: Int, column: Int) {
    assertEquals(file, descriptor.file)
    val document = requireNotNull(FileDocumentManager.getInstance().getDocument(file))
    val offset = descriptor.offset
    assertTrue("Expected a valid document offset, got $offset", offset >= 0)
    assertEquals(line, document.getLineNumber(offset))
    assertEquals(column, offset - document.getLineStartOffset(line))
}
