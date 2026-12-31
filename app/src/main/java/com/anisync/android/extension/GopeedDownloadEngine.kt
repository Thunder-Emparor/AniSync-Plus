package com.anisync.android.extension

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.core.content.ContextCompat
import com.gopeed.libgopeed.InvokeResultListener
import com.gopeed.libgopeed.Libgopeed
import com.gopeed.libgopeed.TaskEventListener
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class GopeedTaskSnapshot(
    val id: String,
    val status: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val errorMessage: String? = null,
    val outputFilePath: String? = null,
)

/**
 * Wraps the native `GopeedLab/gopeed` Go mobile engine (`libgopeed.aar` -> `com.gopeed.libgopeed.Libgopeed`),
 * running in-process for multi-connection HTTP/HLS downloads with real-time progress, pause/resume,
 * and AnymeX-style `Anime/` and `Manga/` folder organization.
 */
class GopeedDownloadEngine(
    private val context: Context,
    private val json: Json,
) {
    private val started = AtomicBoolean(false)
    private val reqCounter = AtomicLong(1L)

    /**
     * Single shared listener instances registered with Go Mobile (`go.Seq.tracker`).
     * Reusing one listener with [pendingInvokes] prevents per-call anonymous listener leaks in
     * `go.Seq.RefTracker.javaRefs` that previously retained suspended coroutines across polls.
     */
    private val pendingInvokes = ConcurrentHashMap<Long, CancellableContinuation<String>>()
    private val sharedInvokeListener = object : InvokeResultListener {
        override fun onResult(requestID: Long, success: Boolean, payload: String?) {
            val cont = pendingInvokes.remove(requestID) ?: return
            if (!cont.isActive) return
            if (success) {
                cont.resume(payload.orEmpty())
            } else {
                cont.resumeWithException(IllegalStateException(payload ?: "Gopeed invoke failed"))
            }
        }
    }
    private val sharedTaskEventListener = object : TaskEventListener {
        override fun onTaskEvent(payload: String?) {
            if (payload.isNullOrBlank()) return
            parseTaskEvent(payload)?.let { snap ->
                _taskEvents.tryEmit(snap)
            }
        }
    }

    private val _taskEvents = MutableSharedFlow<GopeedTaskSnapshot>(extraBufferCapacity = 64)
    val taskEvents: SharedFlow<GopeedTaskSnapshot> = _taskEvents.asSharedFlow()

    @Synchronized
    fun ensureStarted(downloadRoot: File) {
        if (started.get()) return
        val storageDir = File(context.filesDir, "gopeed_state").apply { mkdirs() }
        val tempDir = File(context.cacheDir, "gopeed_tmp").apply { mkdirs() }
        ensureDownloadSubfolders(downloadRoot)

        val startConfig = buildJsonObject {
            put("network", "tcp")
            put("address", "127.0.0.1:0")
            put("apiEnable", false)
            put("refreshInterval", 350)
            put("storage", "bolt")
            put("storageDir", storageDir.absolutePath)
            put("tempDir", tempDir.absolutePath)
            put(
                "downloadConfig",
                buildJsonObject {
                    put("downloadDir", downloadRoot.absolutePath)
                    put("maxRunning", 8)
                    put(
                        "protocolConfig",
                        buildJsonObject {
                            put(
                                "http",
                                buildJsonObject {
                                    put("connections", 16)
                                }
                            )
                        }
                    )
                }
            )
        }.toString()

        Libgopeed.start(startConfig)
        started.set(true)

        val mask = Libgopeed.liveActivityTaskEventMask()
        Libgopeed.subscribeTaskEvents(mask, sharedTaskEventListener)
    }

    suspend fun createHttpTask(
        url: String,
        targetDir: File,
        fileName: String,
        headers: Map<String, String> = emptyMap(),
        downloadRoot: File,
        connections: Int = 16,
    ): String = withContext(Dispatchers.IO) {
        ensureStarted(downloadRoot)
        targetDir.mkdirs()

        val body = buildJsonObject {
            put(
                "req",
                buildJsonObject {
                    put("url", url)
                    put(
                        "extra",
                        buildJsonObject {
                            put("method", "GET")
                            put(
                                "header",
                                buildJsonObject {
                                    headers.forEach { (k, v) ->
                                        if (v.isNotBlank()) put(k, v)
                                    }
                                }
                            )
                        }
                    )
                }
            )
            put(
                "opts",
                buildJsonObject {
                    put("name", fileName)
                    put("path", targetDir.absolutePath)
                    put("skipAutoCategorize", true)
                    put(
                        "extra",
                        buildJsonObject {
                            put("connections", connections)
                        }
                    )
                }
            )
        }.toString()

        val resJson = invoke("POST", "/api/v1/tasks", "", body)
        val root = json.parseToJsonElement(resJson).jsonObject
        val code = root["code"]?.jsonPrimitive?.content?.toIntOrNull() ?: -1
        if (code != 0) {
            error(root["msg"]?.jsonPrimitive?.content ?: "Gopeed task creation failed ($code)")
        }
        root["data"]?.jsonPrimitive?.content ?: error("Missing task id from Gopeed")
    }

    suspend fun awaitTaskCompletion(
        taskId: String,
        onProgress: suspend (GopeedTaskSnapshot) -> Unit,
    ): GopeedTaskSnapshot = withContext(Dispatchers.IO) {
        var latest = getTask(taskId)
        onProgress(latest)
        while (true) {
            when (latest.status) {
                "done" -> return@withContext latest
                "error" -> error(latest.errorMessage ?: "Download failed")
            }
            val eventSnap = withTimeoutOrNull(if (latest.status == "pause") 5_000L else 1_200L) {
                _taskEvents.firstOrNull { it.id == taskId }
            }
            val next = eventSnap ?: runCatching { getTask(taskId) }.getOrNull()
            if (next != null) {
                latest = next
                onProgress(latest)
            } else if (latest.status == "pause") {
                delay(1_500L)
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("Unreachable")
    }

    suspend fun getTask(taskId: String): GopeedTaskSnapshot = withContext(Dispatchers.IO) {
        val raw = invoke("GET", "/api/v1/tasks/$taskId", "", "")
        val root = json.parseToJsonElement(raw).jsonObject
        val code = root["code"]?.jsonPrimitive?.content?.toIntOrNull() ?: -1
        if (code != 0) {
            error(root["msg"]?.jsonPrimitive?.content ?: "Task lookup failed")
        }
        val taskObj = root["data"]?.jsonObject ?: error("Empty task data")
        parseTaskObject(taskObj)
    }

    suspend fun pauseTask(taskId: String) = withContext(Dispatchers.IO) {
        runCatching { invoke("PUT", "/api/v1/tasks/$taskId/pause", "", "") }
    }

    suspend fun continueTask(taskId: String) = withContext(Dispatchers.IO) {
        runCatching { invoke("PUT", "/api/v1/tasks/$taskId/continue", "", "") }
    }

    suspend fun deleteTask(taskId: String, force: Boolean = true) = withContext(Dispatchers.IO) {
        runCatching {
            val query = if (force) "force=true" else ""
            invoke("DELETE", "/api/v1/tasks/$taskId", query, "")
        }
    }

    fun shutdown() {
        if (started.compareAndSet(true, false)) {
            runCatching { Libgopeed.stop() }
        }
    }

    private suspend fun invoke(method: String, path: String, query: String, body: String): String =
        suspendCancellableCoroutine { cont: CancellableContinuation<String> ->
            val reqId = reqCounter.getAndIncrement()
            pendingInvokes[reqId] = cont
            cont.invokeOnCancellation { pendingInvokes.remove(reqId) }
            Libgopeed.invokeAsync(
                method,
                path,
                query,
                body,
                reqId,
                sharedInvokeListener
            )
        }

    private fun parseTaskEvent(raw: String): GopeedTaskSnapshot? = runCatching {
        val obj = json.parseToJsonElement(raw).jsonObject
        val taskObj = obj["Task"]?.jsonObject ?: obj["task"]?.jsonObject ?: return null
        parseTaskObject(taskObj)
    }.getOrNull()

    private fun parseTaskObject(taskObj: JsonObject): GopeedTaskSnapshot {
        val id = taskObj["id"]?.jsonPrimitive?.content.orEmpty()
        val status = taskObj["status"]?.jsonPrimitive?.content.orEmpty()
        val progress = taskObj["progress"] as? JsonObject
        val speed = progress?.get("speed")?.jsonPrimitive?.longOrNull ?: 0L
        val downloaded = progress?.get("downloaded")?.jsonPrimitive?.longOrNull ?: 0L
        val meta = taskObj["meta"] as? JsonObject
        val opts = meta?.get("opts") as? JsonObject
        val res = meta?.get("res") as? JsonObject
        val total = (res?.get("size")?.jsonPrimitive?.longOrNull ?: 0L)
            .coerceAtLeast(opts?.get("size")?.jsonPrimitive?.longOrNull ?: 0L)
        val errObj = taskObj["error"] as? JsonObject
        val errMsg = errObj?.get("message")?.jsonPrimitive?.content
        val path = opts?.get("path")?.jsonPrimitive?.content
        val name = opts?.get("name")?.jsonPrimitive?.content
        val outFile = if (!path.isNullOrBlank() && !name.isNullOrBlank()) {
            File(path, name).absolutePath
        } else null
        return GopeedTaskSnapshot(
            id = id,
            status = status,
            downloadedBytes = downloaded,
            totalBytes = total,
            speedBytesPerSec = speed,
            errorMessage = errMsg,
            outputFilePath = outFile,
        )
    }

    companion object {
        fun hasStoragePermissions(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return Environment.isExternalStorageManager()
            }
            val writeGranted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            return writeGranted
        }

        fun hasNotificationPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }

        fun defaultDownloadRoot(context: Context): File {
            val publicDownload = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val preferred = File(publicDownload, "AniSync")
            return if (hasStoragePermissions(context)) {
                preferred.apply { mkdirs() }
            } else {
                File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "AniSync")
                    .apply { mkdirs() }
            }
        }

        fun ensureDownloadSubfolders(rootDir: File) {
            rootDir.mkdirs()
            val animeDir = File(rootDir, "Anime").apply { mkdirs() }
            val mangaDir = File(rootDir, "Manga").apply { mkdirs() }
            val novelDir = File(rootDir, "Novel").apply { mkdirs() }
            runCatching { File(animeDir, ".nomedia").apply { if (!exists()) createNewFile() } }
            runCatching { File(mangaDir, ".nomedia").apply { if (!exists()) createNewFile() } }
            runCatching { File(novelDir, ".nomedia").apply { if (!exists()) createNewFile() } }
        }

        fun sanitizePathSegment(input: String, maxLen: Int = 72): String {
            val clean = input
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(maxLen)
                .trim()
            return clean.ifBlank { "Unknown" }
        }

        /**
         * Resolves a SAF tree URI returned by `ActivityResultContracts.OpenDocumentTree` into a
         * POSIX filesystem path for Gopeed's Go file writer when primary/external storage is selected.
         */
        fun resolveTreeUriToPath(treeUri: Uri): String? {
            if (!DocumentsContract.isTreeUri(treeUri)) return null
            val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
            val parts = docId.split(":", limit = 2)
            val volume = parts.getOrNull(0).orEmpty()
            val relPath = parts.getOrNull(1).orEmpty().trim('/')
            return if (volume.equals("primary", ignoreCase = true)) {
                val base = Environment.getExternalStorageDirectory()
                if (relPath.isEmpty()) base.absolutePath else File(base, relPath).absolutePath
            } else if (volume.isNotBlank()) {
                val sd = File("/storage/$volume")
                if (relPath.isEmpty()) sd.absolutePath else File(sd, relPath).absolutePath
            } else {
                null
            }
        }
    }
}
