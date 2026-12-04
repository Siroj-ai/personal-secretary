package com.personalsecretary.app.ai

import com.personalsecretary.app.data.ChatRole
import com.personalsecretary.app.data.SecretaryProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate
import java.util.concurrent.TimeUnit

data class GeminiHttpResult(
    val statusCode: Int,
    val body: String
)

internal fun sanitizeGeminiModelId(raw: String): String {
    val clean = raw.trim().removePrefix("models/")
    return if (clean.matches(Regex("^[A-Za-z0-9._-]{3,80}$"))) clean else GeminiCloudAdvisorClient.DEFAULT_MODEL
}

internal fun formatGeminiModelDisplayName(modelId: String): String = when (sanitizeGeminiModelId(modelId)) {
    "gemini-2.5-flash" -> "Gemini 2.5 Flash"
    "gemini-2.5-pro" -> "Gemini 2.5 Pro"
    "gemini-2.5-flash-lite" -> "Gemini 2.5 Flash-Lite"
    else -> sanitizeGeminiModelId(modelId)
}

/**
 * Optional BYOK (Bring Your Own Key) Cloud Advisor powered by the Gemini REST API.
 *
 * Executes all data tools locally on-device through [AdvisorToolBox] so the raw full SQLite
 * database never leaves the device — only the specific structured tool results needed to answer
 * the user's question are exchanged during the function-calling loop.
 */
class GeminiCloudAdvisorClient(
    private val httpExecutor: suspend (url: String, apiKey: String, bodyJson: String) -> GeminiHttpResult = ::defaultHttpPost
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun generateConsultation(
        profile: SecretaryProfile,
        compactContextHeader: String,
        recentTurns: List<AdvisorTurnHistoryItem>,
        userQuestion: String,
        toolBox: AdvisorToolBox,
        today: LocalDate = LocalDate.now(),
        onStatusUpdate: (String) -> Unit = {}
    ): Result<GenerationOutcome> = withContext(Dispatchers.IO) {
        try {
            val apiKey = profile.geminiApiKey.trim()
            require(apiKey.isNotEmpty()) { "Gemini API key is not configured." }
            val modelId = sanitizeGeminiModelId(profile.geminiModelName)
            val endpoint = "$API_BASE_URL/$modelId:generateContent"

            val systemPrompt = buildSharedAdvisorSystemPrompt(profile, hasTools = true, today = today)
            val conversationContents = mutableListOf<JsonObject>()

            recentTurns.takeLast(8).forEach { turn ->
                val clean = turn.text.trim().take(700)
                if (clean.isNotEmpty()) {
                    conversationContents += buildJsonObject {
                        put("role", if (turn.role == ChatRole.USER) "user" else "model")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", clean) })
                        })
                    }
                }
            }

            val currentUserMessage = buildString {
                if (compactContextHeader.isNotBlank()) {
                    appendLine("[Compact Live Context]")
                    appendLine(compactContextHeader.trim().take(1600))
                    appendLine()
                }
                append("Client question: ")
                append(userQuestion.trim().take(2400))
            }
            conversationContents += buildJsonObject {
                put("role", "user")
                put("parts", buildJsonArray {
                    add(buildJsonObject { put("text", currentUserMessage) })
                })
            }

            val toolDeclarations = toolBox.toGeminiFunctionDeclarations()
            var finalText = ""

            for (round in 1..MAX_TOOL_ROUNDS) {
                onStatusUpdate(if (round == 1) "Consulting ${formatGeminiModelDisplayName(modelId)}..." else "Synthesizing exact answer...")
                val payload = buildJsonObject {
                    put("system_instruction", buildJsonObject {
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", systemPrompt) })
                        })
                    })
                    put("contents", JsonArray(conversationContents))
                    put("tools", buildJsonArray {
                        add(buildJsonObject {
                            put("functionDeclarations", toolDeclarations)
                        })
                    })
                    put("toolConfig", buildJsonObject {
                        put("functionCallingConfig", buildJsonObject {
                            put("mode", "AUTO")
                        })
                    })
                    put("generationConfig", buildJsonObject {
                        put("temperature", 0.15)
                        put("maxOutputTokens", 1400)
                    })
                }

                val resp = httpExecutor(endpoint, apiKey, payload.toString())
                if (resp.statusCode !in 200..299) {
                    throw IllegalStateException(formatHttpError(resp.statusCode, resp.body, apiKey))
                }

                val root = json.parseToJsonElement(resp.body).jsonObject
                val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?: throw IllegalStateException("Gemini returned no candidate response.")
                val modelContent = candidate["content"]?.jsonObject
                    ?: throw IllegalStateException("Gemini returned an empty content block.")
                val parts = modelContent["parts"]?.jsonArray ?: JsonArray(emptyList())

                val functionCalls = parts.mapNotNull { part ->
                    part.jsonObject["functionCall"]?.jsonObject
                }

                if (functionCalls.isNotEmpty() && round < MAX_TOOL_ROUNDS) {
                    // Preserve original model parts verbatim (including any thoughtSignature metadata).
                    conversationContents += buildJsonObject {
                        put("role", "model")
                        put("parts", parts)
                    }

                    val responseParts = buildJsonArray {
                        functionCalls.forEach { call ->
                            val fnName = call["name"]?.jsonPrimitive?.content.orEmpty()
                            val fnArgs = call["args"]?.toString() ?: "{}"
                            val rawToolResult = toolBox.executeTool(fnName, fnArgs)
                            val parsedResult: JsonElement = runCatching {
                                json.parseToJsonElement(rawToolResult)
                            }.getOrElse {
                                buildJsonObject { put("result", rawToolResult) }
                            }
                            val responseObject = if (parsedResult is JsonObject) {
                                parsedResult
                            } else {
                                buildJsonObject { put("result", parsedResult) }
                            }
                            add(buildJsonObject {
                                put("functionResponse", buildJsonObject {
                                    put("name", fnName)
                                    put("response", responseObject)
                                })
                            })
                        }
                    }

                    conversationContents += buildJsonObject {
                        put("role", "user")
                        put("parts", responseParts)
                    }
                    continue
                }

                finalText = parts.mapNotNull { partEl ->
                    val obj = partEl.jsonObject
                    val isThought = obj["thought"]?.jsonPrimitive?.booleanOrNull == true
                    if (isThought) null else obj["text"]?.jsonPrimitive?.content
                }.joinToString("").trim()
                break
            }

            if (finalText.isBlank()) {
                throw IllegalStateException("Gemini finished without returning text.")
            }

            val toolsUsed = toolBox.executedCalls().map { it.toolName }.distinct()
            val suffix = if (toolsUsed.isNotEmpty()) "Cloud · ${toolsUsed.size} Tool${if (toolsUsed.size == 1) "" else "s"}" else "Cloud"
            Result.success(
                GenerationOutcome(
                    text = finalText,
                    tokensPerSec = null,
                    engineTag = "${formatGeminiModelDisplayName(modelId)} ($suffix)",
                    toolsUsed = toolsUsed
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val safeMsg = (t.localizedMessage ?: "Gemini API request failed")
                .replace(profile.geminiApiKey.trim().ifEmpty { "\u0000" }, "[redacted]")
            Result.failure(IllegalStateException(safeMsg, t))
        }
    }

    suspend fun testConnection(apiKey: String, modelName: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotEmpty()) { "Enter your Gemini API key first." }
            val modelId = sanitizeGeminiModelId(modelName)
            val endpoint = "$API_BASE_URL/$modelId:generateContent"
            val payload = buildJsonObject {
                put("contents", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            add(buildJsonObject { put("text", "Reply with OK.") })
                        })
                    })
                })
                put("generationConfig", buildJsonObject {
                    put("maxOutputTokens", 12)
                    put("temperature", 0.0)
                })
            }
            val resp = httpExecutor(endpoint, cleanKey, payload.toString())
            if (resp.statusCode !in 200..299) {
                throw IllegalStateException(formatHttpError(resp.statusCode, resp.body, cleanKey))
            }
            Result.success("Connected to ${formatGeminiModelDisplayName(modelId)} cleanly.")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val safeMsg = (t.localizedMessage ?: "Connection test failed")
                .replace(apiKey.trim().ifEmpty { "\u0000" }, "[redacted]")
            Result.failure(IllegalStateException(safeMsg, t))
        }
    }

    private fun formatHttpError(code: Int, rawBody: String, apiKey: String): String {
        val apiMessage = runCatching {
            json.parseToJsonElement(rawBody).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
        }.getOrNull()?.take(180)
        val cleanDetail = apiMessage?.replace(apiKey.ifEmpty { "\u0000" }, "[redacted]")
        return when (code) {
            400 -> "Gemini request error (400)${cleanDetail?.let { ": $it" }.orEmpty()}"
            401, 403 -> "Invalid or unauthorized Gemini API key ($code). Check your key in Secretary Setup."
            404 -> "Selected Gemini model was not found (404). Try gemini-2.5-flash."
            429 -> "Gemini API rate limit reached (429). Wait a moment or switch to Offline LiteRT-LM."
            else -> "Gemini API error ($code)${cleanDetail?.let { ": $it" }.orEmpty()}"
        }
    }

    companion object {
        const val API_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        val PRESET_MODELS = listOf(
            "gemini-2.5-flash" to "Gemini 2.5 Flash (Fast · Free Tier)",
            "gemini-2.5-pro" to "Gemini 2.5 Pro (Deep Reasoning)",
            "gemini-2.5-flash-lite" to "Gemini 2.5 Flash-Lite (Ultra-Fast)"
        )
        private const val MAX_TOOL_ROUNDS = 6

        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()
        }

        internal suspend fun defaultHttpPost(url: String, apiKey: String, bodyJson: String): GeminiHttpResult =
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url(url)
                    .header("x-goog-api-key", apiKey)
                    .header("Content-Type", "application/json")
                    .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                sharedClient.newCall(request).execute().use { resp ->
                    GeminiHttpResult(
                        statusCode = resp.code,
                        body = resp.body?.string().orEmpty()
                    )
                }
            }
    }
}
