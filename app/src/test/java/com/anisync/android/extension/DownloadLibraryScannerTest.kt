package com.anisync.android.extension

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Auto-detect after reinstall: the scanner must rebuild the index from
 * sidecars when present and from filenames for pre-sidecar downloads,
 * across Anime/TV/Manga/Novel folders.
 */
class DownloadLibraryScannerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `filename fallback across kinds`() {
        val root = tmp.newFolder("Anisync")
        File(root, "Anime/Frieren").mkdirs()
        File(root, "Anime/Frieren/Ep_3_The_Land_Where_Souls_Rest.mp4").writeBytes(ByteArray(10))
        File(root, "TV/Severance").mkdirs()
        File(root, "TV/Severance/Ep_1_Good_News_About_Hell.ts").writeBytes(ByteArray(10))
        File(root, "Novel/Shadow Slave").mkdirs()
        File(root, "Novel/Shadow Slave/Ch_1_Nightmare_Begins.html").writeText("<p>hi</p>")
        val mangaChapter = File(root, "Manga/Berserk/Ch_2_The_Black_Swordsman")
        mangaChapter.mkdirs()
        File(mangaChapter, "page_001.img").writeBytes(ByteArray(5))
        File(mangaChapter, "page_002.img").writeBytes(ByteArray(5))

        val outcome = DownloadLibraryScanner.scan(json, listOf(root))

        assertEquals(4, outcome.entries.size)
        val byKind = outcome.entries.associateBy { it.resolvedKind }
        assertEquals("Frieren", byKind["ANIME"]?.mediaTitle)
        assertEquals(3, byKind["ANIME"]?.itemNumber)
        assertEquals("Severance", byKind["TV"]?.mediaTitle)
        assertTrue(byKind["TV"]!!.isAnime)
        assertEquals(1, byKind["NOVEL"]?.itemNumber)
        assertEquals(2, byKind["MANGA"]?.itemNumber)
        assertTrue(outcome.entries.all { it.status == ExtensionDownloadStatus.COMPLETED })
        // pages.json repaired to current absolute paths
        val manifest = File(mangaChapter, "pages.json").readText()
        assertTrue(manifest.contains("page_001.img"))
    }

    @Test
    fun `sidecar wins and repoints moved file`() {
        val root = tmp.newFolder("Anisync")
        val dir = File(root, "Anime/Frieren").apply { mkdirs() }
        val media = File(dir, "Ep_1_The_Journeys_End.mp4").apply { writeBytes(ByteArray(7)) }
        val entry = ExtensionDownloadEntry(
            key = "abc123",
            extensionId = "cs_anikoto",
            extensionName = "AniKoto",
            mediaKey = "154587",
            mediaTitle = "Frieren",
            itemTitle = "The Journey's End",
            itemNumber = 1,
            itemUrl = "https://example.com/ep1",
            isAnime = true,
            mediaKind = "ANIME",
            localPath = "/old/root/Anime/Frieren/Ep_1_The_Journeys_End.mp4",
            status = ExtensionDownloadStatus.COMPLETED,
        )
        DownloadLibraryScanner.writeSidecar(json, entry.copy(localPath = media.absolutePath))

        val outcome = DownloadLibraryScanner.scan(json, listOf(root))

        assertEquals(1, outcome.entries.size)
        val found = outcome.entries.single()
        assertEquals("abc123", found.key)
        assertEquals("154587", found.mediaKey)
        assertEquals(media.absolutePath, found.localPath)
    }

    @Test
    fun `missing root is ignored not unreadable`() {
        val outcome = DownloadLibraryScanner.scan(json, listOf(File(tmp.root, "nope")))
        assertTrue(outcome.entries.isEmpty())
        assertTrue(outcome.scannedRoots.isEmpty())
        assertTrue(outcome.unreadableRoots.isEmpty())
    }
}
