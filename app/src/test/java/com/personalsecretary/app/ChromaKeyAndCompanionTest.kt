package com.personalsecretary.app

import com.personalsecretary.app.data.SecretaryProfile
import com.personalsecretary.app.data.SecretaryVideoSlot
import com.personalsecretary.app.media.ChromaKeyConfig
import com.personalsecretary.app.viewmodel.SecretaryUiState
import com.personalsecretary.app.voice.VoiceEngineState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChromaKeyAndCompanionTest {

    @Test
    fun chromaKeyMakesStudioAndFlowGreenTransparentWhileProtectingDarkHairSkinBlazerAndGold() {
        val cfg = ChromaKeyConfig.fromProfile(SecretaryProfile(chromaKeyHex = "#00B140"))

        // 1. Exact studio green #00B140 -> fully transparent
        val exactGreen = ChromaKeyConfig.evaluatePixel(0f, 177f / 255f, 64f / 255f, cfg)
        assertEquals(0f, exactGreen[3], 0.01f)

        // 2. Shadowed green screen (#12692D) -> fully transparent
        val shadowedGreen = ChromaKeyConfig.evaluatePixel(18f / 255f, 105f / 255f, 45f / 255f, cfg)
        assertEquals(0f, shadowedGreen[3], 0.01f)

        // 3. Bright #00FF00 green -> fully transparent
        val brightGreen = ChromaKeyConfig.evaluatePixel(0f, 1f, 0f, cfg)
        assertEquals(0f, brightGreen[3], 0.01f)

        // 4. Dark black hair -> 100% opaque (protected by green-dominance guard)
        val darkHair = ChromaKeyConfig.evaluatePixel(0.08f, 0.08f, 0.09f, cfg)
        assertEquals(1f, darkHair[3], 0.001f)

        // 5. Tailored obsidian/navy blazer -> 100% opaque
        val navyBlazer = ChromaKeyConfig.evaluatePixel(0.07f, 0.10f, 0.18f, cfg)
        assertEquals(1f, navyBlazer[3], 0.001f)

        // 6. Warm skin tone -> 100% opaque
        val skin = ChromaKeyConfig.evaluatePixel(0.80f, 0.60f, 0.48f, cfg)
        assertEquals(1f, skin[3], 0.001f)

        // 7. Champagne-gold silk / sequins -> 100% opaque
        val champagneGold = ChromaKeyConfig.evaluatePixel(0.86f, 0.76f, 0.56f, cfg)
        assertEquals(1f, champagneGold[3], 0.001f)

        // 8. Pure white highlight -> 100% opaque
        val white = ChromaKeyConfig.evaluatePixel(0.96f, 0.96f, 0.96f, cfg)
        assertEquals(1f, white[3], 0.001f)
    }

    @Test
    fun chromaKeyDespillSuppressesGreenHaloOnEdgePixelsAndRespectsDisabledFlag() {
        val cfg = ChromaKeyConfig.fromProfile(SecretaryProfile(chromaKeyDespill = 1.0f))

        // Anti-aliased edge pixel with green bounce spill (slightly more green than R/B)
        val edgePixel = ChromaKeyConfig.evaluatePixel(0.32f, 0.50f, 0.28f, cfg)
        assertTrue("Despill should pull green channel down toward R/B average", edgePixel[1] < 0.45f)

        // When green-screen cutout is disabled, pixel passes through completely untouched at alpha=1
        val disabledCfg = cfg.copy(enabled = false)
        val rawGreen = ChromaKeyConfig.evaluatePixel(0f, 177f / 255f, 64f / 255f, disabledCfg)
        assertEquals(1f, rawGreen[3], 0.0001f)
        assertEquals(177f / 255f, rawGreen[1], 0.0001f)
    }

    @Test
    fun parseHexRgbHandlesValidAndInvalidInputsAndSanitizesBounds() {
        val (r, g, b) = ChromaKeyConfig.parseHexRgb("#00FF00")
        assertEquals(0f, r, 0.001f)
        assertEquals(1f, g, 0.001f)
        assertEquals(0f, b, 0.001f)

        // Invalid hex falls back safely to Studio Green #00B140
        val (fr, fg, fb) = ChromaKeyConfig.parseHexRgb("not-a-color")
        assertEquals(0f, fr, 0.001f)
        assertEquals(177f / 255f, fg, 0.001f)
        assertEquals(64f / 255f, fb, 0.001f)

        val clamped = ChromaKeyConfig(sensitivity = 5f, smoothness = -1f, despill = 3f).sanitized
        assertEquals(0.55f, clamped.sensitivity, 0.001f)
        assertEquals(0.02f, clamped.smoothness, 0.001f)
        assertEquals(1f, clamped.despill, 0.001f)
    }

    @Test
    fun companionVideoSlotsIncludeAllSixMoodsAndPrioritizeVoiceThinkingTransientAndAlert() {
        assertEquals(6, SecretaryVideoSlot.entries.size)
        val allSlots = SecretaryVideoSlot.entries.associate { it.slotKey to "/tmp/${it.slotKey}.mp4" }

        // Transient greeting plays when idle
        val greetingState = SecretaryUiState(
            videoSlots = allSlots,
            transientVideoSlot = SecretaryVideoSlot.GREETING
        )
        assertEquals(SecretaryVideoSlot.GREETING, greetingState.activeVideoSlot)

        // Voice speaking overrides transient greeting/celebrating
        val speakingState = greetingState.copy(voiceState = VoiceEngineState(isSpeaking = true))
        assertEquals(SecretaryVideoSlot.SPEAKING, speakingState.activeVideoSlot)

        // Thinking overrides transient celebrating
        val thinkingState = SecretaryUiState(
            videoSlots = allSlots,
            transientVideoSlot = SecretaryVideoSlot.CELEBRATING,
            isThinkingChat = true
        )
        assertEquals(SecretaryVideoSlot.THINKING, thinkingState.activeVideoSlot)

        // Unassigned transient slot falls back safely to IDLE
        val missingTransient = SecretaryUiState(
            videoSlots = mapOf(SecretaryVideoSlot.IDLE.slotKey to "/tmp/idle.mp4"),
            transientVideoSlot = SecretaryVideoSlot.CELEBRATING
        )
        assertEquals(SecretaryVideoSlot.IDLE, missingTransient.activeVideoSlot)
    }
}
