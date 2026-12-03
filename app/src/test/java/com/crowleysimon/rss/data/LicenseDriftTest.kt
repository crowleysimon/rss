package com.crowleysimon.rss.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenseDriftTest {
    @Test
    fun everyDeclaredLibraryIsCovered() {
        val toml = sequenceOf(
            File("gradle/libs.versions.toml"),
            File("../gradle/libs.versions.toml"),
        ).first { it.exists() }.readText()
        val groups = Regex("""group = "([^"]+)"""").findAll(toml)
            .map { it.groupValues[1] }
            .filterNot { it.startsWith("com.crowleysimon.") }
            .distinct()
            .toList()
        val covered = Licenses.entries.map { it.groupPrefix }
        val missing = groups.filterNot { group ->
            covered.any { prefix -> group == prefix || group.startsWith("$prefix.") }
        }
        assertTrue("licences missing for: $missing", missing.isEmpty())
    }

    @Test
    fun testOnlyLibrariesAreMarked() {
        val robolectric = Licenses.entries.first { it.groupPrefix == "org.robolectric" }
        val junit = Licenses.entries.first { it.groupPrefix == "junit" }
        val coroutinesTest = Licenses.entries.first { it.groupPrefix == "org.jetbrains.kotlinx" }
        assertEquals("MIT", robolectric.licence)
        assertEquals("EPL-1.0", junit.licence)
        assertEquals("Apache-2.0", coroutinesTest.licence)
        assertTrue(robolectric.name.contains("test only"))
        assertTrue(junit.name.contains("test only"))
        assertTrue(coroutinesTest.name.contains("test only"))
    }
}
