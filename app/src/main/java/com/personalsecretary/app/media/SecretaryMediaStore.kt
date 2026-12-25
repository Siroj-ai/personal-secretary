package com.personalsecretary.app.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.personalsecretary.app.data.SecretaryVideoSlot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

class SecretaryMediaStore(private val context: Context) {

    private val videoDir: File by lazy {
        File(context.filesDir, "secretary_flow_videos").apply { mkdirs() }
    }

    private val modelsDir: File by lazy {
        val ext = context.getExternalFilesDir("models")
        (ext ?: File(context.filesDir, "models")).apply { mkdirs() }
    }

    /**
     * Copies a Google Flow generated MP4 into private, backup-excluded app storage
     * so playback remains reliable even if the gallery/download copy is moved.
     */
    suspend fun importGoogleFlowVideo(slot: SecretaryVideoSlot, sourceUri: Uri): Result<String> =
        importVideoByKey(slot.slotKey, sourceUri).map { it.second }

    suspend fun importVideoByKey(slotKey: String, sourceUri: Uri): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val maxBytes = 250L * 1024L * 1024L // 250 MB safety cap for executive loops
                val displayName = queryDisplayName(sourceUri) ?: "$slotKey.mp4"
                val declaredSize = queryFileSize(sourceUri)
                if (declaredSize != null && declaredSize > maxBytes) {
                    throw IllegalArgumentException("Video exceeds 250 MB limit ($displayName). Please trim your Google Flow clip.")
                }

                val targetFile = File(videoDir, uniqueVideoFileName(slotKey))
                val tmpFile = File(videoDir, "${targetFile.name}.tmp")
                val input = context.contentResolver.openInputStream(sourceUri)
                    ?: throw IllegalStateException("Could not open selected video file.")

                copyStreamAtomically(
                    input = input,
                    tempFile = tmpFile,
                    targetFile = targetFile,
                    maxBytes = maxBytes,
                    minimumBytes = 1024L,
                    tooLargeMessage = { "Video exceeds 250 MB safety limit." },
                    tooSmallMessage = { "Selected video appears empty or unreadable." }
                )
                displayName to targetFile.absolutePath
            }
        }

    suspend fun importLocalVideoFileByKey(slotKey: String, sourceFile: File): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val maxBytes = 250L * 1024L * 1024L
                require(sourceFile.exists() && sourceFile.isFile && sourceFile.canRead()) {
                    "Cannot read ${sourceFile.name}"
                }
                if (sourceFile.length() > maxBytes) {
                    throw IllegalArgumentException("${sourceFile.name} exceeds 250 MB limit.")
                }
                val targetFile = File(videoDir, uniqueVideoFileName(slotKey))
                val tmpFile = File(videoDir, "${targetFile.name}.tmp")
                sourceFile.inputStream().use { input ->
                    copyStreamAtomically(
                        input = input,
                        tempFile = tmpFile,
                        targetFile = targetFile,
                        maxBytes = maxBytes,
                        minimumBytes = 1024L,
                        tooLargeMessage = { "${sourceFile.name} exceeds 250 MB limit." },
                        tooSmallMessage = { "${sourceFile.name} appears empty or unreadable." }
                    )
                }
                targetFile.absolutePath
            }
        }

    fun queryVideoDisplayName(uri: Uri): String? = queryDisplayName(uri)

    fun scanCompanionVideoDirectories(): List<File> {
        val dirs = listOf(
            File("/sdcard/Download/DigitalCompanionVideos"),
            File("/sdcard/Downloads/DigitalCompanionVideos"),
            File("/sdcard/Movies/DigitalCompanion"),
            File("/sdcard/DCIM/DigitalCompanion"),
            File("/sdcard/Download")
        )
        val found = mutableListOf<File>()
        for (dir in dirs) {
            if (!dir.exists() || !dir.isDirectory || !dir.canRead()) continue
            runCatching {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && f.canRead() && f.name.endsWith(".mp4", ignoreCase = true) && f.length() > 1024L) {
                        if (dir.name.equals("Download", ignoreCase = true)) {
                            val low = f.name.lowercase(java.util.Locale.US)
                            if (low.startsWith("dc_") || low.startsWith("companion_")) found += f
                        } else {
                            found += f
                        }
                    }
                }
            }
        }
        return found.distinctBy { it.name.lowercase(java.util.Locale.US) }.sortedBy { it.name }
    }

    suspend fun deleteSlotVideo(path: String?) = withMediaIo {
        deleteOwnedVideoFile(path, videoDir)
    }

    /**
     * Imports a user-selected `.litertlm` model into app-accessible storage so LiteRT-LM
     * can open it directly by absolute file path without SAF permission expiry.
     */
    suspend fun importLiteRtModel(
        sourceUri: Uri,
        onProgress: (copiedMb: Long, totalMb: Long?) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = (queryDisplayName(sourceUri) ?: "gemma-4-E4B-it.litertlm")
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            require(isSupportedModelFileName(fileName)) {
                "Please select a .litertlm model file (e.g. gemma-4-E4B-it.litertlm)."
            }
            val declaredSize = queryFileSize(sourceUri)
            val totalMb = declaredSize?.let { it / (1024L * 1024L) }

            val targetFile = File(modelsDir, fileName)
            val tmpFile = File(modelsDir, "$fileName.${UUID.randomUUID()}.importing")
            var lastReportedMb = -1L
            val input = context.contentResolver.openInputStream(sourceUri)
                ?: throw IllegalStateException("Cannot read selected model file.")
            val copied = copyStreamAtomically(
                input = input,
                tempFile = tmpFile,
                targetFile = targetFile
            ) { copiedBytes ->
                val mb = copiedBytes / (1024L * 1024L)
                if (mb != lastReportedMb && (mb % 25L == 0L || lastReportedMb < 0)) {
                    lastReportedMb = mb
                    onProgress(mb, totalMb)
                }
            }
            onProgress(copied / (1024L * 1024L), totalMb)
            targetFile.absolutePath
        }
    }

    fun scanKnownModelPaths(): List<File> {
        val candidates = mutableListOf<File>()
        val dirs = listOfNotNull(
            modelsDir,
            File(context.filesDir, "models"),
            File("/sdcard/Download"),
            File("/sdcard/Downloads"),
            File("/sdcard/Models"),
            File("/sdcard/Documents")
        )
        for (dir in dirs) {
            if (!dir.exists() || !dir.isDirectory || !dir.canRead()) continue
            runCatching {
                dir.listFiles()?.forEach { f ->
                    if (f.isFile && f.canRead() && isSupportedModelFileName(f.name)) {
                        candidates += f
                    }
                }
            }
        }
        return candidates.distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }
    }

    fun getAppModelsDirectory(): File = modelsDir

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun queryFileSize(uri: Uri): Long? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
        }.getOrNull()
    }
}

internal fun isSupportedModelFileName(fileName: String): Boolean =
    fileName.endsWith(".litertlm", ignoreCase = true)

internal fun uniqueVideoFileName(slotKey: String, uniqueSuffix: String = UUID.randomUUID().toString()): String =
    "flow_${slotKey}_$uniqueSuffix.mp4"

/**
 * Copies into a same-directory temporary file and installs it only after the entire input has
 * been validated. If a destination already exists, keep a recoverable backup until replacement
 * succeeds so a failed import never destroys the working file.
 */
internal fun copyStreamAtomically(
    input: InputStream,
    tempFile: File,
    targetFile: File,
    maxBytes: Long? = null,
    minimumBytes: Long = 0L,
    tooLargeMessage: () -> String = { "Imported file exceeds the supported size limit." },
    tooSmallMessage: () -> String = { "Selected file appears empty or unreadable." },
    onBytesCopied: (Long) -> Unit = {}
): Long {
    var copied = 0L
    var backupFile: File? = null
    var installed = false
    try {
        tempFile.parentFile?.mkdirs()
        targetFile.parentFile?.mkdirs()
        input.use { source ->
            tempFile.outputStream().buffered().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    copied += read
                    if (maxBytes != null && copied > maxBytes) {
                        throw IllegalArgumentException(tooLargeMessage())
                    }
                    output.write(buffer, 0, read)
                    onBytesCopied(copied)
                }
            }
        }
        if (copied < minimumBytes) {
            throw IllegalArgumentException(tooSmallMessage())
        }

        if (targetFile.exists()) {
            backupFile = File(targetFile.parentFile, "${targetFile.name}.${UUID.randomUUID()}.backup")
            moveFile(targetFile, backupFile!!)
        }
        moveFile(tempFile, targetFile)
        installed = true
        backupFile?.delete()
        backupFile = null
        return copied
    } catch (error: Throwable) {
        backupFile?.let { backup ->
            if (backup.exists()) {
                if (targetFile.exists()) targetFile.delete()
                runCatching { moveFile(backup, targetFile) }
            }
        }
        throw error
    } finally {
        if (tempFile.exists()) tempFile.delete()
        if (!installed && backupFile?.exists() == true && !targetFile.exists()) {
            runCatching { moveFile(backupFile!!, targetFile) }
        }
    }
}

internal fun moveFileWithFallback(
    source: File,
    target: File,
    atomicMove: (File, File) -> Unit,
    fallbackMove: (File, File) -> Boolean
) {
    try {
        atomicMove(source, target)
    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
        requireFallbackMove(source, target, fallbackMove)
    } catch (_: UnsupportedOperationException) {
        requireFallbackMove(source, target, fallbackMove)
    }
}

private fun requireFallbackMove(source: File, target: File, fallbackMove: (File, File) -> Boolean) {
    if (!fallbackMove(source, target)) {
        throw IllegalStateException("Could not install imported file at ${target.absolutePath}.")
    }
}

private fun moveFile(source: File, target: File) = moveFileWithFallback(
    source = source,
    target = target,
    atomicMove = { from, to ->
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        Unit
    },
    fallbackMove = { from, to -> from.renameTo(to) }
)

internal fun deleteOwnedVideoFile(path: String?, videoDir: File): Boolean {
    if (path.isNullOrBlank()) return false
    return runCatching {
        val rootPath = videoDir.canonicalPath + File.separator
        val file = File(path)
        file.exists() && file.canonicalPath.startsWith(rootPath) && file.delete()
    }.getOrDefault(false)
}

internal suspend fun <T> withMediaIo(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    block: suspend () -> T
): T = withContext(dispatcher) { block() }
