package com.crowleysimon.rss

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class StringResourcesTest {
    @Test
    fun titleRecentExists() {
        val stringsFile = sequenceOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml"),
            File("../app/src/main/res/values/strings.xml"),
        ).firstOrNull { it.exists() }
            ?: error("strings.xml not found; cwd=${System.getProperty("user.dir")}")
        val content = stringsFile.readText()
        assertTrue(
            "title_recent string resource missing from strings.xml",
            content.contains("""<string name="title_recent">Recent</string>"""),
        )
    }
}