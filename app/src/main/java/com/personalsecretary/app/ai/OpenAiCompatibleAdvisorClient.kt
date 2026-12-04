package com.personalsecretary.app.ai

import com.personalsecretary.app.data.ChatRole
import com.personalsecretary.app.data.SecretaryProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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
import java.net.URI
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit

data class OpenAiHttpResult(
    val statusCode: Int,
    val body: String
)

internal fun normalizeOpenAiChatCompletionsUrl(rawBaseUrl: String): String {
    val clean = rawBaseUrl.trim().trimEnd('/')
    if (clean.isEmpty()) return OpenAiCompatibleAdvisorClient.DEFAULT_BASE_URL + "/chat/completions"
    val parsed = runCatching { URI(clean) }.getOrNull()
        ?: throw IllegalArgumentException("Invalid OpenAI-compatible API URL.")
    val scheme = parsed.scheme?.lowercase(Locale.US).orEmpty()
    val host = parsed.host?.lowercase(Locale.US).orEmpty()
    val isLocalLan = host == "localhost" || host == "127.0.0.1" ||
        host.startsWith("192.168.") || host.startsWith("10.") ||
        Regex("^172\\.(?:1[6-9]|2\\d|3[01])\\.").containsMatchIn(host)
    require(scheme == "https" || (scheme == "http" && isLocalLan)) {
        "API URL must use HTTPS (HTTP is only allowed for local LAN endpoints like Ollama/LM Studio)."
    }
    return if (clean.endsWith("/chat/completions", ignoreCase = true)) {
        clean
    } else {
        "$clean/chat/completions"
    }
}

internal fun formatOpenAiProviderDisplayName(baseUrl: String, modelName: String): String {
    val host = runCatching { URI(baseUrl.trim()).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
    val provider = when {
        host.contains("openrouter.ai") -> "OpenRouter"
        host.contains("openai.com") -> "OpenAI"
        host.contains("groq.com") -> "Groq"
        host.contains("deepseek.com") -> "DeepSeek"
        host.contains("192.168.") || host.contains("10.") || host == "localhost" || host == "127.0.0.1" -> "Local LAN"
        else -> "Cloud AI"
    }
    val modelShort = modelName.trim().substringAfterLast('/').ifBlank { OpenAiCompatibleAdvisorClient.DEFAULT_MODEL }.take(28)
    return "$modelShort ($provider)"
}

/**
 * Optional OpenAI-compatible Chat Completions advisor client supporting OpenAI, OpenRouter
 * (Claude/GPT/Gemini/DeepSeek), Groq, or a local LAN Ollama/LM Studio server.
 *
 * Uses the exact same local [AdvisorToolBox] tool-calling loop so all SQLite analytics and
 * executive actions run locally on-device.
 */
class OpenAiCompatibleAdvisorClient(
    private val httpExecutor: suspend (url: String, apiKey: String, bodyJson: String) -> OpenAiHttpResult = ::defaultHttpPost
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
        val cleanKey = profile.openAiApiKey.trim()
        try {
            val endpoint = normalizeOpenAiChatCompletionsUrl(profile.openAiBaseUrl)
            val isLocalLan = endpoint.startsWith("http://", ignoreCase = true)
            require(cleanKey.isNotEmpty() || isLocalLan) {
                "API key is required for ${profile.openAiBaseUrl.ifBlank { DEFAULT_BASE_URL }}."
            }
            val modelName = profile.openAiModelName.trim().ifBlank { DEFAULT_MODEL }
            val systemPrompt = buildSharedAdvisorSystemPrompt(profile, hasTools = true, today = today)

            val messages = mutableListOf<JsonObject>()
            messages += buildJsonObject {
                put("role", "system")
                put("content", systemPrompt)
            }
            recentTurns.takeLast(8).forEach { turn ->
                val clean = turn.text.trim().take(700)
                if (clean.isNotEmpty()) {
                    messages += buildJsonObject {
                        put("role", if (turn.role == ChatRole.USER) "user" else "assistant")
                        put("content", clean)
                    }
                }
            }

            val currentUserContent = buildString {
                if (compactContextHeader.isNotBlank()) {
                    appendLine("[Compact Live Context]")
                    appendLine(compactContextHeader.trim().take(1600))
                    appendLine()
                }
                append("Client question: ")
                append(userQuestion.trim().take(2400))
            }
            messages += buildJsonObject {
                put("role", "user")
                put("content", currentUserContent)
            }

            val openAiTools = toolBox.toOpenAiTools()
            var finalText = ""

            for (round in 1..MAX_TOOL_ROUNDS) {
                onStatusUpdate(
                    if (round == 1) "Consulting ${formatOpenAiProviderDisplayName(profile.openAiBaseUrl, modelName)}..."
                    else "Synthesizing exact answer..."
                )
                val payload = buildJsonObject {
                    put("model", modelName)
                    put("messages", JsonArray(messages))
                    put("tools", openAiTools)
                    put("tool_choice", "auto")
                    put("temperature", 0.15)
                    put("max_tokens", 1400)
                }

                val resp = httpExecutor(endpoint, cleanKey, payload.toString())
                if (resp.statusCode !in 200..299) {
                    throw IllegalStateException(formatHttpError(resp.statusCode, resp.body, cleanKey))
                }

                val root = json.parseToJsonElement(resp.body).jsonObject
                val choiceMsg = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                    ?: throw IllegalStateException("Provider returned no assistant message.")

                val toolCalls = choiceMsg["tool_calls"]?.jsonArray.orEmpty()
                if (toolCalls.isNotEmpty() && round < MAX_TOOL_ROUNDS) {
                    messages += choiceMsg
                    toolCalls.forEachIndexed { idx, callEl ->
                        val callObj = callEl.jsonObject
                        val callId = callObj["id"]?.jsonPrimitive?.content ?: "call_${round}_$idx"
                        val fnObj = callObj["function"]?.jsonObject
                        val fnName = fnObj?.get("name")?.jsonPrimitive?.content.orEmpty()
                        val fnArgs = fnObj?.get("arguments")?.jsonPrimitive?.content ?: "{}"
                        val resultJson = toolBox.executeTool(fnName, fnArgs)
                        messages += buildJsonObject {
                            put("role", "tool")
                            put("tool_call_id", callId)
                            put("name", fnName)
                            put("content", resultJson)
                        }
                    }
                    continue
                }

                finalText = choiceMsg["content"]?.let { contentEl ->
                    if (contentEl is JsonArray) {
                        contentEl.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }.joinToString("")
                    } else {
                        runCatching { contentEl.jsonPrimitive.content }.getOrDefault("")
                    }
                }.orEmpty().trim()
                break
            }

            if (finalText.isBlank()) {
                throw IllegalStateException("Provider finished without returning text.")
            }

            val toolsUsed = toolBox.executedCalls().map { it.toolName }.distinct()
            val label = formatOpenAiProviderDisplayName(profile.openAiBaseUrl, modelName)
            val toolBadge = if (toolsUsed.isNotEmpty()) " · ${toolsUsed.size} Tool${if (toolsUsed.size == 1) "" else "s"}" else ""
            Result.success(
                GenerationOutcome(
                    text = finalText,
                    tokensPerSec = null,
                    engineTag = "$label$toolBadge",
                    toolsUsed = toolsUsed
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val safeMsg = (t.localizedMessage ?: "OpenAI-compatible request failed")
                .replace(cleanKey.ifEmpty { "\u0000" }, "[redacted]")
            Result.failure(IllegalStateException(safeMsg, t))
        }
    }

    suspend fun testConnection(baseUrl: String, apiKey: String, modelName: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        try {
            val endpoint = normalizeOpenAiChatCompletionsUrl(baseUrl)
            val isLocalLan = endpoint.startsWith("http://", ignoreCase = true)
            require(cleanKey.isNotEmpty() || isLocalLan) { "Enter your API key first." }
            val cleanModel = modelName.trim().ifBlank { DEFAULT_MODEL }
            val payload = buildJsonObject {
                put("model", cleanModel)
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", "Reply with OK.")
                    })
                })
                put("max_tokens", 12)
                put("temperature", 0.0)
            }
            val resp = httpExecutor(endpoint, cleanKey, payload.toString())
            if (resp.statusCode !in 200..299) {
                throw IllegalStateException(formatHttpError(resp.statusCode, resp.body, cleanKey))
            }
            Result.success("Connected to ${formatOpenAiProviderDisplayName(baseUrl, cleanModel)} cleanly.")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val safeMsg = (t.localizedMessage ?: "Connection test failed")
                .replace(cleanKey.ifEmpty { "\u0000" }, "[redacted]")
            Result.failure(IllegalStateException(safeMsg, t))
        }
    }

    private fun formatHttpError(code: Int, rawBody: String, apiKey: String): String {
        val apiMessage = runCatching {
            json.parseToJsonElement(rawBody).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
        }.getOrNull()?.take(180)
        val cleanDetail = apiMessage?.replace(apiKey.ifEmpty { "\u0000" }, "[redacted]")
        return when (code) {
            401, 403 -> "Invalid or unauthorized API key ($code). Check your key in Secretary Setup."
            404 -> "Endpoint or model not found (404). Verify Base URL and Model ID."
            429 -> "API rate limit or quota reached (429). Wait a moment or switch Advisor Brain."
            else -> "API error ($code)${cleanDetail?.let { ": $it" }.orEmpty()}"
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://openrouter.ai/api/v1"
        const val DEFAULT_MODEL = "google/gemini-2.5-flash"

        val PROVIDER_PRESETS = listOf(
            Triple("OpenRouter", "https://openrouter.ai/api/v1", "google/gemini-2.5-flash"),
            Triple("OpenAI", "https://api.openai.com/v1", "gpt-4.1-mini"),
            Triple("Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile")
        )
        private const val MAX_TOOL_ROUNDS = 6

        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(45, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .build()
        }

        internal suspend fun defaultHttpPost(url: String, apiKey: String, bodyJson: String): OpenAiHttpResult =
            withContext(Dispatchers.IO) {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("Content-Type", "application/json")
                    .header("X-Title", "Personal Secretary Android")
                    .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                if (apiKey.isNotEmpty()) {
                    reqBuilder.header("Authorization", "Bearer $apiKey")
                }
                sharedClient.newCall(reqBuilder.build()).execute().use { resp ->
                    OpenAiHttpResult(
                        statusCode = resp.code,
                        body = resp.body?.string().orEmpty()
                    )
                }
            }
    }
}
