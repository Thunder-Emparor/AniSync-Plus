package com.anisync.android.data.backup

import android.content.Context
import android.net.Uri
import com.anisync.android.extension.ExtensionDownloadEntry
import com.anisync.android.extension.ExtensionItem
import com.anisync.android.extension.ExtensionRepo
import com.anisync.android.data.local.AppDatabase
import com.anisync.android.data.local.entity.SavedForumThreadEntity
import com.anisync.android.extension.ExtensionRepository
import kotlinx.coroutines.flow.first
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AnymeX-style backup & restore: one versioned JSON file the user saves
 * wherever they like (SAF), containing settings/preferences, extension
 * repositories + installed-extension list, the downloads index (not the
 * media files), tracker library/profile caches and progress-bearing
 * local state.
 *
 * Credentials are NEVER exported: auth preference files are excluded
 * wholesale, and any key that looks like a token/secret/password (also
 * nested inside JSON-string preference values, e.g. tracker options) is
 * scrubbed on export and refused on import. Restoring keeps the current
 * login untouched; on a fresh install the user signs in again and the
 * restored library/settings are already there.
 */
@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val extensionRepository: ExtensionRepository,
    private val database: AppDatabase,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true }
    private val metaPrefs = context.getSharedPreferences(META_PREFS, Context.MODE_PRIVATE)

    @Serializable
    data class BackupPayload(
        val format: String = FORMAT,
        val version: Int = VERSION,
        val createdAtMs: Long = 0L,
        val appVersionName: String = "",
        /** prefsFile -> key -> {t: type, v: value} */
        val preferences: Map<String, Map<String, PrefValue>> = emptyMap(),
        val extensionRepos: List<ExtensionRepo> = emptyList(),
        val installedExtensions: List<ExtensionItem> = emptyList(),
        val downloadsIndex: List<ExtensionDownloadEntry> = emptyList(),
        val downloadRootPath: String = "",
        /** Display names only ("AniList: name"), never credentials. */
        val accountNames: List<String> = emptyList(),
        val savedForumThreads: List<SavedThreadDto> = emptyList(),
    )

    @Serializable
    data class SavedThreadDto(
        val threadId: Int,
        val title: String,
        val authorName: String,
        val authorAvatarUrl: String? = null,
        val replyCount: Int = 0,
        val viewCount: Int = 0,
        val likeCount: Int = 0,
        val isLiked: Boolean = false,
        val isLocked: Boolean = false,
        val repliedAt: Long? = null,
        val replyUserName: String? = null,
        val replyUserAvatarUrl: String? = null,
        val mediaTitle: String? = null,
        val mediaCoverUrl: String? = null,
        val savedAt: Long = 0L,
    )

    @Serializable
    data class PrefValue(
        /** s=String i=Int l=Long f=Float b=Boolean ss=StringSet */
        val t: String,
        val v: JsonElement,
    )

    data class BackupPreview(
        val createdAtMs: Long,
        val appVersionName: String,
        val preferenceFiles: Int,
        val preferenceKeys: Int,
        val extensionRepos: Int,
        val installedExtensions: Int,
        val downloads: Int,
        val savedThreads: Int,
        val accountNames: List<String>,
        val payload: BackupPayload,
    )

    data class RestoreResult(
        val preferenceFiles: Int,
        val extensionRepos: Int,
        val installedExtensions: Int,
        val downloads: Int,
    )

    val lastBackupAtMs: Long get() = metaPrefs.getLong(KEY_LAST_BACKUP_AT, 0L)
    val lastBackupName: String get() = metaPrefs.getString(KEY_LAST_BACKUP_NAME, "").orEmpty()

    fun suggestedFileName(): String {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
            .format(java.util.Date())
        return "anisync-plus-backup-$stamp.json"
    }

    /** Builds the backup document. Throws on failure. */
    suspend fun buildBackupJson(): String = withContext(Dispatchers.IO) {
        val payload = BackupPayload(
            createdAtMs = System.currentTimeMillis(),
            appVersionName = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull().orEmpty(),
            preferences = collectPreferences(),
            extensionRepos = extensionRepository.repos.value,
            installedExtensions = extensionRepository.extensions.value
                .filter { it.status != com.anisync.android.extension.ExtensionStatus.AVAILABLE },
            downloadsIndex = extensionRepository.downloads.value.values.toList(),
            downloadRootPath = extensionRepository.downloadRootPath.value,
            accountNames = collectAccountNames(),
            savedForumThreads = runCatching {
                database.savedForumThreadDao().getAll().first().map { thread ->
                    SavedThreadDto(
                        threadId = thread.threadId,
                        title = thread.title,
                        authorName = thread.authorName,
                        authorAvatarUrl = thread.authorAvatarUrl,
                        replyCount = thread.replyCount,
                        viewCount = thread.viewCount,
                        likeCount = thread.likeCount,
                        isLiked = thread.isLiked,
                        isLocked = thread.isLocked,
                        repliedAt = thread.repliedAt,
                        replyUserName = thread.replyUserName,
                        replyUserAvatarUrl = thread.replyUserAvatarUrl,
                        mediaTitle = thread.mediaTitle,
                        mediaCoverUrl = thread.mediaCoverUrl,
                        savedAt = thread.savedAt,
                    )
                }
            }.getOrDefault(emptyList()),
        )
        json.encodeToString(payload)
    }

    suspend fun exportTo(uri: Uri): Result<String> = runCatching {
        val text = buildBackupJson()
        withContext(Dispatchers.IO) {
            val out = context.contentResolver.openOutputStream(uri, "wt")
                ?: error("Could not open the chosen file for writing")
            out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        }
        val name = queryDisplayName(uri) ?: suggestedFileName()
        metaPrefs.edit()
            .putLong(KEY_LAST_BACKUP_AT, System.currentTimeMillis())
            .putString(KEY_LAST_BACKUP_NAME, name)
            .apply()
        name
    }

    /** Reads + validates a backup file and summarises it for confirmation. */
    suspend fun readPreview(uri: Uri): Result<BackupPreview> = runCatching {
        val text = withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Could not open the chosen file")
            input.use { it.readBytes().toString(Charsets.UTF_8) }
        }
        check(text.length <= MAX_BACKUP_BYTES) { "Backup file is too large" }
        val payload = runCatching { json.decodeFromString<BackupPayload>(text) }
            .getOrElse { error("Not a valid AniSync Plus backup file") }
        check(payload.format == FORMAT) { "Not an AniSync Plus backup (format mismatch)" }
        check(payload.version in 1..VERSION) {
            "Backup version ${payload.version} is newer than this app understands"
        }
        BackupPreview(
            createdAtMs = payload.createdAtMs,
            appVersionName = payload.appVersionName,
            preferenceFiles = payload.preferences.size,
            preferenceKeys = payload.preferences.values.sumOf { it.size },
            extensionRepos = payload.extensionRepos.size,
            installedExtensions = payload.installedExtensions.size,
            downloads = payload.downloadsIndex.size,
            savedThreads = payload.savedForumThreads.size,
            accountNames = payload.accountNames.ifEmpty { accountNamesFrom(payload) },
            payload = payload,
        )
    }

    /**
     * Applies a previewed backup. [merge] keeps current values and only
     * adds what's missing; otherwise local data is replaced. Current
     * login tokens are never touched either way.
     */
    suspend fun restore(preview: BackupPreview, merge: Boolean): Result<RestoreResult> =
        runCatching {
            val payload = preview.payload
            withContext(Dispatchers.IO) {
                applyPreferences(payload.preferences, merge)
            }
            extensionRepository.restoreExtensionData(
                repos = payload.extensionRepos,
                extensions = payload.installedExtensions,
                merge = merge,
            )
            extensionRepository.restoreDownloadsIndex(payload.downloadsIndex, merge = merge)
            if (!merge && payload.downloadRootPath.isNotBlank()) {
                extensionRepository.setDownloadRootPath(payload.downloadRootPath)
            }
            runCatching {
                val dao = database.savedForumThreadDao()
                if (!merge) dao.deleteAll()
                payload.savedForumThreads.forEach { thread ->
                    dao.insert(
                        SavedForumThreadEntity(
                            threadId = thread.threadId,
                            title = thread.title,
                            authorName = thread.authorName,
                            authorAvatarUrl = thread.authorAvatarUrl,
                            replyCount = thread.replyCount,
                            viewCount = thread.viewCount,
                            likeCount = thread.likeCount,
                            isLiked = thread.isLiked,
                            isLocked = thread.isLocked,
                            repliedAt = thread.repliedAt,
                            replyUserName = thread.replyUserName,
                            replyUserAvatarUrl = thread.replyUserAvatarUrl,
                            mediaTitle = thread.mediaTitle,
                            mediaCoverUrl = thread.mediaCoverUrl,
                            savedAt = thread.savedAt,
                        )
                    )
                }
            }
            // Reconcile restored index with files actually on storage.
            extensionRepository.rescanDownloads(force = true)
            RestoreResult(
                preferenceFiles = payload.preferences.size,
                extensionRepos = payload.extensionRepos.size,
                installedExtensions = payload.installedExtensions.size,
                downloads = payload.downloadsIndex.size,
            )
        }

    // ── preferences collect / apply ─────────────────────────────────────

    private fun collectPreferences(): Map<String, Map<String, PrefValue>> {
        val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
        val names = prefsDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".xml") }
            ?.map { it.name.removeSuffix(".xml") }
            .orEmpty()
            .filter {
                it !in EXCLUDED_PREF_FILES && !isSecretName(it) && it != META_PREFS &&
                    !EXCLUDED_PREF_FILE_PATTERNS.any { pattern -> pattern.matches(it) }
            }
            .sorted()
        val out = LinkedHashMap<String, Map<String, PrefValue>>()
        for (name in names) {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val entries = LinkedHashMap<String, PrefValue>()
            for ((key, value) in prefs.all) {
                if (isSecretName(key) || key in EXCLUDED_PREF_KEYS) continue
                val prefValue = when (value) {
                    is String -> PrefValue("s", JsonPrimitive(scrubJsonSecrets(value)))
                    is Int -> PrefValue("i", JsonPrimitive(value))
                    is Long -> PrefValue("l", JsonPrimitive(value))
                    is Float -> PrefValue("f", JsonPrimitive(value.toDouble()))
                    is Boolean -> PrefValue("b", JsonPrimitive(value))
                    is Set<*> -> PrefValue(
                        "ss",
                        JsonArray(value.filterIsInstance<String>().map { JsonPrimitive(it) }),
                    )
                    else -> continue
                }
                entries[key] = prefValue
            }
            if (entries.isNotEmpty()) out[name] = entries
        }
        return out
    }

    private fun applyPreferences(
        preferences: Map<String, Map<String, PrefValue>>,
        merge: Boolean,
    ) {
        for ((name, entries) in preferences) {
            if (name in EXCLUDED_PREF_FILES || isSecretName(name) || name == META_PREFS ||
                EXCLUDED_PREF_FILE_PATTERNS.any { it.matches(name) }
            ) {
                continue
            }
            // extensions_store_v2 is restored through the repository so its
            // in-memory flows stay consistent; still apply raw keys other
            // than repos/extensions which the repository owns.
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val editor = prefs.edit()
            if (!merge) {
                // Preserve any secret keys already on this device.
                val preserved = prefs.all.filterKeys { isSecretName(it) }
                editor.clear()
                preserved.forEach { (key, value) -> putRaw(editor, key, value) }
            }
            for ((key, prefValue) in entries) {
                if (isSecretName(key) || key in EXCLUDED_PREF_KEYS) continue
                if (merge && prefs.contains(key)) continue
                when (prefValue.t) {
                    "s" -> (prefValue.v as? JsonPrimitive)?.contentOrNull?.let {
                        editor.putString(key, scrubJsonSecrets(it))
                    }
                    "i" -> (prefValue.v as? JsonPrimitive)?.longOrNull?.let {
                        editor.putInt(key, it.toInt())
                    }
                    "l" -> (prefValue.v as? JsonPrimitive)?.longOrNull?.let {
                        editor.putLong(key, it)
                    }
                    "f" -> (prefValue.v as? JsonPrimitive)?.doubleOrNull?.let {
                        editor.putFloat(key, it.toFloat())
                    }
                    "b" -> (prefValue.v as? JsonPrimitive)?.booleanOrNull?.let {
                        editor.putBoolean(key, it)
                    }
                    "ss" -> (prefValue.v as? JsonArray)?.let { array ->
                        editor.putStringSet(
                            key,
                            array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet(),
                        )
                    }
                }
            }
            editor.commit()
        }
    }

    private fun putRaw(
        editor: android.content.SharedPreferences.Editor,
        key: String,
        value: Any?,
    ) {
        when (value) {
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
    }

    /** Account display names from local meta/caches; no credentials. */
    private fun collectAccountNames(): List<String> {
        val names = mutableListOf<String>()
        runCatching {
            val raw = context.getSharedPreferences("anisync_accounts", Context.MODE_PRIVATE)
                .getString("accounts", null)
            if (!raw.isNullOrBlank()) {
                val array = json.parseToJsonElement(raw) as? JsonArray
                array?.forEach { element ->
                    val obj = element as? JsonObject ?: return@forEach
                    val name = (obj["name"] as? JsonPrimitive)?.contentOrNull
                    if (!name.isNullOrBlank()) names += "AniList: $name"
                }
            }
        }
        runCatching {
            val prefs = context.getSharedPreferences("yugen_trackers_store", Context.MODE_PRIVATE)
            prefs.all.forEach { (key, value) ->
                if (!key.startsWith("prof_") || value !is String) return@forEach
                val obj = runCatching { json.parseToJsonElement(value).jsonObject }.getOrNull()
                    ?: return@forEach
                val name = (obj["name"] as? JsonPrimitive)?.contentOrNull
                if (!name.isNullOrBlank()) names += "${key.removePrefix("prof_")}: $name"
            }
        }
        return names.distinct()
    }

    private fun accountNamesFrom(payload: BackupPayload): List<String> {
        val names = mutableListOf<String>()
        // AniList accounts meta (names/ids only; tokens live elsewhere).
        val accountsJson = payload.preferences["anisync_accounts"]?.get("accounts")
            ?.v as? JsonPrimitive
        accountsJson?.contentOrNull?.let { raw ->
            runCatching {
                val array = json.parseToJsonElement(raw) as? JsonArray
                array?.forEach { element ->
                    val obj = element as? JsonObject ?: return@forEach
                    val name = (obj["name"] as? JsonPrimitive)?.contentOrNull
                    if (!name.isNullOrBlank()) names += "AniList: $name"
                }
            }
        }
        // Tracker profiles cached by the hub / Simkl.
        payload.preferences["yugen_trackers_store"]?.forEach { (key, value) ->
            if (!key.startsWith("prof_")) return@forEach
            val raw = (value.v as? JsonPrimitive)?.contentOrNull ?: return@forEach
            runCatching {
                val obj = json.parseToJsonElement(raw).jsonObject
                val name = (obj["name"] as? JsonPrimitive)?.contentOrNull
                val provider = key.removePrefix("prof_")
                if (!name.isNullOrBlank()) names += "$provider: $name"
            }
        }
        return names.distinct()
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull()

    companion object {
        const val FORMAT = "anisync-plus-backup"
        const val VERSION = 1
        private const val MAX_BACKUP_BYTES = 64 * 1024 * 1024
        private const val META_PREFS = "backup_meta"
        private const val KEY_LAST_BACKUP_AT = "last_backup_at_ms"
        private const val KEY_LAST_BACKUP_NAME = "last_backup_name"

        /** Files that hold credentials or device-bound secrets. */
        private val EXCLUDED_PREF_FILES = setOf(
            "auth_prefs", // AniList tokens (encrypted)
            // Identity metadata without tokens would create a phantom
            // logged-in state; names travel in accountNames instead.
            "anisync_accounts",
            // Cache / device state, refetched or meaningless elsewhere.
            "freshness", "request_ledger", "rate_limit", "planning_premieres",
            "notification_cadence", "anisync_prefs", "recap_notices",
            "whats_new", "anisync_widget_state",
            // Extension/source session material.
            "rebuild_preference", "cloudstream_app_compat",
            "com.anisync.plus_preferences",
        )

        /** Credential / device-security keys inside otherwise-safe files. */
        private val EXCLUDED_PREF_KEYS = setOf(
            "catbox_userhash", "custom_host_auth",
            "app_lock_enabled", "dev_tools_unlocked",
        )

        /** Plugin storage can hold site cookies/sessions under any key. */
        private val EXCLUDED_PREF_FILE_PATTERNS = listOf(
            Regex("ln_.*_(storage|localStorage)"),
        )

        private val SECRET_NAME = Regex(
            "(?i)(token|secret|password|passwd|verifier|api[_-]?key|authorization|cookie|credential|private[_-]?key|userhash|_auth$)"
        )

        fun isSecretName(name: String): Boolean = SECRET_NAME.containsMatchIn(name)

        /**
         * Removes secret-named keys nested inside a JSON-string value
         * (e.g. tracker options carrying a custom client secret).
         * Non-JSON strings pass through unchanged.
         */
        fun scrubJsonSecrets(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return raw
            val parser = Json { ignoreUnknownKeys = true; isLenient = true }
            val element = runCatching { parser.parseToJsonElement(trimmed) }.getOrNull()
                ?: return raw
            val scrubbed = scrubElement(element)
            return if (scrubbed == element) raw else scrubbed.toString()
        }

        private fun scrubElement(element: JsonElement): JsonElement = when (element) {
            is JsonObject -> buildJsonObject {
                element.forEach { (key, value) ->
                    if (!isSecretName(key)) put(key, scrubElement(value))
                }
            }
            is JsonArray -> JsonArray(element.map { scrubElement(it) })
            else -> element
        }
    }
}
