package com.personalsecretary.app.voice

internal data class GoogleTtsUtteranceTag(
    val generation: Long,
    val isFinal: Boolean
)

internal fun googleTtsUtteranceId(generation: Long, index: Int, isFinal: Boolean): String =
    "clara:$generation:${if (isFinal) "last" else "chunk:$index"}"

internal fun googleTtsPauseUtteranceId(generation: Long, index: Int): String =
    "clara:$generation:pause:$index"

internal fun parseGoogleTtsUtteranceTag(utteranceId: String?): GoogleTtsUtteranceTag? {
    if (utteranceId == null) return null
    val match = Regex("^clara:(\\d+):(last|chunk:\\d+|pause:\\d+)$").matchEntire(utteranceId) ?: return null
    return GoogleTtsUtteranceTag(
        generation = match.groupValues[1].toLongOrNull() ?: return null,
        isFinal = match.groupValues[2] == "last"
    )
}

internal fun VoiceEngineState.beginPlayback(messageId: String?): VoiceEngineState = copy(
    playbackGeneration = playbackGeneration + 1,
    isSpeaking = false,
    activeMessageId = messageId
)

internal fun VoiceEngineState.invalidatePlayback(): VoiceEngineState = copy(
    playbackGeneration = playbackGeneration + 1,
    isSpeaking = false,
    activeMessageId = null
)

internal fun VoiceEngineState.markSpeakingIfCurrent(generation: Long): VoiceEngineState =
    if (playbackGeneration == generation) copy(isSpeaking = true) else this

internal fun VoiceEngineState.finishPlaybackIfCurrent(generation: Long): VoiceEngineState =
    if (playbackGeneration == generation) {
        copy(
            playbackGeneration = playbackGeneration + 1,
            isSpeaking = false,
            activeMessageId = null
        )
    } else {
        this
    }
