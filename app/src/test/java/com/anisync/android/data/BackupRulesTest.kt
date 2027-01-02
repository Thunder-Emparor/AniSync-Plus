package com.anisync.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class BackupRulesTest {

    /** Preferences files that describe this phone, so a restore onto another one must not carry them. */
    private val deviceBound = setOf("freshness.xml", "request_ledger.xml", "planning_premieres.xml")

    /**
     * Preferences files holding plain-text credentials/tokens. They must never leave the device
     * through Auto Backup or device transfer, so the user signs in again on the new phone.
     */
    private val credentials = setOf("auth_prefs.xml", "yugen_trackers_store.xml", "simkl_tracker_store.xml")

    /** Everything a rule file may leave out: regenerable/device-bound cache plus credentials. */
    private val excluded = deviceBound + credentials

    @Test
    fun `cloud backup leaves out what describes this phone and credentials`() {
        assertEquals(excluded, excludedPrefs("data_extraction_rules.xml", "cloud-backup"))
    }

    @Test
    fun `device transfer leaves out what describes this phone and credentials`() {
        assertEquals(excluded, excludedPrefs("data_extraction_rules.xml", "device-transfer"))
    }

    @Test
    fun `the Android 11 rules leave out what describes this phone and credentials`() {
        assertEquals(excluded, excludedPrefs("backup_rules.xml", null))
    }

    @Test
    fun `databases and other preferences are not excluded`() {
        for ((file, section) in listOf(
            "data_extraction_rules.xml" to "cloud-backup",
            "data_extraction_rules.xml" to "device-transfer",
            "backup_rules.xml" to null,
        )) {
            val excludes = rules(file, section, "exclude")
            assertTrue(
                "$file/$section must not exclude any database",
                excludes.none { it.first == "database" },
            )
            assertTrue(
                "$file/$section must not exclude preferences wholesale",
                excludes.none { it.first == "sharedpref" && it.second == "." },
            )
            val includes = rules(file, section, "include")
            assertTrue(
                "$file/$section must include the app database",
                ("database" to "anisync.db") in includes,
            )
            assertTrue(
                "$file/$section must include shared preferences",
                ("sharedpref" to ".") in includes,
            )
        }
    }

    @Test
    fun `the manifest points at the backup rule files`() {
        val manifest = File("src/main/AndroidManifest.xml")
        assertTrue("Run from the app module, ${manifest.absolutePath} is missing", manifest.isFile)
        val text = manifest.readText()
        assertTrue(text.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        assertTrue(text.contains("android:fullBackupContent=\"@xml/backup_rules\""))
    }

    /** The shared preferences files a rule file excludes, in [section] or in the whole file. */
    private fun excludedPrefs(file: String, section: String?): Set<String> =
        rules(file, section, "exclude")
            .filter { it.first == "sharedpref" }
            .map { it.second }
            .toSet()

    /** The (domain, path) pairs of [tag] elements in [section] of [file], or in the whole file. */
    private fun rules(file: String, section: String?, tag: String): List<Pair<String, String>> {
        val dir = File("src/main/res/xml")
        assertTrue("Run from the app module, ${dir.absolutePath} is missing", dir.isDirectory)
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(dir, file))
        val root = if (section == null) {
            document.documentElement
        } else {
            document.getElementsByTagName(section).item(0) as Element
        }
        val elements = root.getElementsByTagName(tag)
        return (0 until elements.length)
            .map { elements.item(it) as Element }
            .map { it.getAttribute("domain") to it.getAttribute("path") }
    }
}
