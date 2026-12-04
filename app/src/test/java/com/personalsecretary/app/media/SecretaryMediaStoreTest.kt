package com.personalsecretary.app.media

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.AtomicMoveNotSupportedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.ContinuationInterceptor

class SecretaryMediaStoreTest {

    @Test
    fun successiveVideoImportsUseDifferentPlaybackPaths() {
        val first = uniqueVideoFileName("idle")
        val second = uniqueVideoFileName("idle")

        assertNotEquals(first, second)
        assertTrue(first.startsWith("flow_idle_"))
        assertTrue(first.endsWith(".mp4"))
    }

    @Test
    fun failedCopyRemovesTemporaryFileAndPreservesInstalledVideo() {
        withTempDirectory { dir ->
            val target = File(dir, "flow_idle_existing.mp4").apply { writeText("working video") }
            val temp = File(dir, "flow_idle_new.mp4.tmp")
            val brokenInput = object : InputStream() {
                private var firstBytePending = true

                override fun read(): Int {
                    if (firstBytePending) {
                        firstBytePending = false
                        return 'x'.code
                    }
                    throw IOException("simulated source read failure")
                }
            }

            val error = runCatching {
                copyStreamAtomically(brokenInput, temp, target)
            }.exceptionOrNull()

            assertTrue(error is IOException)
            assertFalse(temp.exists())
            assertEquals("working video", target.readText())
            assertEquals(listOf(target.name), dir.listFiles()?.map { it.name })
        }
    }

    @Test
    fun successfulReplacementInstallsCompleteFileAndRemovesTemporaryBackup() {
        withTempDirectory { dir ->
            val target = File(dir, "gemma.litertlm").apply { writeText("old model") }
            val temp = File(dir, "gemma.litertlm.random.importing")

            val bytes = copyStreamAtomically(
                input = "complete model".byteInputStream(),
                tempFile = temp,
                targetFile = target
            )

            assertEquals("complete model".length.toLong(), bytes)
            assertEquals("complete model", target.readText())
            assertFalse(temp.exists())
            assertEquals(listOf(target.name), dir.listFiles()?.map { it.name })
        }
    }

    @Test
    fun videoIdentityChangesWhenTheFileAtTheSamePathChanges() {
        withTempDirectory { dir ->
            val file = File(dir, "flow_idle.mp4").apply { writeBytes(ByteArray(2048) { 1 }) }
            val firstIdentity = videoFileIdentity(file)

            file.writeBytes(ByteArray(4096) { 2 })
            val replacementIdentity = videoFileIdentity(file)

            assertNotEquals(firstIdentity, replacementIdentity)
            assertEquals(4096L, replacementIdentity?.lengthBytes)
        }
    }

    @Test
    fun atomicMoveUnsupportedFallsBackToRename() {
        withTempDirectory { dir ->
            val failures = listOf(
                UnsupportedOperationException("atomic move unsupported by filesystem"),
                AtomicMoveNotSupportedException("source", "target", "atomic move unavailable")
            )
            failures.forEachIndexed { index, atomicError ->
                val source = File(dir, "source-$index.tmp").apply { writeText("complete") }
                val target = File(dir, "target-$index.bin")
                var fallbackCalled = false

                moveFileWithFallback(
                    source = source,
                    target = target,
                    atomicMove = { _, _ -> throw atomicError },
                    fallbackMove = { from, to ->
                        fallbackCalled = true
                        from.renameTo(to)
                    }
                )

                assertTrue(fallbackCalled)
                assertFalse(source.exists())
                assertEquals("complete", target.readText())
            }
        }
    }

    @Test
    fun ownedVideoDeletionRejectsPathsOutsideItsPrivateDirectory() {
        withTempDirectory { dir ->
            val videoDir = File(dir, "videos").apply { mkdirs() }
            val owned = File(videoDir, "flow_idle.mp4").apply { writeText("video") }
            val siblingDir = File(dir, "videos_elsewhere").apply { mkdirs() }
            val outside = File(siblingDir, "keep.mp4").apply { writeText("keep") }

            assertTrue(deleteOwnedVideoFile(owned.absolutePath, videoDir))
            assertFalse(owned.exists())
            assertFalse(deleteOwnedVideoFile(outside.absolutePath, videoDir))
            assertTrue(outside.exists())
        }
    }

    @Test
    fun videoDeletionWorkRunsOnTheIoDispatcher() = runTest {
        val ioDispatcher = StandardTestDispatcher(testScheduler)
        var executionDispatcher: ContinuationInterceptor? = null

        withMediaIo(ioDispatcher) {
            executionDispatcher = currentCoroutineContext()[ContinuationInterceptor]
        }

        assertSame(ioDispatcher, executionDispatcher)
    }

    private fun withTempDirectory(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("secretary-media-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }
}
