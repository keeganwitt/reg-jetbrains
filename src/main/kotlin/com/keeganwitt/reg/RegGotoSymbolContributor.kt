package com.keeganwitt.reg

import com.intellij.icons.AllIcons
import com.intellij.navigation.ChooseByNameContributorEx
import com.intellij.navigation.ItemPresentation
import com.intellij.navigation.NavigationItem
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.util.Processor
import com.intellij.util.indexing.FindSymbolParameters
import com.intellij.util.indexing.IdFilter
import javax.swing.Icon

class RegGotoSymbolContributor : ChooseByNameContributorEx {
    override fun processNames(processor: Processor<in String>, scope: GlobalSearchScope, filter: IdFilter?) {
        val project = scope.project ?: return
        val psiManager = PsiManager.getInstance(project)
        FileTypeIndex.processFiles(RegFileType, { vFile ->
            val file = psiManager.findFile(vFile) as? RegFile ?: return@processFiles true
            for (child in file.children) {
                when (child) {
                    is RegSection -> {
                        val path = child.node.findChildByType(RegTokens.PATH)?.text?.takeIf { it.isNotBlank() } ?: continue
                        if (!processor.process(path)) return@processFiles false
                    }
                    is RegEntry -> {
                        if (!child.valid) continue
                        if (!processor.process(child.valueName)) return@processFiles false
                    }
                }
            }
            true
        }, scope)
    }

    override fun processElementsWithName(name: String, processor: Processor<in NavigationItem>, parameters: FindSymbolParameters) {
        val project = parameters.project
        val psiManager = PsiManager.getInstance(project)
        FileTypeIndex.processFiles(RegFileType, { vFile ->
            val file = psiManager.findFile(vFile) as? RegFile ?: return@processFiles true
            for (child in file.children) {
                when (child) {
                    is RegSection -> {
                        val path = child.node.findChildByType(RegTokens.PATH)?.text?.takeIf { it.isNotBlank() } ?: continue
                        if (path == name && !processor.process(RegNavigationItem(child, path, file.name, AllIcons.Nodes.Folder))) {
                            return@processFiles false
                        }
                    }
                    is RegEntry -> {
                        if (!child.valid) continue
                        val valueName = child.valueName
                        if (valueName == name) {
                            val sectionPath = child.enclosingSection()?.path
                            val location = listOfNotNull(sectionPath, file.name).joinToString(" · ")
                            if (!processor.process(RegNavigationItem(child, valueName, location, AllIcons.Nodes.Property))) {
                                return@processFiles false
                            }
                        }
                    }
                }
            }
            true
        }, parameters.searchScope)
    }
}

private class RegNavigationItem(
    private val element: PsiElement,
    private val itemName: String,
    private val location: String,
    private val icon: Icon,
) : NavigationItem {
    override fun getName() = itemName
    override fun getPresentation() = object : ItemPresentation {
        override fun getPresentableText() = itemName
        override fun getLocationString() = location
        override fun getIcon(unused: Boolean) = icon
    }
    override fun canNavigate() = element.isValid && element.containingFile?.virtualFile != null
    override fun canNavigateToSource() = canNavigate()
    override fun navigate(requestFocus: Boolean) {
        if (canNavigate()) OpenFileDescriptor(element.project, element.containingFile.virtualFile, element.textOffset).navigate(requestFocus)
    }
}
