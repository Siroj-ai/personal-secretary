package com.personalsecretary.app

import com.personalsecretary.app.voice.GoogleVoiceOption
import com.personalsecretary.app.voice.KOKORO_ARCHIVE_SHA256
import com.personalsecretary.app.voice.ReleaseOnce
import com.personalsecretary.app.voice.clearActiveBeforeRelease
import com.personalsecretary.app.voice.hasAllMultiLangKokoroFiles
import com.personalsecretary.app.voice.hasRequiredKokoroFiles
import com.personalsecretary.app.voice.matchesSha256
import com.personalsecretary.app.voice.rankDefaultGoogleVoices
import com.personalsecretary.app.voice.releaseUnderMutex
import com.personalsecretary.app.voice.replaceFailedEngine
import com.personalsecretary.app.voice.selectGoogleVoiceName
import com.personalsecretary.app.voice.withKokoroDownloadCleanup
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VoiceEngineLifecycleTest {

    @Test
    fun kokoroArchiveDigestIsPinnedAndMismatchIsRejected() {
        val archive = File.createTempFile("kokoro-digest", ".bin")
        try {
            archive.writeBytes(byteArrayOf())
            assertEquals("72c347230107ef8a31098ec4d468a605244beef5f1ed00db97efa13518800653", KOKORO_ARCHIVE_SHA256)
            assertFalse(matchesSha256(archive, KOKORO_ARCHIVE_SHA256))

            val emptyFileSha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
            assertTrue(matchesSha256(archive, emptyFileSha256))
            archive.writeText("tampered")
            assertFalse(matchesSha256(archive, emptyFileSha256))
        } finally {
            archive.delete()
        }
    }

    @Test
    fun archiveExtractionRequiresUniqueCoreFileRoles() {
        val duplicateOnly = setOf("model.int8.onnx", "model.onnx", "voices.bin", "tokens.txt")
        assertFalse(hasRequiredKokoroFiles(duplicateOnly))
        val withUsLexicon = duplicateOnly + "lexicon-us-en.txt"
        val withGbLexicon = duplicateOnly + "lexicon-gb-en.txt"
        assertTrue(hasRequiredKokoroFiles(withUsLexicon))
        assertTrue(hasRequiredKokoroFiles(withGbLexicon))
        assertFalse(hasAllMultiLangKokoroFiles(withUsLexicon))
        assertFalse(hasAllMultiLangKokoroFiles(withGbLexicon))
        assertTrue(hasAllMultiLangKokoroFiles(withUsLexicon + "lexicon-gb-en.txt"))
    }

    @Test
    fun kokoroTemporaryArchiveAndStagingFilesAreRemovedWhenPipelineFails() {
        val root = Files.createTempDirectory("kokoro-cleanup-test").toFile()
        try {
            val archive = File(root, "kokoro_download.tar.bz2").apply { writeText("bad archive") }
            val stagingDir = File(root, "kokoro_staging").apply {
                mkdirs()
                resolve("partial-model.onnx").writeText("partial")
            }

            val failure = runCatching {
                withKokoroDownloadCleanup(archive, stagingDir) {
                    error("simulated SHA-256 mismatch")
                }
            }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)
            assertFalse(archive.exists())
            assertFalse(stagingDir.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun defaultGoogleVoicePrefersOfflineButHonorsExplicitChoice() {
        val voices = listOf(
            GoogleVoiceOption("network-hd", "Network HD", "en-US", true, requiresNetwork = true),
            GoogleVoiceOption("local-standard", "Local", "en-US", false, requiresNetwork = false)
        )
        assertEquals("local-standard", rankDefaultGoogleVoices(voices).first().name)
        assertEquals("network-hd", selectGoogleVoiceName(voices, explicitName = "network-hd"))
    }

    @Test
    fun audioTrackReleaseIsIdempotentAndFailedTtsIsShutdownBeforeFallback() {
        var releaseCount = 0
        val trackRelease = ReleaseOnce { releaseCount++ }
        trackRelease.release()
        trackRelease.release()
        assertEquals(1, releaseCount)

        val events = mutableListOf<String>()
        val fallback = replaceFailedEngine(
            failedEngine = "failed-tts",
            shutdown = { events += "shutdown:$it" },
            createFallback = { events += "create-fallback"; "system-tts" }
        )
        assertEquals("system-tts", fallback)
        assertEquals(listOf("shutdown:failed-tts", "create-fallback"), events)
    }

    @Test
    fun activeAudioTrackReferenceIsClearedBeforeRelease() {
        val target = Any()
        var activeTrack: Any? = target
        val events = mutableListOf<String>()

        clearActiveBeforeRelease(
            active = activeTrack,
            target = target,
            clearActive = { activeTrack = null; events += "cleared" },
            release = { assertNull(activeTrack); events += "released" }
        )

        assertEquals(listOf("cleared", "released"), events)
    }

    @Test
    fun kokoroReleaseWaitsForMutexHeldByActiveGeneration() = runTest {
        val mutex = Mutex(locked = true)
        var released = false
        val releaseJob = launch { releaseUnderMutex(mutex) { released = true } }

        runCurrent()
        assertFalse(released)
        mutex.unlock()
        releaseJob.join()
        assertTrue(released)
    }
}
