package com.keeganwitt.reg

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemHighlightType
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import java.math.BigInteger
import java.util.Locale

class RegKeyPathInspection : LocalInspectionTool() {
    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean) = object : PsiElementVisitor() {
        override fun visitElement(element: PsiElement) {
            val section = element as? RegSection ?: return
            if (PsiTreeUtil.hasErrorElements(section)) return
            val pathNode = section.node.findChildByType(RegTokens.PATH) ?: return
            val path = pathNode.text
            val range = TextRange(pathNode.startOffset - section.textRange.startOffset,
                pathNode.startOffset + pathNode.textLength - section.textRange.startOffset)
            val root = path.substringBefore('\\').uppercase(Locale.ROOT)
            if (root !in RegCompletionContributor.ROOTS) {
                val hint = SHORTHANDS[root]?.let { " (use $it instead)" } ?: ""
                holder.registerProblem(section, "Unknown Registry root '$root'$hint",
                    ProblemHighlightType.GENERIC_ERROR_OR_WARNING, range)
                return
            }
            if (path.endsWith('\\')) {
                holder.registerProblem(section, "Registry key path has a trailing backslash",
                    ProblemHighlightType.GENERIC_ERROR_OR_WARNING, range)
            } else if ("\\\\" in path) {
                holder.registerProblem(section, "Registry key path contains an empty segment",
                    ProblemHighlightType.GENERIC_ERROR_OR_WARNING, range)
            }
        }
    }

    companion object {
        private val SHORTHANDS = mapOf(
            "HKCR" to "HKEY_CLASSES_ROOT",
            "HKCU" to "HKEY_CURRENT_USER",
            "HKLM" to "HKEY_LOCAL_MACHINE",
            "HKU" to "HKEY_USERS",
            "HKCC" to "HKEY_CURRENT_CONFIG",
        )
    }
}

class RegDuplicateEntryInspection : LocalInspectionTool() {
    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean) = object : PsiElementVisitor() {
        override fun visitFile(file: PsiFile) {
            if (file !is RegFile) return
            val activeSections = mutableSetOf<String>()
            for (child in file.children) {
                if (child !is RegSection || PsiTreeUtil.hasErrorElements(child)) continue
                val key = child.path.uppercase(Locale.ROOT)
                if (child.deleted) {
                    activeSections.remove(key)
                    for (entry in child.entries) {
                        if (!entry.valid) continue
                        holder.registerProblem(entry, "Value entry appears under a deleted key section",
                            ProblemHighlightType.GENERIC_ERROR_OR_WARNING)
                    }
                    continue
                }
                if (!activeSections.add(key)) {
                    val pathNode = child.node.findChildByType(RegTokens.PATH)
                    val range = pathNode?.let {
                        TextRange(it.startOffset - child.textRange.startOffset,
                            it.startOffset + it.textLength - child.textRange.startOffset)
                    }
                    holder.registerProblem(child, "Duplicate Registry key section '${child.path}'",
                        ProblemHighlightType.GENERIC_ERROR_OR_WARNING, range)
                }
                val seenNames = mutableSetOf<String>()
                for (entry in child.entries) {
                    if (!entry.valid) continue
                    val normalized = normalizedValueName(entry) ?: continue
                    if (!seenNames.add(normalized)) {
                        val nameTokens = entry.tokens.takeWhile { it.elementType != RegTokens.EQUALS }
                        val range = if (nameTokens.isNotEmpty()) {
                            val start = nameTokens.first().startOffset - entry.textRange.startOffset
                            val end = nameTokens.last().startOffset + nameTokens.last().textLength - entry.textRange.startOffset
                            TextRange(start, end)
                        } else null
                        holder.registerProblem(entry, "Duplicate value '${entry.valueName}' in section",
                            ProblemHighlightType.GENERIC_ERROR_OR_WARNING, range)
                    }
                }
            }
        }
    }

    private fun normalizedValueName(entry: RegEntry): String? {
        val nameTokens = entry.tokens.takeWhile { it.elementType != RegTokens.EQUALS }
        if (nameTokens.any { it.elementType == RegTokens.DEFAULT }) return ""
        return entry.valueName.let { if (it == "\"\"") "" else it.uppercase(Locale.ROOT) }
    }
}

class RegCompatibilityInspection : LocalInspectionTool() {
    override fun buildVisitor(holder: ProblemsHolder, isOnTheFly: Boolean) = object : PsiElementVisitor() {
        override fun visitFile(file: PsiFile) {
            if (file !is RegFile) return
            val headerNode = file.node.findChildByType(RegTokens.HEADER_NODE) ?: return
            if (PsiTreeUtil.hasErrorElements(headerNode.psi)) return
            val headerToken = headerNode.findChildByType(RegTokens.HEADER) ?: return
            val textBefore = file.text.substring(0, headerToken.startOffset).removePrefix("\uFEFF")
            if (textBefore.isNotEmpty()) {
                holder.registerProblem(headerNode.psi,
                    "Registry file header should appear on the first line for regedit.exe compatibility",
                    ProblemHighlightType.GENERIC_ERROR_OR_WARNING)
            }
            if (headerToken.text != "REGEDIT4") return
            for (child in file.children) {
                if (child !is RegEntry || !child.valid) continue
                if (child.hexTypeId() == BigInteger.valueOf(11)) {
                    val first = child.valueTokens.first()
                    val range = TextRange(first.startOffset - child.textRange.startOffset,
                        first.startOffset + first.textLength - child.textRange.startOffset)
                    holder.registerProblem(child, "REG_QWORD (hex(b):) requires Version 5.00 format",
                        ProblemHighlightType.GENERIC_ERROR_OR_WARNING, range)
                }
                val quoted = child.quotedStringValue()
                if (quoted != null && quoted.any { it.code > 0x7f }) {
                    val first = child.valueTokens.first()
                    val last = child.valueTokens.last()
                    val range = TextRange(first.startOffset - child.textRange.startOffset,
                        last.startOffset + last.textLength - child.textRange.startOffset)
                    holder.registerProblem(child, "Non-ASCII string in REGEDIT4 depends on the system ANSI code page",
                        ProblemHighlightType.GENERIC_ERROR_OR_WARNING, range)
                }
            }
        }
    }
}
