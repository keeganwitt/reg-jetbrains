package com.keeganwitt.reg

import com.intellij.codeInsight.template.TemplateActionContext
import com.intellij.ide.util.treeView.AbstractTreeNode
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.navigation.NavigationItem
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.spellchecker.tokenizer.SpellcheckingStrategy
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.indexing.FindSymbolParameters
import java.awt.datatransfer.DataFlavor

class RegEnhancementsTest : BasePlatformTestCase() {
    fun testCodeFoldingForSectionsAndContinuedHex() {
        val file = myFixture.configureByText(RegFileType, """
            Windows Registry Editor Version 5.00
            [HKEY_CURRENT_USER\Software\Example]
            "A"="one"
            "B"=hex:01,02,\
              03,04
        """.trimIndent())
        val regions = RegFoldingBuilder().buildFoldRegions(file, myFixture.editor.document, false)
        assertEquals(2, regions.size)
        assertEquals(" ... (2 values)", regions[0].placeholderText)
        assertEquals("4 bytes", regions[1].placeholderText)
    }

    fun testQuoteAutoPairing() {
        myFixture.configureByText(RegFileType, "Windows Registry Editor Version 5.00\n[HKEY_CURRENT_USER]\n@=<caret>")
        myFixture.type('"')
        myFixture.checkResult("Windows Registry Editor Version 5.00\n[HKEY_CURRENT_USER]\n@=\"<caret>\"")
        myFixture.type("abc\"")
        myFixture.checkResult("Windows Registry Editor Version 5.00\n[HKEY_CURRENT_USER]\n@=\"abc\"<caret>")
    }

    fun testBreadcrumbsForSectionAndEntry() {
        val file = myFixture.configureByText(RegFileType, """
            Windows Registry Editor Version 5.00
            [HKEY_CURRENT_USER\Software\Example]
            "Enabled"=dword:00000001
        """.trimIndent())
        val provider = RegBreadcrumbsProvider()
        val section = file.children.filterIsInstance<RegSection>().single()
        val entry = file.children.filterIsInstance<RegEntry>().single()
        assertTrue(provider.acceptElement(section))
        assertTrue(provider.acceptElement(entry))
        assertEquals("HKEY_CURRENT_USER\\Software\\Example", provider.getElementInfo(section))
        assertEquals("Enabled", provider.getElementInfo(entry))
        assertSame(section, provider.getParent(entry))
        assertNull(provider.getParent(section))
    }

    fun testSpellcheckingStrategy() {
        val file = myFixture.configureByText(RegFileType, """
            Windows Registry Editor Version 5.00
            ; comment text
            [HKEY_CURRENT_USER\Software\Example]
            "ValName"="hello"
            "Num"=dword:000000ff
        """.trimIndent())
        val strategy = RegSpellcheckingStrategy()
        val comment = file.findElementAt(file.text.indexOf("comment"))!!
        val path = file.findElementAt(file.text.indexOf("HKEY_CURRENT_USER"))!!
        val string = file.findElementAt(file.text.indexOf("hello"))!!
        val number = file.findElementAt(file.text.indexOf("000000ff"))!!
        assertSame(SpellcheckingStrategy.TEXT_TOKENIZER, strategy.getTokenizer(comment))
        assertSame(SpellcheckingStrategy.TEXT_TOKENIZER, strategy.getTokenizer(string))
        assertSame(SpellcheckingStrategy.EMPTY_TOKENIZER, strategy.getTokenizer(path))
        assertSame(SpellcheckingStrategy.EMPTY_TOKENIZER, strategy.getTokenizer(number))
    }

    fun testTemplateContext() {
        val regFile = myFixture.configureByText(RegFileType, "REGEDIT4\n")
        val context = RegTemplateContextType()
        assertTrue(context.isInContext(TemplateActionContext.create(regFile, myFixture.editor, 0, 0, false)))
    }

    fun testCopyKeyPathAndDecodedValueActions() {
        myFixture.configureByText(RegFileType, """
            Windows Registry Editor Version 5.00
            [HKEY_CURRENT_USER\Software\Example]
            "Greeting"=hex(1):48,00,69,00,00,00
            "Count"=dword:<caret>0000002a
        """.trimIndent())
        myFixture.performEditorAction("Reg.CopyKeyPath")
        assertEquals("HKEY_CURRENT_USER\\Software\\Example", CopyPasteManager.getInstance().getContents<String>(DataFlavor.stringFlavor))
        myFixture.performEditorAction("Reg.CopyDecodedValue")
        assertEquals("42", CopyPasteManager.getInstance().getContents<String>(DataFlavor.stringFlavor))

        myFixture.editor.caretModel.moveToOffset(myFixture.file.text.indexOf("hex(1):"))
        myFixture.performEditorAction("Reg.CopyDecodedValue")
        assertEquals("Hi", CopyPasteManager.getInstance().getContents<String>(DataFlavor.stringFlavor))
    }

    fun testGotoSymbolContributor() {
        myFixture.configureByText("sample.reg", """
            Windows Registry Editor Version 5.00
            [HKEY_CURRENT_USER\Software\GotoTest]
            "TargetValue"=dword:1
        """.trimIndent())
        val contributor = RegGotoSymbolContributor()
        val scope = GlobalSearchScope.allScope(project)
        val names = mutableListOf<String>()
        contributor.processNames({ names += it; true }, scope, null)
        assertTrue(names.contains("HKEY_CURRENT_USER\\Software\\GotoTest"))
        assertTrue(names.contains("TargetValue"))

        val items = mutableListOf<NavigationItem>()
        contributor.processElementsWithName("TargetValue", { items += it; true }, FindSymbolParameters.simple(project, false))
        assertEquals(1, items.size)
        assertEquals("TargetValue", items.single().name)
    }

    fun testStructureViewHierarchyGrouper() {
        val file = myFixture.configureByText(RegFileType, """
            Windows Registry Editor Version 5.00
            [HKEY_CURRENT_USER\Software\App1]
            "A"="1"
            [HKEY_CURRENT_USER\Software\App2]
            "B"="2"
        """.trimIndent())
        val grouper = RegHierarchyGrouper()
        val rootChildren = RegStructureElement(file).children.toMutableList<TreeElement>()
        val fileNode = object : AbstractTreeNode<RegFile>(project, file as RegFile) {
            override fun getChildren() = emptyList<AbstractTreeNode<*>>()
            override fun update(presentation: com.intellij.ide.projectView.PresentationData) {}
        }
        val topGroups = grouper.group(fileNode, rootChildren)
        assertEquals(1, topGroups.size)
        val hkcu = topGroups.single() as RegKeyGroup
        assertEquals("HKEY_CURRENT_USER", hkcu.segment)
        assertEquals(2, hkcu.children.size)

        val hkcuNode = object : AbstractTreeNode<RegKeyGroup>(project, hkcu) {
            override fun getChildren() = emptyList<AbstractTreeNode<*>>()
            override fun update(presentation: com.intellij.ide.projectView.PresentationData) {}
        }
        val subGroups = grouper.group(hkcuNode, hkcu.children)
        assertEquals(1, subGroups.size)
        val software = subGroups.single() as RegKeyGroup
        assertEquals("Software", software.segment)
        assertEquals("HKEY_CURRENT_USER\\Software", software.fullPrefix)
        assertEquals(2, software.children.size)
    }
}
