package com.personalsecretary.app.ai

import com.personalsecretary.app.data.SecretaryProfile

enum class ResolvedAdvisorBrain {
    GEMINI_CLOUD,
    OPENAI_COMPATIBLE,
    LOCAL_LITERT,
    DETERMINISTIC
}

object AdvisorBrainModes {
    const val AUTO = "AUTO"
    const val GEMINI_CLOUD = "GEMINI_CLOUD"
    const val OPENAI_COMPATIBLE = "OPENAI_COMPATIBLE"
    const val LOCAL_LITERT = "LOCAL_LITERT"

    val ALL = listOf(
        AUTO to "Auto (Cloud -> Local)",
        GEMINI_CLOUD to "Gemini Cloud",
        OPENAI_COMPATIBLE to "OpenAI / OpenRouter",
        LOCAL_LITERT to "Offline LiteRT-LM"
    )
}

internal fun isOpenAiProviderConfigured(profile: SecretaryProfile): Boolean {
    val cleanUrl = profile.openAiBaseUrl.trim()
    val isLocalLan = cleanUrl.startsWith("http://192.168.", ignoreCase = true) ||
        cleanUrl.startsWith("http://10.", ignoreCase = true) ||
        cleanUrl.startsWith("http://localhost", ignoreCase = true) ||
        cleanUrl.startsWith("http://127.0.0.1", ignoreCase = true)
    return profile.openAiApiKey.trim().isNotEmpty() || isLocalLan
}

internal fun resolveAdvisorBrain(
    profile: SecretaryProfile,
    localEngineReady: Boolean
): ResolvedAdvisorBrain {
    val hasGeminiKey = profile.geminiApiKey.trim().isNotEmpty()
    val hasOpenAi = isOpenAiProviderConfigured(profile)
    return when (profile.advisorBrainMode.uppercase()) {
        AdvisorBrainModes.LOCAL_LITERT -> {
            if (localEngineReady) ResolvedAdvisorBrain.LOCAL_LITERT else ResolvedAdvisorBrain.DETERMINISTIC
        }
        AdvisorBrainModes.GEMINI_CLOUD -> {
            when {
                hasGeminiKey -> ResolvedAdvisorBrain.GEMINI_CLOUD
                hasOpenAi -> ResolvedAdvisorBrain.OPENAI_COMPATIBLE
                localEngineReady -> ResolvedAdvisorBrain.LOCAL_LITERT
                else -> ResolvedAdvisorBrain.DETERMINISTIC
            }
        }
        AdvisorBrainModes.OPENAI_COMPATIBLE -> {
            when {
                hasOpenAi -> ResolvedAdvisorBrain.OPENAI_COMPATIBLE
                hasGeminiKey -> ResolvedAdvisorBrain.GEMINI_CLOUD
                localEngineReady -> ResolvedAdvisorBrain.LOCAL_LITERT
                else -> ResolvedAdvisorBrain.DETERMINISTIC
            }
        }
        else -> { // AUTO: Gemini Cloud -> OpenAI/OpenRouter -> Offline LiteRT-LM -> Deterministic
            when {
                hasGeminiKey -> ResolvedAdvisorBrain.GEMINI_CLOUD
                hasOpenAi -> ResolvedAdvisorBrain.OPENAI_COMPATIBLE
                localEngineReady -> ResolvedAdvisorBrain.LOCAL_LITERT
                else -> ResolvedAdvisorBrain.DETERMINISTIC
            }
        }
    }
}

internal fun activeAdvisorStatusLabel(
    profile: SecretaryProfile,
    engineState: GemmaEngineState
): String {
    if (engineState.isLoading) return engineState.activeBackendLabel
    return when (resolveAdvisorBrain(profile, engineState.isReady)) {
        ResolvedAdvisorBrain.GEMINI_CLOUD -> "${formatGeminiModelDisplayName(profile.geminiModelName)} (Cloud · Assistant)"
        ResolvedAdvisorBrain.OPENAI_COMPATIBLE -> "${formatOpenAiProviderDisplayName(profile.openAiBaseUrl, profile.openAiModelName)} · Assistant"
        ResolvedAdvisorBrain.LOCAL_LITERT -> engineState.activeBackendLabel
        ResolvedAdvisorBrain.DETERMINISTIC -> "Deterministic Consultant"
    }
}
