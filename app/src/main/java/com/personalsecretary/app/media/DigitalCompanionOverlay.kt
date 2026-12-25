package com.personalsecretary.app.media

import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SecretaryVideoSlot
import com.personalsecretary.app.ui.theme.AccentGold
import com.personalsecretary.app.ui.theme.CardBorder
import com.personalsecretary.app.ui.theme.CoralAccent
import com.personalsecretary.app.ui.theme.EmeraldAccent
import com.personalsecretary.app.ui.theme.ObsidianBg
import com.personalsecretary.app.ui.theme.SkyAccent
import com.personalsecretary.app.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

/**
 * Persistent global Digital Companion overlay anchored flush above the bottom navigation bar.
 *
 * Uses [ChromaKeyVideoTextureView] to remove green-screen backdrops in real time on the GPU
 * so the companion stands directly inside the app UI across all tabs, auto-dodges the keyboard,
 * snaps left/right via horizontal drag, and offers 1-tap voice/chat controls on tap.
 */
@OptIn(UnstableApi::class)
@Composable
fun BoxScope.DigitalCompanionOverlay(
    profile: SecretaryProfile,
    activeSlot: SecretaryVideoSlot,
    videoPath: String?,
    statusBadge: String?,
    isSpeakingVoice: Boolean,
    onAskCompanion: () -> Unit,
    onSpeakOrStopBriefing: () -> Unit,
    onToggleMute: () -> Unit,
    onAnchorSideChanged: (anchorRight: Boolean) -> Unit,
    onAlertBadgeClick: (() -> Unit)? = null,
    onOneShotFinished: () -> Unit = {},
    defaultCompactMode: Boolean = true,
    bottomDockClearanceDp: Int = 86
) {
    val candidateFile = remember(videoPath) { videoPath?.let(::File) }
    val fileIdentity = remember(videoPath) { videoFileIdentity(candidateFile) }
    val validFile = remember(videoPath, fileIdentity) {
        candidateFile?.takeIf { fileIdentity != null }
    }
    if (validFile == null) return

    var userExpandedOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var showQuickActions by remember { mutableStateOf(false) }
    var playbackFailed by remember(fileIdentity) { mutableStateOf(false) }
    var dragDeltaX by remember { mutableFloatStateOf(0f) }

    val isActiveReaction = isSpeakingVoice ||
        activeSlot == SecretaryVideoSlot.SPEAKING ||
        activeSlot == SecretaryVideoSlot.THINKING ||
        activeSlot == SecretaryVideoSlot.GREETING ||
        activeSlot == SecretaryVideoSlot.CELEBRATING

    val density = LocalDensity.current
    val isKeyboardOpen = WindowInsets.ime.getBottom(density) > 0
    val isMinimized = when {
        isKeyboardOpen || playbackFailed -> true
        isActiveReaction -> false
        userExpandedOverride != null -> !userExpandedOverride!!
        else -> defaultCompactMode
    }
    val effectivelyMinimized = isMinimized

    // Auto-hide quick action pill after 5s so the UI stays clean
    LaunchedEffect(showQuickActions) {
        if (showQuickActions) {
            delay(5000L)
            showQuickActions = false
        }
    }

    val chromaConfig = remember(
        profile.companionGreenScreenEnabled,
        profile.chromaKeyHex,
        profile.chromaKeySensitivity,
        profile.chromaKeySmoothness,
        profile.chromaKeyDespill
    ) {
        ChromaKeyConfig.fromProfile(profile)
    }

    val scale = profile.companionOverlayScale.coerceIn(0.75f, 1.35f)
    val baseWidthDp = (154f * scale).dp
    val baseHeightDp = (242f * scale).dp
    val animatedWidth by animateDpAsState(
        targetValue = if (activeSlot == SecretaryVideoSlot.SPEAKING) baseWidthDp * 1.07f else baseWidthDp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "companion_w"
    )
    val animatedHeight by animateDpAsState(
        targetValue = if (activeSlot == SecretaryVideoSlot.SPEAKING) baseHeightDp * 1.07f else baseHeightDp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "companion_h"
    )

    val moodAccent = when (activeSlot) {
        SecretaryVideoSlot.SPEAKING -> EmeraldAccent
        SecretaryVideoSlot.CELEBRATING -> EmeraldAccent
        SecretaryVideoSlot.ALERT -> CoralAccent
        SecretaryVideoSlot.GREETING -> SkyAccent
        SecretaryVideoSlot.THINKING -> AccentGold
        SecretaryVideoSlot.IDLE -> AccentGold
    }

    val alignment = if (profile.companionOverlayAnchorRight) Alignment.BottomEnd else Alignment.BottomStart

    if (effectivelyMinimized) {
        // Unobtrusive floating Digital Companion orb pill (never blocks forms or keyboard)
        Surface(
            onClick = {
                if (playbackFailed) playbackFailed = false
                userExpandedOverride = true
            },
            color = ObsidianBg.copy(alpha = 0.90f),
            shape = CircleShape,
            border = BorderStroke(1.5.dp, moodAccent.copy(alpha = 0.75f)),
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(alignment)
                .padding(start = 14.dp, end = 14.dp, bottom = (bottomDockClearanceDp + 10).dp)
                .size(46.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(moodAccent.copy(alpha = 0.30f), Color.Transparent)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = "Show ${profile.secretaryName}",
                    tint = moodAccent,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
        return
    }

    val isOneShot = activeSlot == SecretaryVideoSlot.GREETING || activeSlot == SecretaryVideoSlot.CELEBRATING

    // Persistent floating container — only occupies her silhouette width/height so surrounding cards stay clickable
    Box(
        modifier = Modifier
            .align(alignment)
            .offset { IntOffset(dragDeltaX.roundToInt(), 0) }
            .padding(start = 6.dp, end = 6.dp, bottom = bottomDockClearanceDp.dp)
    ) {
        Column(
            horizontalAlignment = if (profile.companionOverlayAnchorRight) Alignment.End else Alignment.Start
        ) {
            // Quick action toolbar floating cleanly above/beside her when tapped
            AnimatedVisibility(
                visible = showQuickActions,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180))
            ) {
                Surface(
                    color = ObsidianBg.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, AccentGold.copy(alpha = 0.55f)),
                    shadowElevation = 8.dp,
                    modifier = Modifier.padding(bottom = 6.dp, start = 4.dp, end = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        IconButton(
                            onClick = {
                                showQuickActions = false
                                onAskCompanion()
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = "Ask ${profile.secretaryName}",
                                tint = AccentGold,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                showQuickActions = false
                                onSpeakOrStopBriefing()
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (isSpeakingVoice) Icons.Default.Stop else Icons.Default.RecordVoiceOver,
                                contentDescription = if (isSpeakingVoice) "Stop speaking" else "Speak briefing",
                                tint = if (isSpeakingVoice) CoralAccent else EmeraldAccent,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(
                            onClick = onToggleMute,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = if (profile.videoMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Toggle video audio",
                                tint = TextPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                showQuickActions = false
                                userExpandedOverride = false
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "Minimize companion",
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Transparent GPU green-screen companion viewport standing flush on the bottom bar
            Box(
                modifier = Modifier
                    .width(animatedWidth)
                    .height(animatedHeight)
                    .then(
                        if (!chromaConfig.enabled) {
                            Modifier
                                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 10.dp, bottomEnd = 10.dp))
                                .border(
                                    1.dp,
                                    CardBorder,
                                    RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 10.dp, bottomEnd = 10.dp)
                                )
                        } else {
                            Modifier
                        }
                    )
                    .pointerInput(profile.companionOverlayAnchorRight) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                val thresholdPx = with(density) { 54.dp.toPx() }
                                if (profile.companionOverlayAnchorRight && dragDeltaX < -thresholdPx) {
                                    onAnchorSideChanged(false)
                                } else if (!profile.companionOverlayAnchorRight && dragDeltaX > thresholdPx) {
                                    onAnchorSideChanged(true)
                                }
                                dragDeltaX = 0f
                            },
                            onDragCancel = { dragDeltaX = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                dragDeltaX = (dragDeltaX + dragAmount).coerceIn(-360f, 360f)
                            }
                        )
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        showQuickActions = !showQuickActions
                    }
            ) {
                // Soft ambient mood halo behind the companion cutout so she blends naturally into dark UI
                if (chromaConfig.enabled) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .width(animatedWidth * 0.85f)
                            .height(animatedHeight * 0.72f)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        moodAccent.copy(alpha = 0.22f),
                                        moodAccent.copy(alpha = 0.07f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                }

                ChromaKeyExoVideoPlayer(
                    file = validFile,
                    chromaConfig = chromaConfig,
                    isMuted = profile.videoMuted,
                    repeatLoop = !isOneShot,
                    onPlaybackEnded = {
                        if (isOneShot) onOneShotFinished()
                    },
                    onError = { playbackFailed = true },
                    modifier = Modifier.fillMaxSize()
                )

                // Compact live status / alert pill tucked cleanly at the bottom edge
                val pillLabel = statusBadge?.takeIf { it.isNotBlank() }
                if (pillLabel != null && (activeSlot != SecretaryVideoSlot.IDLE || showQuickActions)) {
                    val isAlertClickable = activeSlot == SecretaryVideoSlot.ALERT && onAlertBadgeClick != null
                    Surface(
                        onClick = {
                            if (isAlertClickable) onAlertBadgeClick.invoke()
                            else showQuickActions = !showQuickActions
                        },
                        color = ObsidianBg.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, moodAccent.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 6.dp, start = 6.dp, end = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(moodAccent)
                            )
                            Text(
                                text = pillLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun ChromaKeyExoVideoPlayer(
    file: File,
    chromaConfig: ChromaKeyConfig,
    isMuted: Boolean,
    repeatLoop: Boolean = true,
    onPlaybackEnded: () -> Unit = {},
    onError: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var firstFrameRendered by remember { mutableStateOf(false) }
    var textureViewRef by remember { mutableStateOf<ChromaKeyVideoTextureView?>(null) }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = if (repeatLoop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            playWhenReady = true
        }
    }

    LaunchedEffect(repeatLoop) {
        exoPlayer.repeatMode = if (repeatLoop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    LaunchedEffect(file.absolutePath, file.lastModified(), file.length()) {
        runCatching {
            exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }.onFailure { onError() }
    }

    LaunchedEffect(isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(chromaConfig, textureViewRef) {
        textureViewRef?.setChromaKeyConfig(chromaConfig)
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    textureViewRef?.setVideoDimensions(videoSize.width, videoSize.height)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    onPlaybackEnded()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                onError()
            }
        }
        exoPlayer.addListener(listener)

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> exoPlayer.pause()
                Lifecycle.Event.ON_RESUME -> exoPlayer.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.removeListener(listener)
            exoPlayer.clearVideoSurface()
            exoPlayer.release()
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (firstFrameRendered) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "companion_video_alpha"
    )

    AndroidView(
        factory = { ctx ->
            ChromaKeyVideoTextureView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setChromaKeyConfig(chromaConfig)
                setOnVideoSurfaceListener { surface ->
                    if (surface != null) {
                        exoPlayer.setVideoSurface(surface)
                    } else {
                        exoPlayer.clearVideoSurface()
                    }
                }
                textureViewRef = this
            }
        },
        update = { view ->
            textureViewRef = view
            view.setChromaKeyConfig(chromaConfig)
        },
        modifier = modifier.alpha(alpha)
    )
}
