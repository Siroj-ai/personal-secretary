package com.personalsecretary.app.music

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.personalsecretary.app.data.MusicPlayEvent
import com.personalsecretary.app.data.MusicSyncMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class NowPlayingMusicState(
    val packageName: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val isPlaying: Boolean = false
)

object MusicListeningEvents {
    private val _updates = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val updates: SharedFlow<Unit> = _updates.asSharedFlow()

    private val _nowPlaying = MutableStateFlow(NowPlayingMusicState())
    val nowPlaying: StateFlow<NowPlayingMusicState> = _nowPlaying.asStateFlow()

    fun notifyUpdated() {
        _updates.tryEmit(Unit)
    }

    fun updateNowPlaying(state: NowPlayingMusicState) {
        _nowPlaying.value = state
    }
}

data class OnePlusMusicSyncResult(
    val connectedPackage: String,
    val events: List<MusicPlayEvent>,
    val meta: MusicSyncMeta,
    val nowPlaying: NowPlayingMusicState
)

/**
 * Native Media3 MediaBrowser bridge that communicates directly with OnePlus Music beta
 * (`com.oneplusmusic.app.v2.beta`, or release `.v2` / `.debug`) via its exported
 * `MediaLibraryService` (`PlaybackService`) to read /favorites, /recent, /songs, live Now Playing,
 * and execute real playback commands (play/pause/skip/favorite/sleep timer/play matching track).
 */
object OnePlusMusicBridge {

    private const val FAVORITES_ROOT = "/favorites"
    private const val RECENT_ROOT = "/recent"
    private const val SONGS_ROOT = "/songs"

    private const val CUSTOM_ACTION_TOGGLE_FAVORITE = "com.oneplusmusic.app.v2.TOGGLE_FAVORITE"
    private const val CUSTOM_ACTION_SET_SLEEP_TIMER = "com.oneplusmusic.app.v2.SET_SLEEP_TIMER"

    fun findInstalledOnePlusMusicPackage(context: Context): String? {
        val pm = context.packageManager
        for (pkg in MusicTasteAnalyzer.ONEPLUS_MUSIC_PACKAGES) {
            val installed = runCatching {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
            if (installed) return pkg
        }
        return null
    }

    @OptIn(UnstableApi::class)
    suspend fun syncFromOnePlusMusic(context: Context): Result<OnePlusMusicSyncResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val pkg = findInstalledOnePlusMusicPackage(context)
                    ?: throw IllegalStateException("OnePlus Music beta is not installed on this device.")

                val token = SessionToken(
                    context.applicationContext,
                    ComponentName(pkg, MusicTasteAnalyzer.ONEPLUS_PLAYBACK_SERVICE_CLASS)
                )
                val browserFuture = MediaBrowser.Builder(context.applicationContext, token).buildAsync()
                var browser: MediaBrowser? = null
                try {
                    browser = browserFuture.get(6, TimeUnit.SECONDS)

                    // Complete MediaLibraryService root handshake on Main looper first
                    val rootFuture = withContext(Dispatchers.Main) { browser.getLibraryRoot(null) }
                    runCatching { rootFuture.get(4, TimeUnit.SECONDS) }

                    val favorites = fetchChildrenSafe(browser, FAVORITES_ROOT, 150)
                    val recents = fetchChildrenSafe(browser, RECENT_ROOT, 100)
                    val allSongs = fetchChildrenSafe(browser, SONGS_ROOT, 300)

                    val now = System.currentTimeMillis()
                    val favIds = favorites.map { it.mediaId }.toSet()
                    val out = mutableListOf<MusicPlayEvent>()

                    // 1. Favorites (strongest taste signal)
                    favorites.forEachIndexed { idx, item ->
                        item.toMusicPlayEvent(
                            pkg = pkg,
                            id = stableSyncId("fav", pkg, item.mediaId, item.mediaMetadata.title?.toString().orEmpty()),
                            outcome = "FAVORITE_SYNC",
                            isFavorite = true,
                            playedAtMillis = now - (idx * 1_000L)
                        )?.let { out += it }
                    }

                    // 2. Recently Played
                    recents.forEachIndexed { idx, item ->
                        item.toMusicPlayEvent(
                            pkg = pkg,
                            id = stableSyncId("rec", pkg, item.mediaId, item.mediaMetadata.title?.toString().orEmpty()),
                            outcome = "RECENT_SYNC",
                            isFavorite = item.mediaId in favIds,
                            playedAtMillis = now - (idx * 60_000L)
                        )?.let { out += it }
                    }

                    // 3. Library sample (captures genre & era breadth even on fresh install)
                    allSongs.take(180).forEachIndexed { idx, item ->
                        if (item.mediaId !in favIds) {
                            item.toMusicPlayEvent(
                                pkg = pkg,
                                id = stableSyncId("lib", pkg, item.mediaId, item.mediaMetadata.title?.toString().orEmpty()),
                                outcome = "LIBRARY_SYNC",
                                isFavorite = false,
                                playedAtMillis = now - 30L * 24L * 3600L * 1000L - (idx * 1_000L)
                            )?.let { out += it }
                        }
                    }

                    // 4. Current live Now Playing track + active playback queue from MediaBrowser
                    val (nowPlaying, queueItems, currentIdx) = withContext(Dispatchers.Main) {
                        val cur = browser.currentMediaItem
                        val playing = browser.isPlaying
                        val curIndex = browser.currentMediaItemIndex
                        val count = browser.mediaItemCount.coerceAtMost(300)
                        val queue = buildList(count) {
                            for (i in 0 until count) {
                                runCatching { browser.getMediaItemAt(i) }.getOrNull()?.let { add(it) }
                            }
                        }
                        Triple(
                            NowPlayingMusicState(
                                packageName = pkg,
                                title = cur?.mediaMetadata?.title?.toString().orEmpty(),
                                artist = cur?.mediaMetadata?.artist?.toString().orEmpty(),
                                album = cur?.mediaMetadata?.albumTitle?.toString().orEmpty(),
                                isPlaying = playing
                            ),
                            queue,
                            curIndex
                        )
                    }
                    if (nowPlaying.title.isNotBlank()) {
                        MusicListeningEvents.updateNowPlaying(nowPlaying)
                    }

                    // 5. Fallback / supplement from active OnePlus Music playback queue
                    // (guarantees full artist/genre taste profiling even if MediaLibraryService getChildren is restricted)
                    val existingMediaIds = out.mapTo(mutableSetOf()) { it.mediaId }
                    queueItems.forEachIndexed { idx, item ->
                        if (item.mediaId.isBlank() || item.mediaId !in existingMediaIds) {
                            val isCurrentOrNear = currentIdx >= 0 && kotlin.math.abs(idx - currentIdx) <= 15
                            item.toMusicPlayEvent(
                                pkg = pkg,
                                id = stableSyncId("que", pkg, item.mediaId, item.mediaMetadata.title?.toString().orEmpty()),
                                outcome = if (isCurrentOrNear) "RECENT_SYNC" else "LIBRARY_SYNC",
                                isFavorite = item.mediaId in favIds,
                                playedAtMillis = if (isCurrentOrNear) {
                                    now - (kotlin.math.abs(idx - currentIdx) * 180_000L)
                                } else {
                                    now - 14L * 24L * 3600L * 1000L - (idx * 1_000L)
                                }
                            )?.let {
                                out += it
                                if (item.mediaId.isNotBlank()) existingMediaIds += item.mediaId
                            }
                        }
                    }

                    val syncLabel = SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(now))
                    val effectiveLibrarySize = maxOf(allSongs.size, queueItems.size)
                    val meta = MusicSyncMeta(
                        connectedPackage = pkg,
                        librarySize = effectiveLibrarySize,
                        favoritesCount = favorites.size,
                        lastSyncLabel = syncLabel,
                        lastSyncMillis = now
                    )
                    OnePlusMusicSyncResult(
                        connectedPackage = pkg,
                        events = out,
                        meta = meta,
                        nowPlaying = nowPlaying
                    )
                } finally {
                    withContext(Dispatchers.Main) {
                        runCatching { MediaBrowser.releaseFuture(browserFuture) }
                        runCatching { browser?.release() }
                    }
                }
            }
        }

    @OptIn(UnstableApi::class)
    suspend fun controlOnePlusMusic(
        context: Context,
        action: String,
        query: String? = null,
        sleepMinutes: Int? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val pkg = findInstalledOnePlusMusicPackage(context)
                ?: throw IllegalStateException("OnePlus Music beta is not installed on this device.")

            val token = SessionToken(
                context.applicationContext,
                ComponentName(pkg, MusicTasteAnalyzer.ONEPLUS_PLAYBACK_SERVICE_CLASS)
            )
            val browserFuture = MediaBrowser.Builder(context.applicationContext, token).buildAsync()
            var browser: MediaBrowser? = null
            try {
                browser = browserFuture.get(6, TimeUnit.SECONDS)
                val normalized = action.trim().lowercase(Locale.US)
                when (normalized) {
                    "play", "resume" -> {
                        withContext(Dispatchers.Main) {
                            browser.prepare()
                            browser.play()
                        }
                        "Resumed playback in OnePlus Music."
                    }
                    "pause", "stop" -> {
                        withContext(Dispatchers.Main) { browser.pause() }
                        "Paused OnePlus Music."
                    }
                    "next", "skip" -> {
                        withContext(Dispatchers.Main) { browser.seekToNext() }
                        "Skipped to the next track in OnePlus Music."
                    }
                    "previous", "prev", "back" -> {
                        withContext(Dispatchers.Main) { browser.seekToPrevious() }
                        "Went to the previous track in OnePlus Music."
                    }
                    "toggle_favorite", "favorite", "like" -> {
                        val cmdFuture = withContext(Dispatchers.Main) {
                            browser.sendCustomCommand(SessionCommand(CUSTOM_ACTION_TOGGLE_FAVORITE, Bundle.EMPTY), Bundle.EMPTY)
                        }
                        cmdFuture.get(4, TimeUnit.SECONDS)
                        "Toggled favorite on the current track in OnePlus Music."
                    }
                    "set_sleep_timer", "sleep_timer" -> {
                        val mins = (sleepMinutes ?: 20).coerceIn(1, 180)
                        val args = Bundle().apply {
                            putInt("minutes", mins)
                            putBoolean("fade_out", true)
                        }
                        val cmdFuture = withContext(Dispatchers.Main) {
                            browser.sendCustomCommand(SessionCommand(CUSTOM_ACTION_SET_SLEEP_TIMER, Bundle.EMPTY), args)
                        }
                        cmdFuture.get(4, TimeUnit.SECONDS)
                        "Set OnePlus Music sleep timer to $mins minutes."
                    }
                    "play_match", "play_song", "play_artist", "play_genre" -> {
                        val q = query?.trim().orEmpty()
                        if (q.isBlank()) {
                            withContext(Dispatchers.Main) {
                                browser.prepare()
                                browser.play()
                            }
                            "Started playback in OnePlus Music."
                        } else {
                            val queueWithIndex = withContext(Dispatchers.Main) {
                                val count = browser.mediaItemCount.coerceAtMost(400)
                                buildList(count) {
                                    for (i in 0 until count) {
                                        runCatching { browser.getMediaItemAt(i) }.getOrNull()?.let { add(i to it) }
                                    }
                                }
                            }
                            val qLower = q.lowercase(Locale.US)
                            val directQueueHit = queueWithIndex.firstOrNull { (_, item) ->
                                val m = item.mediaMetadata
                                val blob = "${m.title} ${m.artist} ${m.albumTitle} ${m.genre}".lowercase(Locale.US)
                                blob.contains(qLower)
                            }
                            if (directQueueHit != null) {
                                val (idx, hitItem) = directQueueHit
                                withContext(Dispatchers.Main) {
                                    browser.seekToDefaultPosition(idx)
                                    browser.prepare()
                                    browser.play()
                                }
                                val meta = hitItem.mediaMetadata
                                "Playing '${meta.title}' by ${meta.artist ?: "Unknown"} in OnePlus Music."
                            } else {
                                val pool = buildList {
                                    addAll(fetchChildrenSafe(browser, FAVORITES_ROOT, 150))
                                    addAll(fetchChildrenSafe(browser, RECENT_ROOT, 100))
                                    addAll(fetchChildrenSafe(browser, SONGS_ROOT, 400))
                                }.distinctBy { it.mediaId }

                                val matched = pool.filter { item ->
                                    val m = item.mediaMetadata
                                    val blob = "${m.title} ${m.artist} ${m.albumTitle} ${m.genre}".lowercase(Locale.US)
                                    blob.contains(qLower)
                                }
                                if (matched.isEmpty()) {
                                    throw IllegalStateException("No song, artist, or genre matching '$q' was found in OnePlus Music.")
                                }
                                val queue = matched.take(25)
                                withContext(Dispatchers.Main) {
                                    browser.setMediaItems(queue, 0, 0L)
                                    browser.prepare()
                                    browser.play()
                                }
                                val first = queue.first().mediaMetadata
                                "Playing '${first.title}' by ${first.artist ?: "Unknown"} in OnePlus Music (${queue.size} matching track${if (queue.size == 1) "" else "s"} queued)."
                            }
                        }
                    }
                    else -> throw IllegalArgumentException("Unsupported OnePlus Music action: $action")
                }
            } finally {
                withContext(Dispatchers.Main) {
                    runCatching { MediaBrowser.releaseFuture(browserFuture) }
                    runCatching { browser?.release() }
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun fetchChildrenSafe(browser: MediaBrowser, parentId: String, pageSize: Int): List<MediaItem> {
        return runCatching {
            val future = withContext(Dispatchers.Main) {
                browser.getChildren(parentId, 0, pageSize, null)
            }
            val res = future.get(6, TimeUnit.SECONDS)
            res.value?.toList().orEmpty()
        }.getOrDefault(emptyList())
    }

    @OptIn(UnstableApi::class)
    private fun MediaItem.toMusicPlayEvent(
        pkg: String,
        id: String,
        outcome: String,
        isFavorite: Boolean,
        playedAtMillis: Long
    ): MusicPlayEvent? {
        val m = mediaMetadata
        val title = m.title?.toString()?.trim().orEmpty()
        if (title.isBlank()) return null
        val durationMs = m.extras?.getLong("durationMs", 0L) ?: 0L
        return MusicPlayEvent(
            id = id,
            sourcePackage = pkg,
            mediaId = mediaId,
            title = title,
            artist = MusicTasteAnalyzer.normalizeArtist(m.artist?.toString().orEmpty()),
            album = m.albumTitle?.toString()?.trim().orEmpty(),
            genre = m.genre?.toString()?.trim().orEmpty(),
            releaseYear = m.releaseYear ?: 0,
            durationMs = durationMs.coerceAtLeast(0L),
            listenedMs = if (outcome == "RECENT_SYNC") durationMs.coerceAtLeast(0L) else 0L,
            playedAtMillis = playedAtMillis,
            isFavorite = isFavorite,
            outcome = outcome,
            timeBucket = MusicTasteAnalyzer.timeBucketForMillis(playedAtMillis)
        )
    }

    private fun stableSyncId(prefix: String, pkg: String, mediaId: String, title: String): String {
        val seed = "$prefix|$pkg|$mediaId|${title.lowercase(Locale.US)}"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return "${prefix}_" + digest.take(8).joinToString("") { "%02x".format(it) }
    }
}
