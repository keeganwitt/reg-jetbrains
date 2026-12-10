package com.keeganwitt.reg

import com.intellij.icons.AllIcons
import com.intellij.ide.structureView.StructureViewModelBase
import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.ide.util.treeView.AbstractTreeNode
import com.intellij.ide.util.treeView.smartTree.ActionPresentation
import com.intellij.ide.util.treeView.smartTree.ActionPresentationData
import com.intellij.ide.util.treeView.smartTree.Group
import com.intellij.ide.util.treeView.smartTree.Grouper
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.lang.PsiStructureViewFactory
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import java.util.Locale
import javax.swing.Icon

class RegStructureViewFactory : PsiStructureViewFactory {
    override fun getStructureViewBuilder(psiFile: PsiFile) = object : TreeBasedStructureViewBuilder() {
        override fun createStructureViewModel(editor: Editor?) = RegStructureViewModel(psiFile, editor)
        override fun isRootNodeShown() = false
    }
}

class RegStructureViewModel(psiFile: PsiFile, editor: Editor?) :
    StructureViewModelBase(psiFile, editor, RegStructureElement(psiFile)) {
    init {
        withSuitableClasses(RegSection::class.java, RegEntry::class.java)
    }

    override fun getGroupers(): Array<Grouper> = arrayOf(RegHierarchyGrouper())
}

class RegHierarchyGrouper : Grouper {
    override fun getName() = "REG_GROUP_BY_HIERARCHY"

    override fun getPresentation(): ActionPresentation = ActionPresentationData(
        "Group by Key Hierarchy",
        "Group Registry sections by key path hierarchy",
        AllIcons.Actions.GroupByPackage,
    )

    override fun group(parent: AbstractTreeNode<*>, children: MutableCollection<TreeElement>): MutableCollection<Group> {
        val prefix = when (val value = parent.value) {
            is RegFile -> ""
            is RegKeyGroup -> value.fullPrefix
            else -> return mutableListOf()
        }
        val grouped = LinkedHashMap<String, MutableList<TreeElement>>()
        val displayNames = mutableMapOf<String, String>()
        for (child in children) {
            val section = (child as? RegStructureElement)?.value as? RegSection ?: continue
            val path = section.path
            val remainder = if (prefix.isEmpty()) path
            else if (path.length > prefix.length && path.startsWith("$prefix\\", ignoreCase = true)) path.substring(prefix.length + 1)
            else continue
            if ('\\' !in remainder) continue
            val segment = remainder.substringBefore('\\')
            val key = segment.uppercase(Locale.ROOT)
            displayNames.putIfAbsent(key, segment)
            grouped.getOrPut(key) { mutableListOf() }.add(child)
        }
        return grouped.entries.map { (key, members) ->
            val segment = displayNames.getValue(key)
            val fullPrefix = if (prefix.isEmpty()) segment else "$prefix\\$segment"
            RegKeyGroup(segment, fullPrefix, members)
        }.toMutableList()
    }
}

class RegKeyGroup(
    val segment: String,
    val fullPrefix: String,
    private val items: List<TreeElement>,
) : Group {
    override fun getChildren(): MutableCollection<TreeElement> = items.toMutableList()

    override fun getPresentation() = object : ItemPresentation {
        override fun getPresentableText() = segment
        override fun getLocationString(): String? = null
        override fun getIcon(unused: Boolean): Icon = AllIcons.Nodes.Folder
    }

    override fun equals(other: Any?): Boolean =
        other is RegKeyGroup && fullPrefix.equals(other.fullPrefix, ignoreCase = true)

    override fun hashCode(): Int = fullPrefix.uppercase(Locale.ROOT).hashCode()
}

class RegStructureElement(private val element: PsiElement) : StructureViewTreeElement {
    override fun getValue() = element
    override fun getChildren(): Array<StructureViewTreeElement> {
        if (!element.isValid) return emptyArray()
        val children = when (element) {
            is RegFile -> {
                var sectionSeen = false
                element.children.filter {
                    if (it is RegSection) sectionSeen = true
                    it is RegSection || (it is RegEntry && !sectionSeen)
                }
            }
            is RegSection -> element.entries
            else -> emptyList()
        }
        return children.map { RegStructureElement(it) }.toTypedArray()
    }

    override fun getPresentation() = object : ItemPresentation {
        override fun getPresentableText(): String = when (element) {
            is RegFile -> element.name
            is RegSection -> element.path
            is RegEntry -> element.valueName
            else -> ""
        }
        override fun getLocationString(): String? = when (element) {
            is RegSection -> if (element.deleted) "Delete key" else null
            is RegEntry -> element.valueInfo()?.let { listOfNotNull(it.type, it.preview).joinToString(" · ") } ?: "Invalid entry"
            else -> null
        }
        override fun getIcon(unused: Boolean): Icon? = when (element) {
            is RegSection -> com.intellij.icons.AllIcons.Nodes.Folder
            is RegEntry -> com.intellij.icons.AllIcons.Nodes.Property
            else -> null
        }
    }

    override fun canNavigate() = element.isValid && element.containingFile?.virtualFile != null
    override fun canNavigateToSource() = canNavigate()
    override fun navigate(requestFocus: Boolean) {
        if (canNavigate()) OpenFileDescriptor(element.project, element.containingFile.virtualFile, element.textOffset).navigate(requestFocus)
    }
}
