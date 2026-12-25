package com.personalsecretary.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personalsecretary.app.data.ExecutiveSnapshot
import com.personalsecretary.app.data.MusicPlayEvent
import com.personalsecretary.app.ui.components.BentoMetricTile
import com.personalsecretary.app.ui.components.ExecutiveCard
import com.personalsecretary.app.ui.components.SectionHeader
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.AuroraSapphire
import com.personalsecretary.app.ui.theme.CardBorder
import com.personalsecretary.app.ui.theme.CardSurfaceElevated
import com.personalsecretary.app.ui.theme.CoralAccent
import com.personalsecretary.app.ui.theme.EmeraldAccent
import com.personalsecretary.app.ui.theme.ObsidianBg
import com.personalsecretary.app.ui.theme.SkyAccent
import com.personalsecretary.app.ui.theme.TextMuted
import com.personalsecretary.app.ui.theme.TextPrimary
import com.personalsecretary.app.ui.theme.TextSecondary
import com.personalsecretary.app.ui.theme.VioletAccent

@Composable
fun MusicHubTabContent(
    snapshot: ExecutiveSnapshot,
    isSyncingMusic: Boolean,
    onSyncOnePlusMusic: () -> Unit,
    onControlMusic: (action: String, query: String?, sleepMinutes: Int?) -> Unit,
    onAskClaraAboutMusic: (String) -> Unit
) {
    val music = snapshot.musicTaste

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Live OnePlus Music Beta Player & Transport Controls
        item {
            ExecutiveCard(borderColor = VioletAccent.copy(alpha = 0.55f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(VioletAccent.copy(alpha = 0.3f), AuroraSapphire.copy(alpha = 0.25f))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.MusicNote, contentDescription = null, tint = VioletAccent, modifier = Modifier.size(22.dp))
                        }
                        Column {
                            Text(
                                text = "OnePlus Music Beta",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    music.connectedPackage.isNotBlank() -> "Media3 Linked · Synced ${music.lastMusicSyncLabel}"
                                    music.isOnePlusMusicInstalled -> "Detected · Tap Sync to analyze"
                                    else -> "Not detected on device"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (music.connectedPackage.isNotBlank()) EmeraldAccent else TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(onClick = onSyncOnePlusMusic, enabled = !isSyncingMusic) {
                        if (isSyncingMusic) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = VioletAccent)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Sync OnePlus Music", tint = VioletAccent)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = CardSurfaceElevated,
                    border = BorderStroke(0.75.dp, VioletAccent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = if (music.nowPlayingTitle.isNotBlank()) {
                                if (music.isNowPlaying) "NOW PLAYING" else "PAUSED"
                            } else {
                                "READY TO CONTROL"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (music.isNowPlaying) EmeraldAccent else AccentGold,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = music.nowPlayingTitle.ifBlank { "No active track — tap Play or pick an artist below" },
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (music.nowPlayingArtist.isNotBlank()) {
                            Text(
                                text = buildString {
                                    append(music.nowPlayingArtist)
                                    if (music.nowPlayingAlbum.isNotBlank()) append(" · ${music.nowPlayingAlbum}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { onControlMusic("previous", null, null) }) {
                                Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", tint = TextPrimary)
                            }
                            Surface(
                                onClick = { onControlMusic(if (music.isNowPlaying) "pause" else "play", null, null) },
                                shape = CircleShape,
                                color = AccentGold,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (music.isNowPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (music.isNowPlaying) "Pause" else "Play",
                                        tint = ObsidianBg
                                    )
                                }
                            }
                            IconButton(onClick = { onControlMusic("next", null, null) }) {
                                Icon(Icons.Default.SkipNext, contentDescription = "Next", tint = TextPrimary)
                            }
                            IconButton(onClick = { onControlMusic("toggle_favorite", null, null) }) {
                                Icon(Icons.Default.Favorite, contentDescription = "Favorite track", tint = CoralAccent)
                            }
                            IconButton(onClick = { onControlMusic("set_sleep_timer", null, 20) }) {
                                Icon(Icons.Default.Bedtime, contentDescription = "20m sleep timer", tint = SkyAccent)
                            }
                        }
                    }
                }
            }
        }

        // 2. 2x2 Music Taste Bento Metrics
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BentoMetricTile(
                    icon = Icons.Default.Favorite,
                    accent = CoralAccent,
                    label = "Favorites",
                    value = "${music.favoritesCount}",
                    subtext = "${music.librarySize} songs in library",
                    onClick = onSyncOnePlusMusic,
                    modifier = Modifier.weight(1f)
                )
                BentoMetricTile(
                    icon = Icons.Default.MusicNote,
                    accent = VioletAccent,
                    label = "Tracked Listens",
                    value = "${music.totalTrackedPlays}",
                    subtext = if (music.peakListeningWindow.isNotBlank()) "Peak: ${music.peakListeningWindow}" else "${music.totalListenMinutes}m tracked",
                    badgeText = if (music.preferredEra.isNotBlank()) music.preferredEra else null,
                    onClick = onSyncOnePlusMusic,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 3. Taste DNA & Artists (Tap any artist to play immediately!)
        item {
            ExecutiveCard {
                SectionHeader(
                    title = "Your Music Taste DNA",
                    subtitle = "Tap any artist or genre pill to play in OnePlus Music beta"
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = music.tasteHeadline.ifBlank { "Tap Sync to read favorites, recently played & library genres from OnePlus Music beta." },
                    style = MaterialTheme.typography.bodyMedium,
                    color = AccentGold
                )

                if (music.topArtists.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("Top Artists", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        music.topArtists.take(8).forEach { artist ->
                            Surface(
                                onClick = { onControlMusic("play_match", artist.label, null) },
                                shape = RoundedCornerShape(50),
                                color = CardSurfaceElevated,
                                border = BorderStroke(0.75.dp, VioletAccent.copy(alpha = 0.45f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = VioletAccent, modifier = Modifier.size(14.dp))
                                    Text("${artist.label} (${artist.count})", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                                }
                            }
                        }
                    }
                }

                if (music.topGenres.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("Top Genres & Vibes", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        music.topGenres.take(6).forEach { g ->
                            Surface(
                                onClick = { onControlMusic("play_match", g.label, null) },
                                shape = RoundedCornerShape(50),
                                color = AccentGold.copy(alpha = 0.14f),
                                border = BorderStroke(0.75.dp, AccentGold.copy(alpha = 0.4f))
                            ) {
                                Text(
                                    text = g.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AccentGold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }
                }

                if (music.moodTraits.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    music.moodTraits.forEach { trait ->
                        Text(
                            text = "• $trait",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onSyncOnePlusMusic,
                        enabled = !isSyncingMusic,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isSyncingMusic) "Syncing..." else "Sync Library")
                    }
                    Button(
                        onClick = {
                            onAskClaraAboutMusic(
                                "Analyze my OnePlus Music beta listening history, favorite tracks, top artists, genres, and time-of-day moods using get_music_preferences — summarize my music personality and recommend 5 songs or artists I'll love."
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentGold, contentColor = ObsidianBg),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Ask Clara")
                    }
                }
            }
        }

        // 4. Favorites & Recent Tracks (1-Tap Play in OnePlus Music Beta)
        val tracksToShow = (music.favoriteSongs + music.recentPlays)
            .distinctBy { "${it.title.lowercase()}|${it.artist.lowercase()}" }
            .take(16)
        if (tracksToShow.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Favorites & Recent Plays",
                    subtitle = "Tap any song to play directly in OnePlus Music beta"
                )
            }
            items(tracksToShow, key = { it.id }) { track ->
                MusicTrackRow(
                    track = track,
                    onPlay = { onControlMusic("play_match", track.title, null) }
                )
            }
        }
    }
}

@Composable
private fun MusicTrackRow(
    track: MusicPlayEvent,
    onPlay: () -> Unit
) {
    Surface(
        onClick = onPlay,
        shape = RoundedCornerShape(16.dp),
        color = CardSurfaceElevated,
        border = BorderStroke(0.75.dp, if (track.isFavorite) CoralAccent.copy(alpha = 0.32f) else CardBorder.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background((if (track.isFavorite) CoralAccent else VioletAccent).copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (track.isFavorite) Icons.Default.Favorite else Icons.Default.PlayArrow,
                    contentDescription = "Play ${track.title}",
                    tint = if (track.isFavorite) CoralAccent else VioletAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(track.artist)
                        if (track.genre.isNotBlank()) append(" · ${track.genre}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = CardBorder.copy(alpha = 0.5f)
            ) {
                Text(
                    text = if (track.isFavorite) "Favorite" else track.timeBucket,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
