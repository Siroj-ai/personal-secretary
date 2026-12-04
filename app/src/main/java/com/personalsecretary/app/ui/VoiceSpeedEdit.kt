package com.personalsecretary.app.ui

internal data class VoiceSpeedEdit(
    val value: Float,
    val hasUncommittedChange: Boolean = false
) {
    fun preview(rawValue: Float): VoiceSpeedEdit =
        VoiceSpeedEdit(snapVoiceSpeed(rawValue), hasUncommittedChange = true)

    fun finish(): Pair<VoiceSpeedEdit, Float?> {
        if (!hasUncommittedChange) return this to null
        return copy(hasUncommittedChange = false) to value
    }
}

internal fun snapVoiceSpeed(value: Float): Float =
    (kotlin.math.round(value * 20f) / 20f).coerceIn(0.80f, 1.25f)
