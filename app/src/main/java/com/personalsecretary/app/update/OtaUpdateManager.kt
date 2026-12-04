package com.personalsecretary.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val publishedAt: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val browserDownloadUrl: String,
    val apiAssetUrl: String,
    val sha256AssetApiUrl: String? = null,
    val sha256BrowserUrl: String? = null,
    val expectedSha256: String? = null
)

data class OtaUpdateState(
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val availableRelease: GitHubReleaseInfo? = null,
    val downloadedApkPath: String? = null,
    val downloadedApkReleaseIdentity: String? = null,
    val statusMessage: String? = null,
    val needsInstallPermission: Boolean = false
)

internal fun OtaUpdateState.withAvailableRelease(release: GitHubReleaseInfo?): OtaUpdateState {
    val nextIdentity = release?.let { OtaUpdateManager.releaseIdentity(it) }
    return if (downloadedApkPath != null && downloadedApkReleaseIdentity == nextIdentity) {
        copy(availableRelease = release)
    } else {
        copy(
            availableRelease = release,
            downloadedApkPath = null,
            downloadedApkReleaseIdentity = null
        )
    }
}

internal fun OtaUpdateState.withDownloadFinished(): OtaUpdateState =
    if (isDownloading) copy(isDownloading = false) else this

internal fun <T, R> MutableStateFlow<T>.updateAndGetResult(transform: (T) -> Pair<T, R>): R {
    while (true) {
        val current = value
        val (updated, result) = transform(current)
        if (compareAndSet(current, updated)) return result
    }
}

internal inline fun <T> runCatchingCancellable(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    Result.failure(failure)
}

internal inline fun <T> withPartialApkCleanup(
    tmpFile: File,
    targetFile: File,
    block: () -> T
): T {
    var completed = false
    try {
        return block().also { completed = true }
    } finally {
        tmpFile.delete()
        if (!completed) targetFile.delete()
    }
}

internal fun deleteCachedApkFile(cacheDir: File, path: String?): Boolean {
    if (path.isNullOrBlank()) return false
    return runCatching {
        val root = cacheDir.canonicalFile
        val file = File(path).canonicalFile
        file.parentFile == root && file.extension.equals("apk", ignoreCase = true) && file.delete()
    }.getOrDefault(false)
}

class OtaUpdateManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addNetworkInterceptor { chain ->
            requireAllowedOtaUrl(chain.request().url.toString())
            chain.proceed(chain.request())
        }
        .build()

    // Used for private GitHub asset API call so we do not leak Authorization header to S3 redirects
    private val noRedirectClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            requireAllowedOtaUrl(chain.request().url.toString())
            chain.proceed(chain.request())
        }
        .build()

    private val otaCacheDir: File by lazy {
        File(context.cacheDir, "ota_updates").apply { mkdirs() }
    }

    suspend fun checkForUpdate(
        repoSlug: String,
        currentVersionName: String,
        githubToken: String = ""
    ): Result<GitHubReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val cleanRepo = repoSlug.trim().removePrefix("https://github.com/").removeSuffix(".git").trim('/')
            require(repoSlugRegex.matches(cleanRepo)) {
                "Enter GitHub repo as owner/repo (e.g. Siroj-ai/personal-secretary)."
            }

            val url = "https://api.github.com/repos/$cleanRepo/releases/latest"
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "PersonalSecretary-Android")
            if (githubToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${githubToken.trim()}")
            }

            var fallbackToPublicWeb = false
            val apiRelease = client.newCall(reqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                when (resp.code) {
                    404 -> throw IllegalStateException(
                        if (githubToken.isBlank()) {
                            "No published release found at $cleanRepo (if private, add a read-only GitHub token below)."
                        } else {
                            "No published release found yet at $cleanRepo."
                        }
                    )
                    401 -> throw IllegalStateException(
                        "GitHub token rejected (HTTP 401). Check your GitHub PAT or leave it blank for public repos."
                    )
                    403, 429 -> {
                        if (githubToken.isBlank()) {
                            fallbackToPublicWeb = true
                            null
                        } else if (isGitHubRateLimited(resp.code, resp.header("X-RateLimit-Remaining"), body)) {
                            throw IllegalStateException(
                                "GitHub API rate limit exceeded (HTTP ${resp.code}). Wait a bit or check token quota."
                            )
                        } else {
                            throw IllegalStateException(
                                "GitHub API access denied (HTTP ${resp.code}). Check your GitHub PAT permissions or leave it blank for public repos."
                            )
                        }
                    }
                    else -> {
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("GitHub check failed (HTTP ${resp.code}).")
                        }
                        parseGitHubReleaseJson(body)
                    }
                }
            }

            if (fallbackToPublicWeb) {
                return@runCatchingCancellable checkForPublicWebRelease(cleanRepo, currentVersionName)
            }

            val release = apiRelease ?: return@runCatchingCancellable null
            if (!isNewerVersion(release.versionName, currentVersionName)) {
                return@runCatchingCancellable null
            }

            // Prefer the checksum sidecar whose asset name matches this APK. A broken
            // published sidecar is an error; it must not silently fall back to body text.
            val sidecarText = if (release.sha256BrowserUrl != null || release.sha256AssetApiUrl != null) {
                fetchSidecarText(release, githubToken)
            } else {
                null
            }
            release.copy(
                expectedSha256 = resolveExpectedSha256(
                    apkName = release.apkName,
                    releaseBody = release.releaseNotes,
                    sidecarText = sidecarText
                )
            )
        }
    }

    /**
     * Public-repo fallback used when `api.github.com` rejects unauthenticated requests with HTTP 403/429
     * (common behind ISP / mobile-carrier CGNAT gateways sharing the 60 req/hr IP quota).
     * Uses GitHub's non-API web release redirect and `expanded_assets` endpoint while still enforcing
     * the exact same HTTPS host allow-list and `.apk.sha256` sidecar verification.
     */
    private fun checkForPublicWebRelease(
        cleanRepo: String,
        currentVersionName: String
    ): GitHubReleaseInfo? {
        val latestUrl = "https://github.com/$cleanRepo/releases/latest"
        requireAllowedOtaUrl(latestUrl)
        val latestReq = Request.Builder()
            .url(latestUrl)
            .header("User-Agent", "PersonalSecretary-Android")
            .build()

        val tagName = noRedirectClient.newCall(latestReq).execute().use { resp ->
            when {
                resp.code == 404 -> throw IllegalStateException(
                    "No published release found at $cleanRepo (if private, add a read-only GitHub token below)."
                )
                resp.code in 301..308 -> extractTagFromLatestRedirect(resp.header("Location"), cleanRepo)
                    ?: throw IllegalStateException("No published release found yet at $cleanRepo.")
                else -> throw IllegalStateException("GitHub release check failed (HTTP ${resp.code}).")
            }
        }

        if (!isNewerVersion(normalizeVersion(tagName), currentVersionName)) {
            return null
        }

        val encodedTag = encodePathSegment(tagName)
        val assetsUrl = "https://github.com/$cleanRepo/releases/expanded_assets/$encodedTag"
        requireAllowedOtaUrl(assetsUrl)
        val assetsReq = Request.Builder()
            .url(assetsUrl)
            .header("User-Agent", "PersonalSecretary-Android")
            .header("Accept", "text/html")
            .build()

        val html = client.newCall(assetsReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("GitHub release asset check failed (HTTP ${resp.code}).")
            }
            resp.body?.string().orEmpty()
        }

        val release = parseExpandedAssetsHtml(html = html, cleanRepo = cleanRepo, tagName = tagName)
        val sidecarText = if (release.sha256BrowserUrl != null) {
            fetchSidecarText(release, githubToken = "")
        } else {
            null
        }
        return release.copy(
            expectedSha256 = resolveExpectedSha256(
                apkName = release.apkName,
                releaseBody = release.releaseNotes,
                sidecarText = sidecarText
            )
        )
    }

    private fun fetchSidecarText(release: GitHubReleaseInfo, githubToken: String): String {
        val bytes = downloadRawBytes(
            apiAssetUrl = release.sha256AssetApiUrl,
            browserUrl = release.sha256BrowserUrl,
            githubToken = githubToken
        )
        return bytes.toString(Charsets.UTF_8)
    }

    private fun downloadRawBytes(apiAssetUrl: String?, browserUrl: String?, githubToken: String): ByteArray {
        val (downloadUrl, useAuth) = resolveDownloadUrl(apiAssetUrl, browserUrl, githubToken)
        val req = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "PersonalSecretary-Android")
            .apply { if (useAuth) header("Authorization", "Bearer ${githubToken.trim()}") }
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Asset download HTTP ${resp.code}")
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    suspend fun downloadReleaseApk(
        release: GitHubReleaseInfo,
        githubToken: String = "",
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val expected = requireExpectedSha256(release.expectedSha256)

            // Clear old cached APKs so cache stays small
            otaCacheDir.listFiles()?.forEach { it.delete() }

            val safeName = release.apkName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val targetFile = File(otaCacheDir, safeName)
            val tmpFile = File(otaCacheDir, "$safeName.part")

            withPartialApkCleanup(tmpFile, targetFile) {
                val (downloadUrl, useAuth) = resolveDownloadUrl(
                    apiAssetUrl = release.apiAssetUrl,
                    browserUrl = release.browserDownloadUrl,
                    githubToken = githubToken
                )

                val req = Request.Builder()
                    .url(downloadUrl)
                    .header("User-Agent", "PersonalSecretary-Android")
                    .apply {
                        if (useAuth) {
                            header("Authorization", "Bearer ${githubToken.trim()}")
                            header("Accept", "application/octet-stream")
                        }
                    }
                    .build()

                val digest = MessageDigest.getInstance("SHA-256")
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("APK download failed (HTTP ${resp.code}).")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty APK response.")
                    val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes

                    var downloaded = 0L
                    var lastPct = -1
                    body.byteStream().use { input ->
                        tmpFile.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                digest.update(buf, 0, read)
                                downloaded += read
                                if (totalBytes > 0L) {
                                    val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct / 100f)
                                    }
                                }
                            }
                        }
                    }
                }

                val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                if (actualSha256 != expected) {
                    throw SecurityException("APK SHA-256 checksum mismatch.")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
                if (!isCachedApkValid(targetFile, otaCacheDir, release.apkName, expected)) {
                    throw SecurityException("Downloaded APK failed post-write SHA-256 verification.")
                }
                onProgress(1f)
                targetFile
            }
        }
    }

    suspend fun verifyCachedApk(file: File, release: GitHubReleaseInfo): Boolean = withContext(Dispatchers.IO) {
        isCachedApkValid(file, otaCacheDir, release.apkName, release.expectedSha256)
    }

    suspend fun deleteCachedApk(path: String?) {
        withContext(Dispatchers.IO) {
            deleteCachedApkFile(otaCacheDir, path)
        }
    }

    /**
     * For private GitHub releases, requests the GitHub Asset API with `Accept: application/octet-stream`
     * without auto-following redirects so we get the temporary signed S3 URL and download without
     * forwarding the GitHub Bearer token to S3.
     */
    private fun resolveDownloadUrl(
        apiAssetUrl: String?,
        browserUrl: String?,
        githubToken: String
    ): Pair<String, Boolean> {
        if (githubToken.isNotBlank() && !apiAssetUrl.isNullOrBlank()) {
            requireGitHubApiUrl(apiAssetUrl)
            val req = Request.Builder()
                .url(apiAssetUrl)
                .header("Authorization", "Bearer ${githubToken.trim()}")
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "PersonalSecretary-Android")
                .build()
            noRedirectClient.newCall(req).execute().use { resp ->
                val location = resp.header("Location")
                if (resp.code in 301..308 && !location.isNullOrBlank()) {
                    requireAllowedOtaUrl(location)
                    return location to false
                }
                if (!resp.isSuccessful) {
                    throw IllegalStateException("GitHub asset authorization failed (HTTP ${resp.code}).")
                }
            }
            return apiAssetUrl to true
        }
        val direct = browserUrl?.takeIf { it.isNotBlank() }
            ?: apiAssetUrl?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Release asset has no download URL.")
        requireAllowedOtaUrl(direct)
        return direct to false
    }

    fun canRequestPackageInstalls(): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun createUnknownSourcesSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun createInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val repoSlugRegex = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
        private val htmlHrefRegex = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val sha256HexRegex = Regex("(?i)[a-f0-9]{64}")
        private val labeledShaRegex = Regex("(?im)^\\s*(?:[-*]\\s*)?SHA-?256\\s*:\\s*`?([a-f0-9]{64})`?\\s*$")
        private val sidecarLineRegex = Regex("(?i)^\\s*([a-f0-9]{64})[ \\t]+\\*?([^\\r\\n]+?)\\s*$")
        private val releaseAssetS3HostRegex = Regex(
            "^github-production-(?:release|user)-asset-[a-z0-9-]+\\.s3(?:[.-][a-z0-9-]+){0,2}\\.amazonaws\\.com$"
        )

        internal fun isGitHubRateLimited(
            statusCode: Int,
            rateLimitRemainingHeader: String?,
            responseBody: String
        ): Boolean {
            if (statusCode == 429) return true
            if (statusCode != 403) return false
            return rateLimitRemainingHeader?.trim() == "0" ||
                responseBody.contains("rate limit", ignoreCase = true)
        }

        private fun encodePathSegment(segment: String): String {
            return URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")
        }

        private fun decodePathSegment(rawSegment: String): String? {
            return runCatching {
                URLDecoder.decode(rawSegment.replace("+", "%2B"), Charsets.UTF_8.name())
            }.getOrNull()?.takeIf { decoded ->
                decoded.isNotBlank() &&
                    decoded != "." &&
                    decoded != ".." &&
                    !decoded.contains("/") &&
                    !decoded.contains("\\")
            }
        }

        internal fun extractTagFromLatestRedirect(location: String?, cleanRepo: String): String? {
            val raw = location?.trim().takeIf { !it.isNullOrEmpty() } ?: return null
            val resolved = if (raw.startsWith("/")) "https://github.com$raw" else raw
            if (!isAllowedOtaUrl(resolved)) return null
            val uri = runCatching { URI(resolved) }.getOrNull() ?: return null
            if (!uri.host.equals("github.com", ignoreCase = true)) return null
            val segments = uri.rawPath.orEmpty().trim('/').split('/').filter { it.isNotEmpty() }
            if (segments.size != 5) return null
            val repoFromPath = "${segments[0]}/${segments[1]}"
            if (!repoFromPath.equals(cleanRepo, ignoreCase = true)) return null
            if (!segments[2].equals("releases", ignoreCase = true) ||
                !segments[3].equals("tag", ignoreCase = true)
            ) {
                return null
            }
            return decodePathSegment(segments[4])
        }

        internal fun parseExpandedAssetsHtml(
            html: String,
            cleanRepo: String,
            tagName: String
        ): GitHubReleaseInfo {
            var apkName: String? = null
            var apkUrl: String? = null
            val urlsByLowerName = linkedMapOf<String, String>()

            for (match in htmlHrefRegex.findAll(html)) {
                val rawHref = match.groupValues[1].trim()
                val resolved = if (rawHref.startsWith("/")) "https://github.com$rawHref" else rawHref
                if (!isAllowedOtaUrl(resolved)) continue
                val uri = runCatching { URI(resolved) }.getOrNull() ?: continue
                if (!uri.host.equals("github.com", ignoreCase = true)) continue
                if (uri.rawQuery != null || uri.rawFragment != null) continue
                val segments = uri.rawPath.orEmpty().trim('/').split('/').filter { it.isNotEmpty() }
                if (segments.size != 6) continue
                if (!"${segments[0]}/${segments[1]}".equals(cleanRepo, ignoreCase = true)) continue
                if (!segments[2].equals("releases", ignoreCase = true) ||
                    !segments[3].equals("download", ignoreCase = true)
                ) {
                    continue
                }
                val decodedTag = decodePathSegment(segments[4]) ?: continue
                if (decodedTag != tagName) continue
                val fileName = decodePathSegment(segments[5]) ?: continue

                urlsByLowerName.putIfAbsent(fileName.lowercase(Locale.US), resolved)
                if (apkName == null && fileName.endsWith(".apk", ignoreCase = true)) {
                    apkName = fileName
                    apkUrl = resolved
                }
            }

            val selectedApkName = apkName
                ?: throw IllegalStateException("Latest GitHub release ($tagName) has no .apk asset attached.")
            val selectedApkUrl = apkUrl!!
            val matchingShaUrl = urlsByLowerName["${selectedApkName}.sha256".lowercase(Locale.US)]

            return GitHubReleaseInfo(
                tagName = tagName,
                versionName = normalizeVersion(tagName),
                title = "Personal Secretary $tagName",
                releaseNotes = "Fetched via public GitHub Releases (bypassed shared-IP API rate limit). Verified with published SHA-256 checksum.",
                publishedAt = "",
                apkName = selectedApkName,
                apkSizeBytes = 0L,
                browserDownloadUrl = selectedApkUrl,
                apiAssetUrl = "",
                sha256AssetApiUrl = null,
                sha256BrowserUrl = matchingShaUrl,
                expectedSha256 = null
            )
        }

        fun normalizeVersion(raw: String): String {
            return raw.trim().removePrefix("v").removePrefix("V")
        }

        fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
            val remote = parseSemver(remoteTag)
            val current = parseSemver(currentVersion)
            for (i in 0 until 3) {
                val r = remote.core.getOrElse(i) { 0 }
                val c = current.core.getOrElse(i) { 0 }
                if (r != c) return r > c
            }

            val remotePre = remote.prerelease
            val currentPre = current.prerelease
            if (remotePre == null || currentPre == null) {
                return remotePre == null && currentPre != null
            }

            val common = minOf(remotePre.size, currentPre.size)
            for (i in 0 until common) {
                val r = remotePre[i]
                val c = currentPre[i]
                if (r == c) continue
                val rNumeric = r.toBigIntegerOrNull()
                val cNumeric = c.toBigIntegerOrNull()
                return when {
                    rNumeric != null && cNumeric != null -> rNumeric > cNumeric
                    rNumeric != null -> false
                    cNumeric != null -> true
                    else -> r > c
                }
            }
            return remotePre.size > currentPre.size
        }

        private data class ParsedVersion(val core: List<Int>, val prerelease: List<String>?)

        private fun parseSemver(raw: String): ParsedVersion {
            val withoutBuild = normalizeVersion(raw).substringBefore("+")
            val parts = withoutBuild.split("-", limit = 2)
            val core = parts[0].split(".").map { segment ->
                segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
            val prerelease = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }?.split(".")
            return ParsedVersion(core, prerelease)
        }

        fun extractSha256FromText(text: String): String? {
            return labeledShaRegex.find(text)?.groupValues?.getOrNull(1)?.lowercase(Locale.US)
        }

        fun extractSha256FromSidecar(text: String, expectedApkName: String): String? {
            val match = sidecarLineRegex.matchEntire(text.trim()) ?: return null
            val sidecarFileName = match.groupValues[2].trim().removePrefix("*")
            if (!sidecarFileName.equals(expectedApkName, ignoreCase = true)) return null
            return match.groupValues[1].lowercase(Locale.US)
        }

        fun isValidSha256(value: String?): Boolean = value != null && sha256HexRegex.matches(value)

        internal fun resolveExpectedSha256(apkName: String, releaseBody: String, sidecarText: String?): String {
            val expected = if (sidecarText != null) {
                extractSha256FromSidecar(sidecarText, apkName)
                    ?: throw SecurityException("The APK SHA-256 sidecar is invalid or names a different APK.")
            } else {
                extractSha256FromText(releaseBody)
                    ?: throw SecurityException("Release has no valid APK SHA-256 checksum.")
            }
            return requireExpectedSha256(expected)
        }

        internal fun requireExpectedSha256(value: String?): String {
            if (!isValidSha256(value)) {
                throw SecurityException("Release has no valid APK SHA-256 checksum.")
            }
            return value!!.lowercase(Locale.US)
        }

        fun releaseIdentity(release: GitHubReleaseInfo): String = listOf(
            normalizeVersion(release.tagName),
            release.apkName,
            release.expectedSha256?.lowercase(Locale.US).orEmpty()
        ).joinToString("\u0000")

        fun isAllowedOtaUrl(rawUrl: String): Boolean {
            val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return false
            if (uri.scheme?.equals("https", ignoreCase = true) != true || uri.userInfo != null) return false
            if (uri.port != -1 && uri.port != 443) return false
            val host = uri.host?.lowercase(Locale.US) ?: return false
            return host == "github.com" ||
                host == "api.github.com" ||
                host == "objects.githubusercontent.com" ||
                host == "release-assets.githubusercontent.com" ||
                releaseAssetS3HostRegex.matches(host)
        }

        internal fun isCachedApkValid(
            file: File,
            cacheDir: File,
            expectedApkName: String,
            expectedSha256: String?
        ): Boolean {
            if (!isValidSha256(expectedSha256) || !file.isFile || file.length() <= 0L) return false
            return runCatching {
                val root = cacheDir.canonicalFile
                val cached = file.canonicalFile
                if (cached.parentFile != root) return@runCatching false
                if (!cached.name.equals(expectedApkName.replace(Regex("[^a-zA-Z0-9._-]"), "_"), ignoreCase = true)) {
                    return@runCatching false
                }
                val digest = MessageDigest.getInstance("SHA-256")
                FileInputStream(cached).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                actual.equals(expectedSha256, ignoreCase = true)
            }.getOrDefault(false)
        }

        private fun requireAllowedOtaUrl(rawUrl: String) {
            if (!isAllowedOtaUrl(rawUrl)) {
                throw SecurityException("OTA asset URL is not an allowed HTTPS GitHub release host.")
            }
        }

        private fun requireGitHubApiUrl(rawUrl: String) {
            val uri = runCatching { URI(rawUrl) }.getOrNull()
            if (!isAllowedOtaUrl(rawUrl) || uri?.host?.equals("api.github.com", ignoreCase = true) != true) {
                throw SecurityException("Private release assets must use the GitHub API HTTPS host.")
            }
        }

        fun parseGitHubReleaseJson(rawJson: String): GitHubReleaseInfo {
            val root = json.parseToJsonElement(rawJson).jsonObject
            val tagName = (root["tag_name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val name = (root["name"] as? JsonPrimitive)?.contentOrNull.orEmpty().ifBlank { tagName }
            val body = (root["body"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val publishedAt = (root["published_at"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val assets = (root["assets"] as? JsonArray) ?: JsonArray(emptyList())

            var apkObj: JsonObject? = null
            val assetsByName = linkedMapOf<String, JsonObject>()

            for (el in assets) {
                val obj = el as? JsonObject ?: continue
                val assetName = (obj["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                if (assetName.endsWith(".apk", ignoreCase = true) && apkObj == null) apkObj = obj
                if (assetName.isNotBlank()) assetsByName[assetName.lowercase(Locale.US)] = obj
            }

            val apk = apkObj ?: throw IllegalStateException("Latest GitHub release ($tagName) has no .apk asset attached.")
            val apkName = (apk["name"] as? JsonPrimitive)?.contentOrNull ?: "PersonalSecretary.apk"
            val matchingShaObj = assetsByName["${apkName}.sha256".lowercase(Locale.US)]
            return GitHubReleaseInfo(
                tagName = tagName,
                versionName = normalizeVersion(tagName),
                title = name,
                releaseNotes = body.ifBlank { "No release notes provided." },
                publishedAt = publishedAt,
                apkName = apkName,
                apkSizeBytes = (apk["size"] as? JsonPrimitive)?.longOrNull ?: 0L,
                browserDownloadUrl = (apk["browser_download_url"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                apiAssetUrl = (apk["url"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                sha256AssetApiUrl = (matchingShaObj?.get("url") as? JsonPrimitive)?.contentOrNull,
                sha256BrowserUrl = (matchingShaObj?.get("browser_download_url") as? JsonPrimitive)?.contentOrNull,
                expectedSha256 = extractSha256FromText(body)
            )
        }
    }
}
