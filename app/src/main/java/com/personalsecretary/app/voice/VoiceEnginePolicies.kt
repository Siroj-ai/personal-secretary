package com.personalsecretary.app.voice

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

internal const val KOKORO_ARCHIVE_SHA256 = "72c347230107ef8a31098ec4d468a605244beef5f1ed00db97efa13518800653"

internal fun fileSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    FileInputStream(file).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun matchesSha256(file: File, expectedSha256: String): Boolean =
    expectedSha256.matches(Regex("(?i)[a-f0-9]{64}")) &&
        fileSha256(file).equals(expectedSha256, ignoreCase = true)

internal fun hasRequiredKokoroFiles(fileNames: Set<String>): Boolean {
    val hasModel = "model.int8.onnx" in fileNames || "model.onnx" in fileNames
    val hasLexicon = "lexicon-us-en.txt" in fileNames ||
        "lexicon-gb-en.txt" in fileNames ||
        "lexicon.txt" in fileNames
    return hasModel && "voices.bin" in fileNames && "tokens.txt" in fileNames && hasLexicon
}

internal fun hasAllMultiLangKokoroFiles(fileNames: Set<String>): Boolean {
    val hasModel = "model.int8.onnx" in fileNames || "model.onnx" in fileNames
    return hasModel &&
        "voices.bin" in fileNames &&
        "tokens.txt" in fileNames &&
        "lexicon-us-en.txt" in fileNames &&
        "lexicon-gb-en.txt" in fileNames
}

internal inline fun <T> withKokoroDownloadCleanup(
    archive: File,
    stagingDir: File,
    block: () -> T
): T = try {
    block()
} finally {
    runCatching { archive.delete() }
    runCatching { stagingDir.deleteRecursively() }
}

internal fun rankDefaultGoogleVoices(voices: List<GoogleVoiceOption>): List<GoogleVoiceOption> =
    voices.sortedWith(
        compareBy<GoogleVoiceOption> { it.requiresNetwork }
            .thenByDescending { it.isHighQuality }
    )

internal fun selectGoogleVoiceName(voices: List<GoogleVoiceOption>, explicitName: String): String? =
    explicitName.takeIf { it.isNotBlank() && voices.any { voice -> voice.name == it } }
        ?: rankDefaultGoogleVoices(voices).firstOrNull()?.name

internal class ReleaseOnce(private val releaseAction: () -> Unit) {
    private val released = AtomicBoolean(false)

    fun release() {
        if (released.compareAndSet(false, true)) releaseAction()
    }
}

internal fun <T : Any> clearActiveBeforeRelease(
    active: T?,
    target: T,
    clearActive: () -> Unit,
    release: () -> Unit
) {
    if (active === target) clearActive()
    release()
}

internal fun <T> replaceFailedEngine(
    failedEngine: T?,
    shutdown: (T) -> Unit,
    createFallback: () -> T
): T {
    if (failedEngine != null) runCatching { shutdown(failedEngine) }
    return createFallback()
}

internal suspend fun releaseUnderMutex(mutex: Mutex, release: () -> Unit) {
    mutex.withLock { release() }
}
