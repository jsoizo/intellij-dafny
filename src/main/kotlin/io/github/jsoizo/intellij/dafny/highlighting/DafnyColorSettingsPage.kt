package io.github.jsoizo.intellij.dafny.highlighting

import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.ColorSettingsPage
import io.github.jsoizo.intellij.dafny.DafnyFileType

class DafnyColorSettingsPage : ColorSettingsPage {
    override fun getDisplayName() = "Dafny"
    override fun getIcon() = DafnyFileType.icon
    override fun getHighlighter() = DafnySyntaxHighlighter()
    override fun getAdditionalHighlightingTagToDescriptorMap(): Map<String, TextAttributesKey> = mapOf("ghost" to GHOST_CODE)
    override fun getColorDescriptors(): Array<ColorDescriptor> = ColorDescriptor.EMPTY_ARRAY
    override fun getAttributeDescriptors(): Array<AttributesDescriptor> =
        (TOKEN_COLORS.values.distinct().map { AttributesDescriptor(it.displayName, it.key) } +
            AttributesDescriptor("Ghost code", GHOST_CODE)).toTypedArray()

    override fun getDemoText(): String =
        javaClass.getResource("/colorSettingsPage/demo.dfy")!!.readText()
}
