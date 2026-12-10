package com.keeganwitt.reg

import com.intellij.codeInspection.LocalInspectionEP
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class RegInspectionsTest : BasePlatformTestCase() {
    private fun warnings(): List<String> = myFixture.doHighlighting(HighlightSeverity.WARNING)
        .filter { it.severity == HighlightSeverity.WARNING }
        .map { it.description }

    fun testRegistrationsAndDescriptions() {
        for (shortName in listOf("RegKeyPath", "RegDuplicateEntry", "RegCompatibility")) {
            val ep = LocalInspectionEP.LOCAL_INSPECTION.extensionList.single { it.shortName == shortName }
            assertTrue(ep.enabledByDefault)
            assertEquals("WARNING", ep.level)
            assertNotNull(javaClass.classLoader.getResource("inspectionDescriptions/$shortName.html"))
        }
    }

    fun testKeyPathInspection() {
        myFixture.enableInspections(RegKeyPathInspection())
        myFixture.configureByText(RegFileType, """
            Windows Registry Editor Version 5.00
            [HKEY_CURRENT_USER\Software\Valid]
            [HKCU\Software\Shorthand]
            [HKEY_TYPO\Software]
            [HKEY_CURRENT_USER\Software\Trailing\]
            [HKEY_CURRENT_USER\Software\\Empty]
        """.trimIndent())
        val messages = warnings()
        assertEquals(4, messages.size)
        assertTrue(messages.any { "HKCU" in it && "HKEY_CURRENT_USER" in it })
        assertTrue(messages.any { "HKEY_TYPO" in it })
        assertTrue(messages.any { "trailing backslash" in it })
        assertTrue(messages.any { "empty segment" in it })
    }

    fun testDuplicateEntryInspection() {
        myFixture.enableInspections(RegDuplicateEntryInspection())
        myFixture.configureByText(RegFileType, """
            Windows Registry Editor Version 5.00
            [HKEY_CURRENT_USER\Software\App]
            "Name"="first"
            "name"="second"
            @="default1"
            ""="default2"
            [-HKEY_CURRENT_USER\Software\Deleted]
            "UnderDeleted"="oops"
            [HKEY_CURRENT_USER\Software\Deleted]
            "Recreated"="ok"
            [HKEY_CURRENT_USER\Software\App]
            "Other"="dup section"
        """.trimIndent())
        val messages = warnings()
        assertEquals(4, messages.size)
        assertTrue(messages.any { "Duplicate value 'name'" in it })
        assertTrue(messages.any { "Duplicate value '\"\"'" in it })
        assertTrue(messages.any { "deleted key section" in it })
        assertTrue(messages.any { "Duplicate Registry key section" in it })
    }

    fun testCompatibilityInspection() {
        myFixture.enableInspections(RegCompatibilityInspection())
        myFixture.configureByText(RegFileType, """
            ; leading comment
            REGEDIT4
            [HKEY_CURRENT_USER\Software\Legacy]
            "Qword"=hex(b):01,00,00,00,00,00,00,00
            "Unicode"="café"
            "Ascii"="ok"
        """.trimIndent())
        val messages = warnings()
        assertEquals(3, messages.size)
        assertTrue(messages.any { "first line" in it })
        assertTrue(messages.any { "REG_QWORD" in it })
        assertTrue(messages.any { "Non-ASCII" in it })

        myFixture.configureByText(RegFileType, "Windows Registry Editor Version 5.00\n[HKEY_CURRENT_USER]\n\"Qword\"=hex(b):01,00,00,00,00,00,00,00\n\"Unicode\"=\"café\"")
        assertEmpty(warnings())
    }
}
