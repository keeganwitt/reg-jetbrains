package com.keeganwitt.reg

import com.intellij.codeInsight.editorActions.QuoteHandler
import com.intellij.lang.ASTNode
import com.intellij.lang.BracePair
import com.intellij.lang.Commenter
import com.intellij.lang.PairedBraceMatcher
import com.intellij.lang.folding.FoldingBuilderEx
import com.intellij.lang.folding.FoldingDescriptor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.highlighter.HighlighterIterator
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.tree.IElementType
import com.intellij.spellchecker.tokenizer.SpellcheckingStrategy
import com.intellij.spellchecker.tokenizer.Tokenizer
import com.intellij.ui.breadcrumbs.BreadcrumbsProvider

class RegCommenter : Commenter {
    override fun getLineCommentPrefix() = ";"
    override fun getBlockCommentPrefix(): String? = null
    override fun getBlockCommentSuffix(): String? = null
    override fun getCommentedBlockCommentPrefix(): String? = null
    override fun getCommentedBlockCommentSuffix(): String? = null
}

class RegBraceMatcher : PairedBraceMatcher {
    override fun getPairs() = arrayOf(BracePair(RegTokens.LEFT_BRACKET, RegTokens.RIGHT_BRACKET, false))
    override fun isPairedBracesAllowedBeforeType(lbraceType: IElementType, contextType: IElementType?) = true
    override fun getCodeConstructStart(file: PsiFile, openingBraceOffset: Int) = openingBraceOffset
}

class RegQuoteHandler : QuoteHandler {
    override fun isClosingQuote(iterator: HighlighterIterator, offset: Int): Boolean {
        val type = iterator.tokenType
        return (type == RegTokens.NAME_QUOTE || type == RegTokens.VALUE_QUOTE) && !isOpening(iterator)
    }

    override fun isOpeningQuote(iterator: HighlighterIterator, offset: Int): Boolean {
        val type = iterator.tokenType
        return (type == RegTokens.NAME_QUOTE || type == RegTokens.VALUE_QUOTE) && isOpening(iterator)
    }

    override fun hasNonClosedLiteral(editor: Editor, iterator: HighlighterIterator, offset: Int): Boolean {
        val type = iterator.tokenType
        var count = 0
        while (!iterator.atEnd() && iterator.tokenType != RegTokens.NEWLINE) {
            if (iterator.tokenType == type) count++
            iterator.advance()
        }
        return count % 2 == 1
    }

    override fun isInsideLiteral(iterator: HighlighterIterator): Boolean =
        iterator.tokenType in listOf(RegTokens.NAME, RegTokens.STRING, RegTokens.ESCAPE)

    private fun isOpening(iterator: HighlighterIterator): Boolean {
        val type = iterator.tokenType
        if (iterator.start == 0) return true
        iterator.retreat()
        val prev = iterator.tokenType
        iterator.advance()
        return if (type == RegTokens.NAME_QUOTE) prev !in listOf(RegTokens.NAME, RegTokens.ESCAPE, RegTokens.NAME_QUOTE)
        else prev !in listOf(RegTokens.STRING, RegTokens.ESCAPE, RegTokens.VALUE_QUOTE)
    }
}

class RegFoldingBuilder : FoldingBuilderEx(), DumbAware {
    override fun buildFoldRegions(root: PsiElement, document: Document, quick: Boolean): Array<FoldingDescriptor> {
        if (root !is RegFile) return FoldingDescriptor.EMPTY_ARRAY
        val descriptors = mutableListOf<FoldingDescriptor>()
        for (child in root.children) {
            when (child) {
                is RegSection -> {
                    val entries = child.entries
                    if (entries.isEmpty()) continue
                    val headerEnd = child.node.findChildByType(RegTokens.RIGHT_BRACKET)?.let { it.startOffset + it.textLength }
                        ?: trimNewlineEnd(child)
                    val lastEntryEnd = trimNewlineEnd(entries.last())
                    if (lastEntryEnd > headerEnd) {
                        val label = " ... (${entries.size} ${if (entries.size == 1) "value" else "values"})"
                        descriptors += FoldingDescriptor(child.node, TextRange(headerEnd, lastEntryEnd), null, label)
                    }
                }
                is RegEntry -> {
                    val values = child.valueTokens
                    val first = values.firstOrNull() ?: continue
                    if (first.elementType != RegTokens.HEX_TYPE) continue
                    if (values.none { it.elementType == RegTokens.CONTINUATION }) continue
                    val start = first.startOffset + first.textLength
                    val end = values.last().startOffset + values.last().textLength
                    if (end > start) {
                        val placeholder = child.valueInfo()?.preview?.let { RegValueDecoder.bounded(it) } ?: "..."
                        descriptors += FoldingDescriptor(child.node, TextRange(start, end), null, placeholder)
                    }
                }
            }
        }
        return descriptors.toTypedArray()
    }

    override fun getPlaceholderText(node: ASTNode) = "..."
    override fun isCollapsedByDefault(node: ASTNode) = false

    private fun trimNewlineEnd(element: PsiElement): Int {
        val text = element.text
        var length = text.length
        while (length > 0 && (text[length - 1] == '\n' || text[length - 1] == '\r')) length--
        return element.textRange.startOffset + length
    }
}

class RegBreadcrumbsProvider : BreadcrumbsProvider {
    override fun getLanguages() = arrayOf(RegLanguage)
    override fun acceptElement(element: PsiElement) = element is RegSection || element is RegEntry
    override fun getElementInfo(element: PsiElement): String = when (element) {
        is RegSection -> (if (element.deleted) "-" else "") + element.path
        is RegEntry -> element.valueName
        else -> ""
    }
    override fun getParent(element: PsiElement): PsiElement? = when (element) {
        is RegEntry -> generateSequence(element.prevSibling) { it.prevSibling }.firstOrNull { it is RegSection }
        else -> null
    }
}

class RegSpellcheckingStrategy : SpellcheckingStrategy(), DumbAware {
    override fun getTokenizer(element: PsiElement): Tokenizer<*> = when (element.node?.elementType) {
        RegTokens.COMMENT, RegTokens.STRING, RegTokens.NAME -> TEXT_TOKENIZER
        else -> EMPTY_TOKENIZER
    }
}
