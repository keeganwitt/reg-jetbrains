package com.keeganwitt.reg

import com.intellij.codeInsight.template.TemplateActionContext
import com.intellij.codeInsight.template.TemplateContextType
import com.intellij.ide.actions.CreateFileFromTemplateAction
import com.intellij.ide.actions.CreateFileFromTemplateDialog
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDirectory
import com.intellij.psi.util.PsiTreeUtil
import java.awt.datatransfer.StringSelection

class RegTemplateContextType : TemplateContextType("Windows Registry") {
    override fun isInContext(templateActionContext: TemplateActionContext): Boolean = templateActionContext.file is RegFile
}

class RegNewFileAction : CreateFileFromTemplateAction(
    "Windows Registry File",
    "Create a new Windows Registry (.reg) file",
    RegIcons.FILE,
), DumbAware {
    override fun buildDialog(project: Project, directory: PsiDirectory, builder: CreateFileFromTemplateDialog.Builder) {
        builder.setTitle("New Windows Registry File")
            .addKind("Version 5.00", RegIcons.FILE, "Windows Registry File")
            .addKind("REGEDIT4", RegIcons.FILE, "Windows Registry File (REGEDIT4)")
    }

    override fun getActionName(directory: PsiDirectory, newName: String, templateName: String) = "Create Windows Registry File $newName"
}

class RegCopyKeyPathAction : AnAction("Copy Registry Key Path", "Copy the full Registry key path at the caret", null), DumbAware {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val path = keyPathAtCaret(e)
        e.presentation.isEnabledAndVisible = path != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val path = keyPathAtCaret(e) ?: return
        CopyPasteManager.getInstance().setContents(StringSelection(path))
    }

    private fun keyPathAtCaret(e: AnActionEvent): String? {
        val file = e.getData(CommonDataKeys.PSI_FILE) as? RegFile ?: return null
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return null
        val offset = editor.caretModel.offset
        if (file.textLength == 0 || offset !in 0..file.textLength) return null
        var element = file.findElementAt(offset.coerceAtMost(file.textLength - 1)) ?: return null
        if (element.node.elementType == RegTokens.NEWLINE && offset > 0) element = file.findElementAt(offset - 1) ?: return null
        val section = PsiTreeUtil.getParentOfType(element, RegSection::class.java, false)
            ?: PsiTreeUtil.getParentOfType(element, RegEntry::class.java, false)?.enclosingSection()
            ?: return null
        return section.node.findChildByType(RegTokens.PATH)?.text?.takeIf { it.isNotBlank() }
    }
}

class RegCopyDecodedValueAction : AnAction("Copy Decoded Registry Value", "Copy the decoded Registry value at the caret", null), DumbAware {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = decodedValueAtCaret(e) != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val text = decodedValueAtCaret(e) ?: return
        CopyPasteManager.getInstance().setContents(StringSelection(text))
    }

    private fun decodedValueAtCaret(e: AnActionEvent): String? {
        val file = e.getData(CommonDataKeys.PSI_FILE) as? RegFile ?: return null
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return null
        val offset = editor.caretModel.offset
        if (file.textLength == 0 || offset !in 0..file.textLength) return null
        var element = file.findElementAt(offset.coerceAtMost(file.textLength - 1)) ?: return null
        if (element.node.elementType == RegTokens.NEWLINE && offset > 0) element = file.findElementAt(offset - 1) ?: return null
        val entry = PsiTreeUtil.getParentOfType(element, RegEntry::class.java, false) ?: return null
        return entry.decodedCopyText()
    }
}
