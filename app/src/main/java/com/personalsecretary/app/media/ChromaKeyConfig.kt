package com.personalsecretary.app.media

import com.personalsecretary.app.data.SecretaryProfile
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Immutable real-time GPU chroma-key configuration for green-screen Digital Companion videos.
 *
 * Uses BT.601 YCbCr chromaticity distance combined with green-dominance protection so dark hair,
 * obsidian blazers, skin tones, and champagne-gold highlights stay 100% opaque while studio green
 * backgrounds key cleanly to premultiplied alpha with green spill suppression.
 */
data class ChromaKeyConfig(
    val enabled: Boolean = true,
    val keyR: Float = 0.0f,
    val keyG: Float = 177f / 255f,
    val keyB: Float = 64f / 255f,
    val sensitivity: Float = 0.28f,
    val smoothness: Float = 0.14f,
    val despill: Float = 0.85f
) {
    val sanitized: ChromaKeyConfig
        get() = copy(
            keyR = keyR.coerceIn(0f, 1f),
            keyG = keyG.coerceIn(0f, 1f),
            keyB = keyB.coerceIn(0f, 1f),
            sensitivity = sensitivity.coerceIn(0.10f, 0.55f),
            smoothness = smoothness.coerceIn(0.02f, 0.30f),
            despill = despill.coerceIn(0f, 1f)
        )

    companion object {
        data class ChromaKeyPreset(val label: String, val hex: String)

        val PRESETS = listOf(
            ChromaKeyPreset("Studio Green", "#00B140"),
            ChromaKeyPreset("Flow Natural", "#1F9D45"),
            ChromaKeyPreset("Bright Green", "#00FF00")
        )

        fun fromProfile(profile: SecretaryProfile): ChromaKeyConfig {
            val (r, g, b) = parseHexRgb(profile.chromaKeyHex)
            return ChromaKeyConfig(
                enabled = profile.companionGreenScreenEnabled,
                keyR = r,
                keyG = g,
                keyB = b,
                sensitivity = profile.chromaKeySensitivity,
                smoothness = profile.chromaKeySmoothness,
                despill = profile.chromaKeyDespill
            ).sanitized
        }

        fun parseHexRgb(hex: String): Triple<Float, Float, Float> {
            val clean = hex.trim().removePrefix("#")
            if (clean.length != 6) return Triple(0f, 177f / 255f, 64f / 255f)
            val r = clean.substring(0, 2).toIntOrNull(16)
            val g = clean.substring(2, 4).toIntOrNull(16)
            val b = clean.substring(4, 6).toIntOrNull(16)
            if (r == null || g == null || b == null) {
                return Triple(0f, 177f / 255f, 64f / 255f)
            }
            return Triple(r / 255f, g / 255f, b / 255f)
        }

        /**
         * Pure-Kotlin reference implementation mirroring the GLSL fragment shader for unit testing.
         * Returns RGBA (un-premultiplied RGB after despill, plus computed alpha in [0f, 1f]).
         */
        fun evaluatePixel(
            r: Float,
            g: Float,
            b: Float,
            config: ChromaKeyConfig
        ): FloatArray {
            val cfg = config.sanitized
            if (!cfg.enabled) return floatArrayOf(r, g, b, 1f)

            val cb = -0.168736f * r - 0.331264f * g + 0.500000f * b
            val cr = 0.500000f * r - 0.418688f * g - 0.081312f * b
            val keyCb = -0.168736f * cfg.keyR - 0.331264f * cfg.keyG + 0.500000f * cfg.keyB
            val keyCr = 0.500000f * cfg.keyR - 0.418688f * cfg.keyG - 0.081312f * cfg.keyB

            val chromaDist = hypot((cb - keyCb).toDouble(), (cr - keyCr).toDouble()).toFloat()
            val alphaChroma = smoothstep(cfg.sensitivity, cfg.sensitivity + cfg.smoothness, chromaDist)

            val greenExcess = g - max(r, b)
            val alphaGreenProtect = 1f - smoothstep(0.03f, 0.14f, greenExcess)
            val alpha = max(alphaChroma, alphaGreenProtect).coerceIn(0f, 1f)

            var outG = g
            if (cfg.despill > 0f && greenExcess > 0f) {
                val rbAvg = 0.5f * (r + b)
                val edgeWeight = 1f - smoothstep(cfg.sensitivity, cfg.sensitivity + cfg.smoothness * 2.5f, chromaDist) * 0.55f
                val mixAmt = (cfg.despill * edgeWeight * (greenExcess * 3.2f)).coerceIn(0f, 1f)
                val targetG = min(g, rbAvg + 0.04f)
                outG = g + (targetG - g) * mixAmt
            }

            return floatArrayOf(r, outG, b, alpha)
        }

        private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            if (edge1 <= edge0) return if (x < edge0) 0f else 1f
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
