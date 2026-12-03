package com.crowleysimon.rss

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/**
 * The backup/privacy policy as committed, parsed from the source resources: the
 * manifest wiring, and the explicit rule that `pinned/` offline images are excluded
 * from cloud backup *and* device transfer while subscriptions/settings stay backed up.
 *
 * This is the documented policy (`README.md` Backup section and the v1.1 release
 * design), and the OS applying the rules is platform behaviour; the rules themselves
 * are exactly what a JVM test can pin, so a silent rule deletion fails here.
 */
class BackupRulesTest {
    @Test
    fun theManifestKeepsBackupOnAndPointsAtBothRuleFiles() {
        val manifest = document("src/main/AndroidManifest.xml")
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals(
            "backup must stay on for the database and settings",
            "true",
            application.getAttributeNS(ANDROID_NS, "allowBackup"),
        )
        assertEquals(
            "@xml/data_extraction_rules",
            application.getAttributeNS(ANDROID_NS, "dataExtractionRules"),
        )
        assertEquals(
            "@xml/backup_rules",
            application.getAttributeNS(ANDROID_NS, "fullBackupContent"),
        )
    }

    @Test
    fun pinnedOfflineImagesAreExcludedFromCloudBackupAndDeviceTransfer() {
        val rules = document("src/main/res/xml/data_extraction_rules.xml")
        val cloud = rules.getElementsByTagName("cloud-backup").item(0) as Element
        val transfer = rules.getElementsByTagName("device-transfer").item(0) as Element

        // Pinned images are large and re-downloadable; the README promises they never
        // leave the device, including across a cable transfer.
        assertEquals(setOf("file" to "pinned/"), excludes(cloud))
        assertEquals(setOf("file" to "pinned/"), excludes(transfer))

        // Nothing else is included or excluded: the database (subscriptions, read
        // state) and DataStore settings stay in both transports by default.
        assertEquals(0, rules.getElementsByTagName("include").length)
    }

    @Test
    fun theLegacyBackupRulesFileIsTheInertSampleAtMinSdk34() {
        // `fullBackupContent` only applies below API 31; minSdk is 34, so the stock
        // sample is deliberately left inert (v1.1 release design).
        val rules = document("src/main/res/xml/backup_rules.xml")
        assertEquals(
            "the legacy file must stay rule-free at minSdk 34",
            0,
            rules.getElementsByTagName("include").length + rules.getElementsByTagName("exclude").length,
        )
    }

    private fun excludes(section: Element): Set<Pair<String, String>> {
        val nodes = section.getElementsByTagName("exclude")
        return (0 until nodes.length).map { index ->
            val element = nodes.item(index) as Element
            element.getAttribute("domain") to element.getAttribute("path")
        }.toSet()
    }

    private fun document(vararg candidates: String) =
        factory.newDocumentBuilder().parse(source(*candidates))

    private fun source(vararg candidates: String): File {
        val paths = candidates.flatMap { listOf(File(it), File("../$it")) }
        return paths.first { it.exists() }
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        val factory: DocumentBuilderFactory = DocumentBuilderFactory.newInstance().also {
            it.isNamespaceAware = true
        }
    }
}
