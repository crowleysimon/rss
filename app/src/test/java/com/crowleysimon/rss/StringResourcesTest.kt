package com.crowleysimon.rss

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the family rule that every user-facing string comes from a resource.
 *
 * The `s5-string-resources` pattern was propagated from the podcasts app, where
 * the violation lived in a MediaLibraryService browse tree. RSS has no media
 * library, so this test protects the same rule where RSS can actually break it:
 * Compose [androidx.compose.material3.Text], content descriptions, and Toast
 * messages must not be built from Kotlin string literals.
 */
class StringResourcesTest {
    @Test
    fun userFacingUiTextIsNotHardcoded() {
        val sourceRoot = findProductionSourceRoot()
        val sourceFiles = sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        assertTrue("no production Kotlin sources found under $sourceRoot", sourceFiles.isNotEmpty())

        val violations = sourceFiles
            .flatMap { file ->
                hardcodedUserFacingLiterals(file.readText()).map { literal ->
                    "${file.relativeTo(sourceRoot)}: $literal"
                }
            }
            .toList()

        assertTrue(
            "user-facing text must come from stringResource/R.string, found: $violations",
            violations.isEmpty(),
        )
    }

    @Test
    fun detectorCatchesHardcodedUserFacingLiterals() {
        val sample = """
            Text("Hello")
            Text(text = "Hello")
            BasicText("Hello")
            Icon(contentDescription = "Star")
            Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show()
        """.trimIndent()

        assertTrue(
            "detector must flag hardcoded Text, contentDescription and Toast literals",
            hardcodedUserFacingLiterals(sample).size == 5,
        )
    }

    private fun hardcodedUserFacingLiterals(source: String): List<String> =
        patterns.flatMap { pattern ->
            pattern.findAll(source).map { it.value }.toList()
        }

    private fun findProductionSourceRoot(): File {
        val relativeRoots = listOf(
            "app/src/main/java/com/crowleysimon/rss",
            "src/main/java/com/crowleysimon/rss",
        )
        var directory: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (directory != null) {
            relativeRoots.forEach { relative ->
                val candidate = File(directory, relative)
                if (candidate.isDirectory) return candidate
            }
            directory = directory.parentFile
        }
        error("production sources not found; cwd=${System.getProperty("user.dir")}")
    }

    private companion object {
        val patterns = listOf(
            Regex("""\b(?:Basic)?Text\s*\(\s*(?:text\s*=\s*)?"(?:[^"\\]|\\.)*""""),
            Regex("""\bcontentDescription\s*=\s*"(?:[^"\\]|\\.)*""""),
            Regex("""\bToast\s*\.\s*makeText\s*\([^)]*?"(?:[^"\\]|\\.)*""""),
        )
    }
}
