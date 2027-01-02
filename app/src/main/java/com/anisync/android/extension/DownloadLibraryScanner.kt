package com.anisync.android.extension

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

/**
 * Rebuilds the downloaded-media index from files that live in shared
 * storage (`<root>/Anime|TV|Manga|Novel/<Title>/...`), so downloads are
 * auto-detected again after an uninstall + reinstall wiped app data.
 *
 * Two sources of truth, in order:
 * 1. Sidecar metadata written next to every completed download
 *    (`<file>.anisync.json`, or `.anisync.json` inside a manga chapter
 *    folder). The sidecar is a full [ExtensionDownloadEntry], so the
 *    exact extension/mediaKey/poster survive a reinstall.
 * 2. Filename fallback for downloads made before sidecars existed:
 *    `Ep_<n>_<title>.mp4|.ts|...`, `Ch_<n>_<title>.html`,
 *    `Manga/<Title>/Ch_<n>_<title>/page_*.img`. These get a local
 *    mediaKey (the tracker id is unknowable from a filename) but play
 *    and read fine from the Downloads page.
 */
object DownloadLibraryScanner {

    const val SIDECAR_SUFFIX = ".anisync.json"
    const val CHAPTER_SIDECAR_NAME = ".anisync.json"

    /** Folder name under the download root -> mediaKind. */
    val KIND_FOLDERS: List<Pair<String, String>> = listOf(
        "Anime" to "ANIME",
        "TV" to "TV",
        "Manga" to "MANGA",
        "Novel" to "NOVEL",
    )

    private val VIDEO_EXTENSIONS = setOf(
        "mp4", "ts", "mkv", "webm", "avi", "mov", "m4v", "3gp"
    )
    private val NOVEL_EXTENSIONS = setOf("html", "htm", "txt", "epub")

    private val EPISODE_NAME = Regex("""^Ep[ _-]?(\d+)[ _-]?(.*)$""", RegexOption.IGNORE_CASE)
    private val CHAPTER_NAME = Regex("""^Ch[ _-]?(\d+)[ _-]?(.*)$""", RegexOption.IGNORE_CASE)

    fun folderNameForKind(kind: String): String = when (kind.uppercase()) {
        "TV" -> "TV"
        "MANGA" -> "Manga"
        "NOVEL" -> "Novel"
        else -> "Anime"
    }

    fun isVideoKind(kind: String): Boolean =
        kind.equals("ANIME", ignoreCase = true) || kind.equals("TV", ignoreCase = true)

    /** Sidecar file that belongs to a completed download at [localPath]. */
    fun sidecarFileFor(localPath: String): File {
        val file = File(localPath)
        return if (file.isDirectory || localPath.endsWith("/")) {
            File(file, CHAPTER_SIDECAR_NAME)
        } else {
            File(file.parentFile, file.name + SIDECAR_SUFFIX)
        }
    }

    /** Persists [entry] as a sidecar next to its media file. Best-effort. */
    fun writeSidecar(json: Json, entry: ExtensionDownloadEntry) {
        if (entry.localPath.isBlank()) return
        val media = File(entry.localPath)
        if (!media.exists()) return
        runCatching {
            val sidecar = sidecarFileFor(entry.localPath)
            sidecar.parentFile?.mkdirs()
            val clean = entry.copy(
                status = ExtensionDownloadStatus.COMPLETED,
                progress = 1f,
                error = null,
                gopeedTaskId = null,
                speedBytesPerSec = 0L,
            )
            sidecar.writeText(json.encodeToString(clean))
        }
    }

    fun deleteSidecar(localPath: String) {
        if (localPath.isBlank()) return
        runCatching { sidecarFileFor(localPath).delete() }
    }

    data class ScanOutcome(
        val entries: List<ExtensionDownloadEntry>,
        /** Roots that were readable and fully scanned (pruning is safe for these). */
        val scannedRoots: List<File>,
        /** Roots that exist (or may exist) but could not be read. */
        val unreadableRoots: List<File>,
    )

    /**
     * Scans [roots] for downloaded media. A root only counts as scanned
     * when it is a readable directory; missing roots are ignored (they
     * simply hold no downloads), unreadable ones are reported so the
     * caller can ask for storage permission instead of showing "empty".
     */
    fun scan(json: Json, roots: List<File>): ScanOutcome {
        val entries = LinkedHashMap<String, ExtensionDownloadEntry>()
        val scanned = mutableListOf<File>()
        val unreadable = mutableListOf<File>()
        val seenRoots = HashSet<String>()

        for (root in roots) {
            val canonical = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
            if (!seenRoots.add(canonical)) continue
            if (!root.exists()) continue
            if (!root.isDirectory || !root.canRead()) {
                unreadable += root
                continue
            }
            scanned += root
            for ((folder, kind) in KIND_FOLDERS) {
                val kindDir = File(root, folder).takeIf { it.isDirectory }
                    ?: root.listFiles()?.firstOrNull {
                        it.isDirectory && it.name.equals(folder, ignoreCase = true)
                    }
                    ?: continue
                scanKindDir(json, kindDir, kind).forEach { entry ->
                    // Same file reached via two candidate roots: keep first.
                    entries.putIfAbsent(entry.localPath, entry)
                }
            }
        }
        return ScanOutcome(entries.values.toList(), scanned, unreadable)
    }

    private fun scanKindDir(json: Json, kindDir: File, kind: String): List<ExtensionDownloadEntry> {
        val out = mutableListOf<ExtensionDownloadEntry>()
        val titleDirs = kindDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        for (titleDir in titleDirs) {
            val mediaTitle = titleDir.name
            when (kind) {
                "MANGA" -> {
                    val chapterDirs = titleDir.listFiles()?.filter { it.isDirectory }.orEmpty()
                    for (chapterDir in chapterDirs) {
                        val pages = chapterDir.listFiles()
                            ?.filter { it.isFile && it.extension.equals("img", ignoreCase = true) }
                            .orEmpty()
                        if (pages.isEmpty()) continue
                        // pages.json holds absolute paths from download time;
                        // rewrite them so a moved/reinstalled library reads.
                        repairPagesManifest(json, chapterDir, pages)
                        val bytes = pages.sumOf { it.length() }
                        out += sidecarEntry(json, File(chapterDir, CHAPTER_SIDECAR_NAME), chapterDir, kind)
                            ?: filenameEntry(
                                kind = kind,
                                mediaTitle = mediaTitle,
                                file = chapterDir,
                                namePattern = CHAPTER_NAME,
                                bytes = bytes,
                            )
                    }
                }
                "NOVEL" -> {
                    val files = titleDir.listFiles()
                        ?.filter {
                            it.isFile && it.extension.lowercase() in NOVEL_EXTENSIONS &&
                                it.length() > 0L
                        }
                        .orEmpty()
                    for (file in files) {
                        out += sidecarEntry(json, File(titleDir, file.name + SIDECAR_SUFFIX), file, kind)
                            ?: filenameEntry(kind, mediaTitle, file, CHAPTER_NAME, file.length())
                    }
                }
                else -> { // ANIME / TV video files
                    val files = titleDir.listFiles()
                        ?.filter {
                            it.isFile && it.extension.lowercase() in VIDEO_EXTENSIONS &&
                                it.length() > 0L
                        }
                        .orEmpty()
                    for (file in files) {
                        out += sidecarEntry(json, File(titleDir, file.name + SIDECAR_SUFFIX), file, kind)
                            ?: filenameEntry(kind, mediaTitle, file, EPISODE_NAME, file.length())
                    }
                }
            }
        }
        return out
    }

    private fun repairPagesManifest(json: Json, chapterDir: File, pages: List<File>) {
        runCatching {
            val ordered = pages.sortedBy { it.name }.map { it.absolutePath }
            val manifest = File(chapterDir, "pages.json")
            val current = if (manifest.isFile) {
                runCatching { json.decodeFromString<List<String>>(manifest.readText()) }
                    .getOrDefault(emptyList())
            } else {
                emptyList()
            }
            if (current != ordered) {
                manifest.writeText(json.encodeToString(ordered))
            }
        }
    }

    /**
     * Entry from a sidecar, re-pointed at the file's current location.
     * Returns null when there is no usable sidecar.
     */
    private fun sidecarEntry(
        json: Json,
        sidecar: File,
        mediaFile: File,
        kind: String,
    ): ExtensionDownloadEntry? {
        if (!sidecar.isFile) return null
        val parsed = runCatching {
            json.decodeFromString<ExtensionDownloadEntry>(sidecar.readText())
        }.getOrNull() ?: return null
        val bytes = if (mediaFile.isDirectory) {
            mediaFile.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        } else {
            mediaFile.length()
        }
        return parsed.copy(
            localPath = mediaFile.absolutePath,
            mediaKind = kind,
            isAnime = isVideoKind(kind),
            status = ExtensionDownloadStatus.COMPLETED,
            progress = 1f,
            error = null,
            gopeedTaskId = null,
            downloadedBytes = bytes,
            totalBytes = bytes,
            speedBytesPerSec = 0L,
        )
    }

    private fun filenameEntry(
        kind: String,
        mediaTitle: String,
        file: File,
        namePattern: Regex,
        bytes: Long,
    ): ExtensionDownloadEntry {
        val baseName = file.nameWithoutExtension
        val match = namePattern.find(baseName)
        val number = match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val rawItemTitle = match?.groupValues?.getOrNull(2)
            ?.replace('_', ' ')
            ?.trim()
            .orEmpty()
        val itemTitle = rawItemTitle.ifBlank {
            if (isVideoKind(kind)) "Episode $number" else "Chapter $number"
        }
        val mediaKey = "local_${kind.lowercase()}_${slug(mediaTitle)}"
        return ExtensionDownloadEntry(
            key = sha256("local|$kind|$mediaKey|$number|${file.name}"),
            extensionId = "local",
            extensionName = "Local files",
            mediaKey = mediaKey,
            mediaTitle = mediaTitle,
            itemTitle = itemTitle,
            itemNumber = number,
            itemUrl = "",
            isAnime = isVideoKind(kind),
            mediaKind = kind,
            thumbnailUrl = null,
            localPath = file.absolutePath,
            progress = 1f,
            status = ExtensionDownloadStatus.COMPLETED,
            downloadedBytes = bytes,
            totalBytes = bytes,
        )
    }

    private fun slug(input: String): String =
        input.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "unknown" }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
