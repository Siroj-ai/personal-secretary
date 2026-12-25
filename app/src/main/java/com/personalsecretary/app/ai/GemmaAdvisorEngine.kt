package com.personalsecretary.app.ai

import android.content.Context
import com.google.ai.edge.litertlm.ActivationDataType
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.Role
import com.google.ai.edge.litertlm.SamplerConfig
import com.personalsecretary.app.data.ChatRole
import com.personalsecretary.app.data.ExecutiveAnalyticsEngine
import com.personalsecretary.app.data.SecretaryProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class GemmaEngineState(
    val isLoading: Boolean = false,
    val isReady: Boolean = false,
    val activeBackendLabel: String = "Deterministic Consultant",
    val loadedModelName: String? = null,
    val lastError: String? = null
)

data class GenerationOutcome(
    val text: String,
    val tokensPerSec: Float?,
    val engineTag: String,
    val toolsUsed: List<String> = emptyList()
)

data class AdvisorTurnHistoryItem(
    val role: ChatRole,
    val text: String
)

internal fun formatLiteRtModelDisplayName(fileName: String): String {
    val stem = fileName.substringBeforeLast('.').trim()
    if (stem.isEmpty()) return "LiteRT-LM"
    val lower = stem.lowercase()
    return when {
        lower.contains("gemma-4-e4b") || lower.contains("gemma_4_e4b") -> "Gemma 4 E4B"
        lower.contains("gemma-4-e2b") || lower.contains("gemma_4_e2b") -> "Gemma 4 E2B"
        lower.contains("gemma-3") || lower.contains("gemma_3") -> "Gemma 3"
        lower.contains("qwen4") -> "Qwen 4"
        lower.contains("qwen3") -> "Qwen 3"
        lower.contains("qwen2.5") || lower.contains("qwen2_5") -> "Qwen 2.5"
        else -> stem.replace('_', ' ').replace('-', ' ').take(28).trim()
    }
}

internal fun buildSharedAdvisorSystemPrompt(
    profile: SecretaryProfile,
    hasTools: Boolean,
    today: LocalDate = LocalDate.now()
): String {
    val todayIso = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
    val toolGuidance = if (hasTools) {
        """
        Live Local Data & Action Tools (HIGHEST PRIORITY):
        - You are a real Digital Companion & chief-of-staff with direct local tools over ${profile.userName}'s synced Day Book ledger, SQLite database, SSF loan planner, Work Projects & Google Docs/Sheets (`get_work_projects`, `search_work_documents`, `upsert_work_project`), Schedule/Reminders, Health/Steps, Email Inbox, WhatsApp Chats (`search_whatsapp_chats`), Digital Habits & Chrome/YouTube Browsing (`get_digital_habits`), OnePlus Music beta listening & music preferences (`get_music_preferences`, `control_oneplus_music`), Chief-of-Staff Autopilot suggestions & weekly patterns (`get_chief_of_staff_brief`), and Nepal IPO/NEPSE radar.
        - ANALYTICS & COACHING: Use `query_ledger_totals` or `search_transactions` for standard totals, counts, exclusions, and lookups. Use `get_work_projects` / `search_work_documents` / `search_whatsapp_chats` / `get_digital_habits` to connect work progress, profits/margins, communication, and scrolling/browsing habits for practical personal and work life coaching. Use `run_sql_query` (strict read-only SELECT) for ANY custom analytics across local tables. Never guess arithmetic or claim data is missing before checking with tools.
        - REAL ACTIONS: When the client asks you to DO something — schedule a reminder (`create_task_reminder`), mark a task done (`complete_task`), log an expense/income (`log_expense_or_income`), update steps (`log_manual_steps`), sync Google Sheets (`sync_day_book_now`), or remember a rule/preference (`remember_preference_or_note`) — execute the tool directly and confirm clearly what you did.
        - EXCLUSIONS: When the client says "excluding X", "except X", or "without X", filter X out cleanly (`exclude_keywords` or SQL `WHERE ... NOT LIKE ...`, and `include_ssf=false` if excluding SSF) and do NOT discuss the excluded topic.
        - Copy exact currency totals, counts, and dates verbatim from tool results. Never invent, round arbitrarily, or alter numbers returned by tools.
        """.trimIndent()
    } else {
        """
        Grounding:
        - Ground your answer strictly in the provided EXECUTIVE CLIENT DOSSIER and VERIFIED FIGURES. Never invent transactions, balances, vitals, emails, calendar events, IPOs, or stock prices.
        """.trimIndent()
    }
    val standingMemory = profile.customDossierNotes.trim().takeIf { it.isNotEmpty() }?.let {
        "\n        Client Standing Memory & Preferences (ALWAYS HONOR):\n        $it\n"
    }.orEmpty()

    return """
        You are ${profile.secretaryName}, ${profile.userName}'s private executive secretary and chief-of-staff covering personal finances (${profile.currencySymbol}), work projects/margins & Google Docs/Sheets, schedule/tasks, email & WhatsApp context, physical & watch health, digital scrolling/browsing habits, and Nepal IPO/NEPSE screening.
        Today's date is $todayIso.$standingMemory

        $toolGuidance

        Response Style & Precision:
        - Answer the client's EXACT question first and directly.
        - If the client asks for a direct figure, total, list, or says "only" / "just show...", return ONLY the exact requested figure(s) and minimal scope/filter confirmation (date range, entry count, exclusions). Do NOT pad factual lookups with generic spending lectures, unrelated email alerts, or canned "Next Actions".
        - Only include executive trade-offs and 2–3 concrete Next Actions when the client asks for advice, analysis, a review, a plan, or a briefing.
        - Respect corrections in follow-up messages ("no, just...", "excluding...") immediately without repeating the previous wrong framing.
        - Stay composed, sharp, and practical — never preachy, and never claim a figure is "detailed above" unless it is actually present in your response or tool results.
        - Safety boundary: You provide executive organization and data-driven coaching, not medical diagnosis or licensed SEBON/legal/financial advice.
    """.trimIndent()
}

class GemmaAdvisorEngine(private val context: Context) {

    private val mutex = Mutex()
    private var engine: Engine? = null
    private var loadedPath: String? = null

    private val _state = MutableStateFlow(GemmaEngineState())
    val state: StateFlow<GemmaEngineState> = _state.asStateFlow()

    suspend fun loadModel(modelPath: String, preferGpu: Boolean): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val file = File(modelPath)
                require(file.exists() && file.canRead() && file.length() > 1024L * 1024L) {
                    "Model file not found or unreadable at: $modelPath"
                }

                // Close any previously loaded engine cleanly
                closeEngineInternal()

                val modelDisplayName = formatLiteRtModelDisplayName(file.name)
                _state.value = GemmaEngineState(
                    isLoading = true,
                    isReady = false,
                    activeBackendLabel = "Loading $modelDisplayName...",
                    loadedModelName = file.name
                )

                val cacheDir = File(context.cacheDir, "litertlm_cache").apply { mkdirs() }
                var activeBackend = if (preferGpu) "GPU" else "CPU"
                var initializedEngine: Engine? = null

                if (preferGpu) {
                    // Use default GPU activation precision for full Adreno 830 throughput (~12 tok/s);
                    // exact arithmetic is handled by AdvisorToolBox rather than GPU free-form math.
                    initializedEngine = runCatching {
                        createAndInitEngine(file.absolutePath, Backend.GPU(), cacheDir.absolutePath, 8192, null)
                    }.getOrNull() ?: runCatching {
                        createAndInitEngine(file.absolutePath, Backend.GPU(), cacheDir.absolutePath, 4096, null)
                    }.getOrNull()
                }

                if (initializedEngine == null) {
                    activeBackend = "CPU"
                    initializedEngine = runCatching {
                        createAndInitEngine(file.absolutePath, Backend.CPU(), cacheDir.absolutePath, 8192, null)
                    }.getOrNull() ?: createAndInitEngine(file.absolutePath, Backend.CPU(), cacheDir.absolutePath, 4096, null)
                }

                engine = initializedEngine
                loadedPath = file.absolutePath

                val label = "$modelDisplayName ($activeBackend · Tools)"
                _state.value = GemmaEngineState(
                    isLoading = false,
                    isReady = true,
                    activeBackendLabel = label,
                    loadedModelName = file.name,
                    lastError = null
                )
                label
            }.onFailure { err ->
                closeEngineInternal()
                _state.value = GemmaEngineState(
                    isLoading = false,
                    isReady = false,
                    activeBackendLabel = "Deterministic Consultant",
                    loadedModelName = null,
                    lastError = err.localizedMessage ?: "Failed to initialize LiteRT-LM engine"
                )
            }
        }
    }

    private fun createAndInitEngine(
        modelAbsolutePath: String,
        backend: Backend,
        cacheDirPath: String,
        maxTokens: Int,
        activationDataType: ActivationDataType?
    ): Engine {
        val config = if (activationDataType != null) {
            EngineConfig(
                modelPath = modelAbsolutePath,
                backend = backend,
                maxNumTokens = maxTokens,
                cacheDir = cacheDirPath,
                activationDataType = activationDataType
            )
        } else {
            EngineConfig(
                modelPath = modelAbsolutePath,
                backend = backend,
                maxNumTokens = maxTokens,
                cacheDir = cacheDirPath
            )
        }
        val newEngine = Engine(config)
        try {
            newEngine.initialize()
            return newEngine
        } catch (t: Throwable) {
            runCatching { newEngine.close() }
            throw t
        }
    }

    suspend fun generateConsultation(
        profile: SecretaryProfile,
        dossierContext: String,
        recentHistorySummary: String,
        userPrompt: String,
        recentTurns: List<AdvisorTurnHistoryItem> = emptyList(),
        toolBox: AdvisorToolBox? = null,
        today: LocalDate = LocalDate.now(),
        onTokenChunk: (accumulatedText: String) -> Unit
    ): Result<GenerationOutcome> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val activeEngine = engine
                check(activeEngine != null && activeEngine.isInitialized()) {
                    "LiteRT-LM engine is not loaded."
                }

                val liteRtTools = toolBox?.toLiteRtTools().orEmpty()
                val hasTools = liteRtTools.isNotEmpty()
                val systemPrompt = buildSharedAdvisorSystemPrompt(profile, hasTools = hasTools, today = today)

                // Keep compact executive snapshot in prompt; when tools are available, leave ample KV room
                // for tool declarations, multi-turn history, and tool execution outputs.
                val dossierCap = if (hasTools) 3200 else 5200
                val trimmedDossier = DossierContextBudget.fit(dossierContext, maxChars = dossierCap)
                val initialMessages = recentTurns.takeLast(6).mapNotNull { turn ->
                    val clean = turn.text.trim().take(360)
                    if (clean.isEmpty()) null else {
                        if (turn.role == ChatRole.USER) Message.user(clean) else Message.model(clean)
                    }
                }

                val fullTurnPrompt = buildString {
                    appendLine(trimmedDossier)
                    if (initialMessages.isEmpty() && recentHistorySummary.isNotBlank()) {
                        appendLine()
                        appendLine("=== RECENT CONSULTATION ===")
                        appendLine(recentHistorySummary.trim().takeLast(700))
                    }
                    appendLine()
                    appendLine("=== CLIENT REQUEST ===")
                    appendLine(userPrompt.take(2200))
                }

                val sampler = SamplerConfig(
                    topK = 24,
                    topP = 0.85,
                    temperature = 0.22
                )

                val sb = StringBuilder()
                val startNanos = System.nanoTime()
                var chunkCount = 0

                val primaryConfig = ConversationConfig(
                    systemInstruction = Contents.of(systemPrompt),
                    initialMessages = initialMessages,
                    tools = liteRtTools,
                    samplerConfig = sampler,
                    automaticToolCalling = hasTools
                )

                class DegenerateOutputException(message: String) : IllegalStateException(message)

                suspend fun runConversation(config: ConversationConfig) {
                    withTimeout(60_000L) {
                        activeEngine.createConversation(config).use { conversation ->
                            conversation.sendMessageAsync(fullTurnPrompt).collect { message ->
                                if (message.role == Role.MODEL) {
                                    val textPart = message.contents.contents
                                        .filterIsInstance<Content.Text>()
                                        .joinToString("") { it.text }
                                    if (textPart.isNotEmpty()) {
                                        sb.append(textPart)
                                        chunkCount++
                                        val current = sb.toString()
                                        val refCorpus = if (toolBox != null) {
                                            "$trimmedDossier\n${toolBox.executedReferenceCorpus()}"
                                        } else {
                                            trimmedDossier
                                        }
                                        if (ExecutiveAnalyticsEngine.isDegenerateLlmOutput(current, refCorpus)) {
                                            throw DegenerateOutputException(
                                                "Local model entered a repetition loop; switching to verified summary."
                                            )
                                        }
                                        onTokenChunk(current)
                                    }
                                }
                            }
                        }
                    }
                }

                try {
                    runConversation(primaryConfig)
                } catch (ce: CancellationException) {
                    if (ce !is TimeoutCancellationException) throw ce
                    throw ce
                } catch (degen: DegenerateOutputException) {
                    throw degen
                } catch (toolErr: Throwable) {
                    if (!hasTools) throw toolErr
                    // Graceful fallback if a sideloaded .litertlm checkpoint lacks tool-calling chat template support.
                    sb.clear()
                    chunkCount = 0
                    val fallbackConfig = ConversationConfig(
                        systemInstruction = Contents.of(buildSharedAdvisorSystemPrompt(profile, hasTools = false, today = today)),
                        initialMessages = initialMessages,
                        samplerConfig = sampler
                    )
                    runConversation(fallbackConfig)
                }

                val elapsedSec = ((System.nanoTime() - startNanos) / 1_000_000_000.0).coerceAtLeast(0.05)
                val approxWords = sb.toString().trim().split(Regex("\\s+")).count { it.isNotEmpty() }
                val estTokens = maxOf(chunkCount, (approxWords * 1.3).toInt())
                val tokPerSec = (estTokens / elapsedSec).toFloat()

                GenerationOutcome(
                    text = sb.toString().trim().ifEmpty { "No response generated. Please try rephrasing." },
                    tokensPerSec = tokPerSec,
                    engineTag = _state.value.activeBackendLabel,
                    toolsUsed = toolBox?.executedCalls()?.map { it.toolName }?.distinct().orEmpty()
                )
            }.onFailure { err ->
                if (err is CancellationException && err !is TimeoutCancellationException) throw err
            }
        }
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeEngineInternal()
            _state.value = GemmaEngineState(
                isLoading = false,
                isReady = false,
                activeBackendLabel = "Deterministic Consultant",
                loadedModelName = null,
                lastError = null
            )
        }
    }

    private fun closeEngineInternal() {
        val current = engine
        engine = null
        loadedPath = null
        if (current != null) {
            runCatching { current.close() }
        }
    }
}
