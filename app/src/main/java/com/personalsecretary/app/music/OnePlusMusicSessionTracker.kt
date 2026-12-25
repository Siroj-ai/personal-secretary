package com.personalsecretary.app.music

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.personalsecretary.app.data.MusicPlayEvent
import com.personalsecretary.app.data.SecretaryDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Observes live OnePlus Music beta playback sessions via Android's official [MediaSessionManager]
 * (bound to our existing NotificationListenerService — zero extra permissions needed).
 *
 * Records real completed listens vs quick skips (<25s) and updates live Now Playing state.
 */
class OnePlusMusicSessionTracker(
    private val context: Context,
    private val listenerComponent: ComponentName,
    private val database: SecretaryDatabase,
    private val scope: CoroutineScope
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var sessionManager: MediaSessionManager? = null
    private var attachedController: MediaController? = null

    private data class ActiveTrack(
        val packageName: String,
        val mediaId: String,
        val title: String,
        val artist: String,
        val album: String,
        val genre: String,
        val releaseYear: Int,
        val durationMs: Long,
        val startedAtWallMs: Long,
        var accumulatedPlayMs: Long = 0L,
        var lastPlayingRealtimeMs: Long = 0L
    )

    private var currentTrack: ActiveTrack? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        attachToOnePlusController(controllers.orEmpty())
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            val ctrl = attachedController ?: return
            handleMetadataUpdate(ctrl.packageName, metadata, ctrl.playbackState)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val ctrl = attachedController ?: return
            handlePlaybackStateUpdate(ctrl.packageName, ctrl.metadata, state)
        }

        override fun onSessionDestroyed() {
            flushAndRecordCurrentTrack()
            MusicListeningEvents.updateNowPlaying(NowPlayingMusicState())
            detachController()
        }
    }

    fun start() {
        mainHandler.post {
            runCatching {
                val mgr = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                    ?: return@runCatching
                sessionManager = mgr
                mgr.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, mainHandler)
                val active = mgr.getActiveSessions(listenerComponent)
                attachToOnePlusController(active)
            }
        }
    }

    fun stop() {
        mainHandler.post {
            flushAndRecordCurrentTrack()
            detachController()
            runCatching { sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener) }
            sessionManager = null
        }
    }

    private fun attachToOnePlusController(controllers: List<MediaController>) {
        val target = controllers.firstOrNull { MusicTasteAnalyzer.isOnePlusMusicPackage(it.packageName) }
        if (target == null) {
            flushAndRecordCurrentTrack()
            detachController()
            return
        }
        if (attachedController?.sessionToken == target.sessionToken) return

        detachController()
        attachedController = target
        runCatching { target.registerCallback(controllerCallback, mainHandler) }
        handleMetadataUpdate(target.packageName, target.metadata, target.playbackState)
    }

    private fun detachController() {
        val prev = attachedController
        attachedController = null
        if (prev != null) {
            runCatching { prev.unregisterCallback(controllerCallback) }
        }
    }

    private fun handleMetadataUpdate(pkg: String, metadata: MediaMetadata?, state: PlaybackState?) {
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
        val artist = MusicTasteAnalyzer.normalizeArtist(
            metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
        )
        val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim().orEmpty()
        val genre = metadata?.getString(MediaMetadata.METADATA_KEY_GENRE)?.trim().orEmpty()
        val mediaId = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)?.trim().orEmpty()
        val year = metadata?.getLong(MediaMetadata.METADATA_KEY_YEAR)?.toInt() ?: 0
        val durationMs = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
        val isPlaying = state?.state == PlaybackState.STATE_PLAYING

        if (title.isBlank()) {
            MusicListeningEvents.updateNowPlaying(NowPlayingMusicState(packageName = pkg, isPlaying = false))
            return
        }

        MusicListeningEvents.updateNowPlaying(
            NowPlayingMusicState(
                packageName = pkg,
                title = title,
                artist = artist,
                album = album,
                isPlaying = isPlaying
            )
        )

        val prev = currentTrack
        val sameTrack = prev != null &&
            prev.title.equals(title, ignoreCase = true) &&
            prev.artist.equals(artist, ignoreCase = true)

        if (!sameTrack) {
            flushAndRecordCurrentTrack()
            currentTrack = ActiveTrack(
                packageName = pkg,
                mediaId = mediaId,
                title = title,
                artist = artist,
                album = album,
                genre = genre,
                releaseYear = year,
                durationMs = durationMs,
                startedAtWallMs = System.currentTimeMillis(),
                lastPlayingRealtimeMs = if (isPlaying) SystemClock.elapsedRealtime() else 0L
            )
        } else if (prev != null) {
            updatePlayTimer(prev, isPlaying)
        }
    }

    private fun handlePlaybackStateUpdate(pkg: String, metadata: MediaMetadata?, state: PlaybackState?) {
        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
        val track = currentTrack
        if (track == null) {
            if (metadata != null) {
                handleMetadataUpdate(pkg, metadata, state)
            }
            return
        }
        updatePlayTimer(track, isPlaying)
        MusicListeningEvents.updateNowPlaying(
            NowPlayingMusicState(
                packageName = pkg,
                title = track.title,
                artist = track.artist,
                album = track.album,
                isPlaying = isPlaying
            )
        )
        if (state?.state == PlaybackState.STATE_STOPPED) {
            flushAndRecordCurrentTrack()
        }
    }

    private fun updatePlayTimer(track: ActiveTrack, isPlaying: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (isPlaying) {
            if (track.lastPlayingRealtimeMs == 0L) {
                track.lastPlayingRealtimeMs = now
            }
        } else {
            if (track.lastPlayingRealtimeMs > 0L) {
                val delta = (now - track.lastPlayingRealtimeMs).coerceAtLeast(0L)
                track.accumulatedPlayMs += delta
                track.lastPlayingRealtimeMs = 0L
            }
        }
    }

    private fun flushAndRecordCurrentTrack() {
        val track = currentTrack ?: return
        currentTrack = null
        updatePlayTimer(track, isPlaying = false)

        // Ignore ultra-brief (<4s) accidental metadata flashes when scrolling queue
        if (track.accumulatedPlayMs < 4_000L) return

        val outcome = MusicTasteAnalyzer.classifyPlaybackOutcome(track.accumulatedPlayMs, track.durationMs)
        val event = MusicPlayEvent(
            id = "live_${track.startedAtWallMs}_${UUID.randomUUID().toString().take(6)}",
            sourcePackage = track.packageName,
            mediaId = track.mediaId,
            title = track.title,
            artist = track.artist,
            album = track.album,
            genre = track.genre,
            releaseYear = track.releaseYear,
            durationMs = track.durationMs,
            listenedMs = track.accumulatedPlayMs,
            playedAtMillis = track.startedAtWallMs,
            isFavorite = false,
            outcome = outcome,
            timeBucket = MusicTasteAnalyzer.timeBucketForMillis(track.startedAtWallMs)
        )

        scope.launch {
            runCatching {
                val profile = database.loadProfile()
                if (!profile.onePlusMusicSyncEnabled) return@runCatching
                database.upsertMusicPlayEvents(listOf(event))
                MusicListeningEvents.notifyUpdated()
            }
        }
    }
}
