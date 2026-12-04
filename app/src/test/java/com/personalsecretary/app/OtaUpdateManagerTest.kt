package com.personalsecretary.app

import com.personalsecretary.app.update.OtaUpdateManager
import com.personalsecretary.app.update.OtaUpdateState
import com.personalsecretary.app.update.GitHubReleaseInfo
import com.personalsecretary.app.update.deleteCachedApkFile
import com.personalsecretary.app.update.runCatchingCancellable
import com.personalsecretary.app.update.updateAndGetResult
import com.personalsecretary.app.update.withAvailableRelease
import com.personalsecretary.app.update.withDownloadFinished
import com.personalsecretary.app.update.withPartialApkCleanup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

class OtaUpdateManagerTest {

    @Test
    fun comparesSemanticVersionsCorrectly() {
        assertTrue(OtaUpdateManager.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(OtaUpdateManager.isNewerVersion("v1.2.0", "1.1.9"))
        assertTrue(OtaUpdateManager.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(OtaUpdateManager.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(OtaUpdateManager.isNewerVersion("v0.9.9", "1.0.0"))
        assertTrue(OtaUpdateManager.isNewerVersion("1.8.4", "1.8.4-rc.1"))
        assertFalse(OtaUpdateManager.isNewerVersion("1.8.4-rc.1", "1.8.4"))
        assertTrue(OtaUpdateManager.isNewerVersion("1.8.4-rc.10", "1.8.4-rc.2"))
        assertTrue(OtaUpdateManager.isNewerVersion("1.8.4-beta", "1.8.4-alpha"))
    }

    @Test
    fun parsesGitHubReleaseJsonAndExtractsSha256() {
        val fakeSha = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val json = """
            {
              "tag_name": "v1.1.0",
              "name": "Personal Secretary v1.1.0",
              "body": "Improved step syncing.\nSHA256: $fakeSha",
              "published_at": "2026-11-23T10:00:00Z",
              "assets": [
                {
                  "name": "PersonalSecretary-v1.1.0.apk",
                  "size": 48123456,
                  "browser_download_url": "https://github.com/Siroj-ai/personal-secretary/releases/download/v1.1.0/PersonalSecretary-v1.1.0.apk",
                  "url": "https://api.github.com/repos/Siroj-ai/personal-secretary/releases/assets/123"
                },
                {
                  "name": "PersonalSecretary-v1.1.0.apk.sha256",
                  "size": 90,
                  "browser_download_url": "https://github.com/Siroj-ai/personal-secretary/releases/download/v1.1.0/PersonalSecretary-v1.1.0.apk.sha256",
                  "url": "https://api.github.com/repos/Siroj-ai/personal-secretary/releases/assets/124"
                }
              ]
            }
        """.trimIndent()

        val release = OtaUpdateManager.parseGitHubReleaseJson(json)
        assertEquals("1.1.0", release.versionName)
        assertEquals("PersonalSecretary-v1.1.0.apk", release.apkName)
        assertEquals(fakeSha, release.expectedSha256)
        assertTrue(OtaUpdateManager.isNewerVersion(release.versionName, "1.0.0"))
    }

    @Test
    fun onlyAcceptsExplicitSha256LabelsInReleaseNotes() {
        val sha = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        assertEquals(sha, OtaUpdateManager.extractSha256FromText("- SHA256: `$sha`"))
        assertNull(OtaUpdateManager.extractSha256FromText("Unrelated token: $sha"))
        assertNull(OtaUpdateManager.extractSha256FromText("SHA256: ${sha.dropLast(1)}"))
    }

    @Test
    fun matchingSidecarTakesPriorityAndMustNameTheSelectedApk() {
        val sidecarSha = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val bodySha = "b1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val apkName = "PersonalSecretary-v1.1.0.apk"

        assertEquals(
            sidecarSha,
            OtaUpdateManager.resolveExpectedSha256(apkName, "SHA256: $bodySha", "$sidecarSha  $apkName")
        )
        assertEquals(
            bodySha,
            OtaUpdateManager.resolveExpectedSha256(apkName, "SHA256: $bodySha", null)
        )
        assertSecurityFailure {
            OtaUpdateManager.resolveExpectedSha256(apkName, "SHA256: $bodySha", "$sidecarSha  different.apk")
        }
        assertSecurityFailure {
            OtaUpdateManager.resolveExpectedSha256(apkName, "A random hash $bodySha", null)
        }
        assertSecurityFailure { OtaUpdateManager.requireExpectedSha256(null) }
        assertSecurityFailure { OtaUpdateManager.requireExpectedSha256("bad-hash") }
    }

    @Test
    fun releaseParserSelectsOnlyTheSidecarMatchingTheApkFilename() {
        val unrelated = "c1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
        val json = """
            {
              "tag_name":"v1.2.0",
              "body":"Unrelated documentation token $unrelated",
              "assets":[
                {"name":"PersonalSecretary-v1.2.0.apk","browser_download_url":"https://github.com/owner/repo/app.apk","url":"https://api.github.com/repos/owner/repo/releases/assets/1"},
                {"name":"some-other-file.apk.sha256","browser_download_url":"https://github.com/owner/repo/other.sha256","url":"https://api.github.com/repos/owner/repo/releases/assets/2"},
                {"name":"PersonalSecretary-v1.2.0.apk.sha256","browser_download_url":"https://github.com/owner/repo/app.apk.sha256","url":"https://api.github.com/repos/owner/repo/releases/assets/3"}
              ]
            }
        """.trimIndent()

        val release = OtaUpdateManager.parseGitHubReleaseJson(json)
        assertNull(release.expectedSha256)
        assertEquals(
            "https://api.github.com/repos/owner/repo/releases/assets/3",
            release.sha256AssetApiUrl
        )
        assertEquals(
            "https://github.com/owner/repo/app.apk.sha256",
            release.sha256BrowserUrl
        )
    }

    @Test
    fun acceptsOnlyHttpsGithubAndGithubReleaseAssetHosts() {
        val accepted = listOf(
            "https://api.github.com/repos/owner/repo/releases/assets/1",
            "https://github.com/owner/repo/releases/download/v1.0.0/app.apk",
            "https://objects.githubusercontent.com/release-asset",
            "https://release-assets.githubusercontent.com/release-asset",
            "https://github-production-release-asset-2e65be.s3.amazonaws.com/release-asset",
            "https://github-production-user-asset-2e65be.s3.us-east-1.amazonaws.com/release-asset",
            "https://github-production-release-asset-2e65be.s3.dualstack.us-east-1.amazonaws.com/release-asset"
        )
        accepted.forEach { assertTrue("Should allow $it", OtaUpdateManager.isAllowedOtaUrl(it)) }

        val rejected = listOf(
            "http://github.com/owner/repo/app.apk",
            "https://github.com.attacker.example/app.apk",
            "https://evil.amazonaws.com/app.apk",
            "https://api.github.com.attacker.example/releases/assets/1",
            "https://raw.githubusercontent.com/owner/repo/main/app.apk",
            "https://gist.githubusercontent.com/user/id/raw/app.apk",
            "https://user:password@github.com/owner/repo/app.apk",
            "https://github.com:444/owner/repo/app.apk"
        )
        rejected.forEach { assertFalse("Should reject $it", OtaUpdateManager.isAllowedOtaUrl(it)) }
    }

    @Test
    fun cachedApkMustBeInsideCacheAndMatchCurrentReleaseHash() {
        val contents = "verified release apk".toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(contents)
            .joinToString("") { "%02x".format(it).lowercase(Locale.US) }
        val apkName = "PersonalSecretary-v1.1.0.apk"

        val cacheDir = java.nio.file.Files.createTempDirectory("ota-cache-test-").toFile()
        try {
            val cachedApk = File(cacheDir, apkName).apply { writeBytes(contents) }
            assertTrue(OtaUpdateManager.isCachedApkValid(cachedApk, cacheDir, apkName, sha))
            assertFalse(OtaUpdateManager.isCachedApkValid(cachedApk, cacheDir, apkName, "0".repeat(64)))
            assertFalse(OtaUpdateManager.isCachedApkValid(cachedApk, cacheDir, "different.apk", sha))

            val outside = File(cacheDir.parentFile, apkName).apply { writeBytes(contents) }
            try {
                assertFalse(OtaUpdateManager.isCachedApkValid(outside, cacheDir, apkName, sha))
            } finally {
                outside.delete()
            }
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun releaseChangeClearsCachedApkUnlessIdentityStillMatches() {
        val first = release("v1.1.0", "a".repeat(64))
        val replacement = release("v1.2.0", "b".repeat(64))
        val sameIdentity = release("v1.1.0", "a".repeat(64))
        val cachedState = OtaUpdateState(
            availableRelease = first,
            downloadedApkPath = "/cache/ota_updates/${first.apkName}",
            downloadedApkReleaseIdentity = OtaUpdateManager.releaseIdentity(first)
        )

        val updated = cachedState.withAvailableRelease(replacement)
        assertNull(updated.downloadedApkPath)
        assertNull(updated.downloadedApkReleaseIdentity)
        assertEquals(cachedState.downloadedApkPath, cachedState.withAvailableRelease(sameIdentity).downloadedApkPath)
        assertNotEquals(
            OtaUpdateManager.releaseIdentity(first),
            OtaUpdateManager.releaseIdentity(replacement)
        )
    }

    @Test
    fun atomicReleaseUpdatePreservesConcurrentDownloadProgressAndReturnsStaleCachePath() {
        val first = release("v1.1.0", "a".repeat(64))
        val replacement = release("v1.2.0", "b".repeat(64))
        val stalePath = "/cache/ota_updates/${first.apkName}"
        val state = MutableStateFlow(
            OtaUpdateState(
                isChecking = true,
                isDownloading = true,
                downloadProgress = 0.42f,
                availableRelease = first,
                downloadedApkPath = stalePath,
                downloadedApkReleaseIdentity = OtaUpdateManager.releaseIdentity(first)
            )
        )

        val removedPath = state.updateAndGetResult { current ->
            val updatedOtaState = current.withAvailableRelease(replacement).copy(isChecking = false)
            val staleCache = current.downloadedApkPath.takeIf {
                it != updatedOtaState.downloadedApkPath
            }
            updatedOtaState to staleCache
        }

        assertEquals(stalePath, removedPath)
        assertTrue(state.value.isDownloading)
        assertEquals(0.42f, state.value.downloadProgress, 0.001f)
        assertEquals(replacement, state.value.availableRelease)
        assertNull(state.value.downloadedApkPath)
        assertFalse(state.value.isChecking)
    }

    @Test
    fun downloadStateIsResetAndCancellationIsNotConvertedToFailure() {
        val finished = OtaUpdateState(isDownloading = true, downloadProgress = 0.65f).withDownloadFinished()
        assertFalse(finished.isDownloading)
        assertEquals(0.65f, finished.downloadProgress, 0.001f)

        val cancelled = CancellationException("test cancellation")
        try {
            runCatchingCancellable<Unit> { throw cancelled }
            throw AssertionError("CancellationException should be rethrown")
        } catch (actual: CancellationException) {
            assertEquals(cancelled, actual)
        }
        assertFalse(runCatchingCancellable<Int> { throw IllegalStateException("expected") }.isSuccess)
    }

    @Test
    fun partialApkFilesAreCleanedAfterFailureAndTemporaryFileAfterSuccess() {
        val directory = java.nio.file.Files.createTempDirectory("ota-partial-test-").toFile()
        try {
            val failedTarget = File(directory, "failed.apk")
            val failedTemp = File(directory, "failed.apk.part")
            try {
                withPartialApkCleanup(failedTemp, failedTarget) {
                    failedTemp.writeText("partial transfer")
                    failedTarget.writeText("partial copy")
                    throw IOException("simulated download failure")
                }
                throw AssertionError("Expected simulated failure")
            } catch (_: IOException) {
                // Expected; cleanup is asserted below.
            }
            assertFalse(failedTemp.exists())
            assertFalse(failedTarget.exists())

            val target = File(directory, "success.apk")
            val temp = File(directory, "success.apk.part")
            withPartialApkCleanup(temp, target) {
                temp.writeText("verified bytes")
                target.writeText("verified bytes")
                target
            }
            assertFalse(temp.exists())
            assertEquals("verified bytes", target.readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun cachedApkDeletionOnlyRemovesApksDirectlyInsideCache() {
        val directory = java.nio.file.Files.createTempDirectory("ota-delete-test-").toFile()
        try {
            val cachedApk = File(directory, "cached.apk").apply { writeText("apk") }
            val outsideApk = File(directory.parentFile, "outside-${System.nanoTime()}.apk").apply { writeText("apk") }
            val otherFile = File(directory, "keep.txt").apply { writeText("keep") }
            try {
                assertTrue(deleteCachedApkFile(directory, cachedApk.absolutePath))
                assertFalse(cachedApk.exists())
                assertFalse(deleteCachedApkFile(directory, outsideApk.absolutePath))
                assertTrue(outsideApk.exists())
                assertFalse(deleteCachedApkFile(directory, otherFile.absolutePath))
                assertTrue(otherFile.exists())
            } finally {
                outsideApk.delete()
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun detectsGitHubApiRateLimitResponsesAccurately() {
        assertTrue(OtaUpdateManager.isGitHubRateLimited(429, null, ""))
        assertTrue(OtaUpdateManager.isGitHubRateLimited(403, "0", ""))
        assertTrue(
            OtaUpdateManager.isGitHubRateLimited(
                403,
                null,
                """{"message":"API rate limit exceeded for 27.34.66.63."}"""
            )
        )
        assertFalse(OtaUpdateManager.isGitHubRateLimited(403, "4999", """{"message":"Resource not accessible"}"""))
        assertFalse(OtaUpdateManager.isGitHubRateLimited(401, "0", "Bad credentials"))
    }

    @Test
    fun extractsTagOnlyFromValidSameRepoGithubLatestRedirects() {
        assertEquals(
            "v1.8.8",
            OtaUpdateManager.extractTagFromLatestRedirect(
                "https://github.com/Siroj-ai/personal-secretary/releases/tag/v1.8.8",
                "Siroj-ai/personal-secretary"
            )
        )
        assertEquals(
            "v1.8.8",
            OtaUpdateManager.extractTagFromLatestRedirect(
                "/siroj-ai/personal-secretary/releases/tag/v1.8.8",
                "Siroj-ai/personal-secretary"
            )
        )
        assertEquals(
            "v1.8.8-rc+1",
            OtaUpdateManager.extractTagFromLatestRedirect(
                "https://github.com/Siroj-ai/personal-secretary/releases/tag/v1.8.8-rc%2B1",
                "Siroj-ai/personal-secretary"
            )
        )
        assertNull(
            OtaUpdateManager.extractTagFromLatestRedirect(
                "https://github.com/Siroj-ai/personal-secretary/releases",
                "Siroj-ai/personal-secretary"
            )
        )
        assertNull(
            OtaUpdateManager.extractTagFromLatestRedirect(
                "https://github.com/other-owner/personal-secretary/releases/tag/v9.9.9",
                "Siroj-ai/personal-secretary"
            )
        )
        assertNull(
            OtaUpdateManager.extractTagFromLatestRedirect(
                "https://evil.example/Siroj-ai/personal-secretary/releases/tag/v9.9.9",
                "Siroj-ai/personal-secretary"
            )
        )
        assertNull(
            OtaUpdateManager.extractTagFromLatestRedirect(
                "https://github.com/Siroj-ai/personal-secretary/releases/tag/..%2Fevil",
                "Siroj-ai/personal-secretary"
            )
        )
    }

    @Test
    fun parsesPublicExpandedAssetsHtmlAndEnforcesMatchingSidecar() {
        val html = """
            <ul>
              <li><a href="https://evil.example/Siroj-ai/personal-secretary/releases/download/v1.8.8/malware.apk">bad host</a></li>
              <li><a href="/other/repo/releases/download/v1.8.8/other.apk">other repo</a></li>
              <li><a href="/Siroj-ai/personal-secretary/releases/download/v1.8.7/PersonalSecretary-v1.8.7.apk">old tag</a></li>
              <li><a href="/Siroj-ai/personal-secretary/releases/download/v1.8.8/PersonalSecretary-v1.8.8.apk">apk</a></li>
              <li><a href="/Siroj-ai/personal-secretary/releases/download/v1.8.8/other.apk.sha256">wrong sidecar</a></li>
              <li><a href="/Siroj-ai/personal-secretary/releases/download/v1.8.8/PersonalSecretary-v1.8.8.apk.sha256">sha</a></li>
            </ul>
        """.trimIndent()

        val parsed = OtaUpdateManager.parseExpandedAssetsHtml(
            html = html,
            cleanRepo = "Siroj-ai/personal-secretary",
            tagName = "v1.8.8"
        )
        assertEquals("v1.8.8", parsed.tagName)
        assertEquals("1.8.8", parsed.versionName)
        assertEquals("PersonalSecretary-v1.8.8.apk", parsed.apkName)
        assertEquals(
            "https://github.com/Siroj-ai/personal-secretary/releases/download/v1.8.8/PersonalSecretary-v1.8.8.apk",
            parsed.browserDownloadUrl
        )
        assertEquals(
            "https://github.com/Siroj-ai/personal-secretary/releases/download/v1.8.8/PersonalSecretary-v1.8.8.apk.sha256",
            parsed.sha256BrowserUrl
        )
        assertNull(parsed.expectedSha256)
        assertSecurityFailure {
            OtaUpdateManager.resolveExpectedSha256(parsed.apkName, parsed.releaseNotes, null)
        }
    }

    private fun release(tag: String, sha: String) = GitHubReleaseInfo(
        tagName = tag,
        versionName = tag.removePrefix("v"),
        title = tag,
        releaseNotes = "",
        publishedAt = "",
        apkName = "PersonalSecretary-$tag.apk",
        apkSizeBytes = 10,
        browserDownloadUrl = "https://github.com/owner/repo/releases/download/$tag/app.apk",
        apiAssetUrl = "https://api.github.com/repos/owner/repo/releases/assets/1",
        expectedSha256 = sha
    )

    private fun assertSecurityFailure(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected SecurityException")
        } catch (_: SecurityException) {
            // Expected.
        }
    }
}
