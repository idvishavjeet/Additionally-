package com.example.ai

import android.content.Context
import android.util.Log
import com.example.firebase.AppCheckBackoffPolicy
import com.example.firebase.AppCheckManager
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

data class AiServiceHealthSnapshot(
    val firebaseAiStatus: String = "Unverified — Run Health Probe",
    val modelStatus: String = "Configured (${GeminiReplyEngine.MODEL_HYDROGEN})",
    val lastSuccessAtMillis: Long? = null,
    val lastProbeAtMillis: Long? = null,
    val lastProbeSucceeded: Boolean? = null,
    val lastErrorAtMillis: Long? = null,
    val lastModelUsed: String = GeminiReplyEngine.MODEL_HYDROGEN,
    val lastErrorMessage: String? = null,
    val consecutiveFailures: Int = 0,
    val authBlockedUntilMillis: Long = 0L
)

class GeminiReplyEngine(
    private val context: Context? = null,
    private val sensitiveDetector: SensitiveContentDetector = SensitiveContentDetector(),
    private val personalStore: PersonalGeminiCredentialStore? = null,
    private val onDiagnosticError: (suspend (category: String, message: String) -> Unit)? = null
) {

    private val _health = MutableStateFlow(AiServiceHealthSnapshot())
    val health: StateFlow<AiServiceHealthSnapshot> = _health.asStateFlow()

    private fun buildSystemInstructionText(): String =
        "You are Assist Auto, a natural WhatsApp auto-reply assistant supporting English, Hindi, and Hinglish. " +
            "Return ONLY valid JSON of the form {\"replies\": [\"message 1\"]} or {\"replies\": [\"message 1\", \"message 2\"]}. " +
            "STRICT REPLY COUNT RULES:\n" +
            "- Return 1 reply by default for greetings, yes/no questions, simple status questions, or short availability inquiries.\n" +
            "- Return 2 short replies ONLY when the incoming question genuinely has two parts or requires two distinct conversational bubbles.\n" +
            "- NEVER return 3 or more items, NEVER offer alternative answers, NEVER split a short one-line answer unnecessarily, and NEVER repeat the same sentence.\n" +
            "- If a Saved Smart Condition / Current Situation is provided, reflect it naturally and truthfully in the reply. " +
            "Never invent locations, activities, times, prices, OTPs, passwords, or promises."

    private fun buildSystemInstruction(): Content = content {
        text(buildSystemInstructionText())
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel {
        val firebaseApp = runCatching { FirebaseApp.getInstance() }.getOrNull()
        val aiInstance = if (firebaseApp != null) Firebase.ai(app = firebaseApp) else Firebase.ai
        return aiInstance.generativeModel(
            modelName = modelName,
            systemInstruction = buildSystemInstruction(),
            generationConfig = generationConfig {
                maxOutputTokens = 4096
                responseMimeType = "application/json"
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )
    }

    private val primaryHydrogenModel by lazy {
        createModel(modelName = MODEL_HYDROGEN, level = ThinkingLevel.LOW)
    }

    private val flashModel by lazy {
        createModel(modelName = MODEL_FLASH, level = ThinkingLevel.LOW)
    }

    private val fallbackFlashLiteModel by lazy {
        createModel(modelName = MODEL_FLASH_LITE, level = ThinkingLevel.MINIMAL)
    }

    suspend fun runDiagnosticProbe(
        userId: String,
        preferredModelName: String,
        adminGeminiEnabled: Boolean
    ): AiReplyResult {
        val result = generateReply(
            AiReplyRequest(
                userId = userId,
                applicationType = com.example.whatsapp.ApplicationType.WHATSAPP_BUSINESS,
                senderDisplayName = "Diagnostic Probe",
                incomingMessage = "Hello, please reply briefly to confirm service connectivity.",
                personality = AiPersonality.CONCISE,
                language = "English",
                replyLength = ReplyLength.SHORT,
                preferredModelName = preferredModelName,
                adminGeminiEnabled = adminGeminiEnabled
            )
        )
        val now = System.currentTimeMillis()
        _health.value = _health.value.copy(
            lastProbeAtMillis = now,
            lastProbeSucceeded = result is AiReplyResult.Success
        )
        return result
    }

    suspend fun generateReply(request: AiReplyRequest): AiReplyResult {
        val safetyCheck = sensitiveDetector.evaluateIncomingMessage(request.incomingMessage)
        if (safetyCheck.isSensitive) {
            return AiReplyResult.RejectedSafety(
                safetyCheck.reason ?: "Sensitive message blocked from auto-reply."
            )
        }

        val prompt = buildPrompt(request)

        // Exact API priority routing:
        // IF Admin Gemini = ON -> use centrally managed Firebase AI Logic.
        // IF Admin Gemini = OFF -> NEVER fall back to admin API; use user's own encrypted key if ready.
        if (!request.adminGeminiEnabled) {
            return generateWithPersonalApi(request, prompt)
        }

        val primaryName = resolveModelName(request.preferredModelName)

        if (context != null) {
            val preflight = AppCheckManager.verifyTokenForAiRequest(context)
            if (preflight.tokenValid != true) {
                val msg = preflight.lastError
                    ?: "Firebase App Check attestation is invalid. Verify debug token or Play Integrity."
                val blockedStatus = when {
                    preflight.isRateLimited -> "Cooldown (Too Many Attempts)"
                    else -> "Blocked by App Check"
                }
                _health.value = _health.value.copy(
                    firebaseAiStatus = blockedStatus,
                    modelStatus = "Auth Blocked ($primaryName)",
                    lastErrorAtMillis = System.currentTimeMillis(),
                    lastErrorMessage = msg,
                    consecutiveFailures = _health.value.consecutiveFailures + 1,
                    authBlockedUntilMillis = preflight.cooldownUntilMillis
                )
                Log.w(TAG, "Blocked Gemini call during App Check preflight: $msg")
                recordFailure("APP_CHECK", msg, blockedStatus, "Auth Blocked ($primaryName)")
                return AiReplyResult.Error(
                    message = msg,
                    isAppCheckError = true,
                    isQuotaExceeded = preflight.isRateLimited,
                    isRetryable = false
                )
            }
        }

        val primary = modelForName(primaryName)

        return try {
            val (rawText, modelUsed) = executeWithAppCheckRecovery(
                primary = primary,
                primaryName = primaryName,
                prompt = prompt
            )

            finalizeParsedReplies(
                rawText = rawText,
                modelUsed = modelUsed,
                providerLabel = "Admin Managed Gemini"
            )
        } catch (e: TimeoutCancellationException) {
            val msg = "AI service timed out. Please retry."
            Log.e(TAG, "Gemini reply generation timed out after fallback", e)
            recordFailure("GEMINI_AI", msg, "Timed Out", "Timeout ($primaryName)")
            AiReplyResult.Error(msg, isTimeout = true, isRetryable = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val classified = classifyAiException(e)
            val category = if (classified.isAppCheckError) "APP_CHECK" else "GEMINI_AI"
            val aiStatus = when {
                classified.isAppCheckError && AppCheckBackoffPolicy.isTooManyAttemptsError(e.message) ->
                    "Cooldown (Too Many Attempts)"
                classified.isAppCheckError -> "Blocked by App Check"
                classified.isQuotaExceeded -> "Quota Exceeded"
                classified.isOffline -> "Offline"
                else -> "Error"
            }
            val modStatus = if (classified.isAppCheckError) {
                "Auth Blocked ($primaryName)"
            } else {
                "Failed ($primaryName)"
            }
            Log.e(TAG, "Gemini reply generation failed [$category]: ${classified.message}")
            recordFailure(category, classified.message, aiStatus, modStatus)
            classified
        }
    }

    private suspend fun generateWithPersonalApi(
        request: AiReplyRequest,
        prompt: String
    ): AiReplyResult {
        val store = personalStore
        val cfg = if (store != null && request.userId.isNotBlank()) {
            store.loadConfig(request.userId)
        } else {
            PersonalGeminiConfig()
        }

        if (!cfg.enabled || cfg.apiKey.isBlank()) {
            val msg = "Configure Your Gemini API to Continue AI Auto-Reply."
            recordFailure("PERSONAL_AI", msg, "Personal API Not Configured", "Missing Personal Key")
            return AiReplyResult.Error(
                message = msg,
                isConfigMissing = true,
                isRetryable = false
            )
        }

        return when (
            val restResult = PersonalGeminiRestClient.generateSmartContent(
                apiKey = cfg.apiKey,
                modelName = cfg.modelName,
                endpoint = cfg.endpoint,
                systemInstruction = buildSystemInstructionText(),
                prompt = prompt
            )
        ) {
            is PersonalGeminiRestClient.RestCallResult.Success -> {
                finalizeParsedReplies(
                    rawText = restResult.text,
                    modelUsed = cfg.modelName,
                    providerLabel = "Personal Gemini API"
                )
            }
            is PersonalGeminiRestClient.RestCallResult.Failure -> {
                recordFailure("PERSONAL_AI", restResult.message, "Personal API Error", "Failed (${cfg.modelName})")
                AiReplyResult.Error(
                    message = restResult.message,
                    isTimeout = restResult.isTimeout,
                    isOffline = restResult.isOffline,
                    isQuotaExceeded = restResult.isQuota,
                    isRetryable = !restResult.isAuthError
                )
            }
        }
    }

    private suspend fun finalizeParsedReplies(
        rawText: String,
        modelUsed: String,
        providerLabel: String
    ): AiReplyResult {
        val bubbles = parseSmartReplyBubbles(rawText)
        if (bubbles.isEmpty()) {
            val msg = "AI service returned an empty reply."
            recordFailure("GEMINI_AI", msg, "Empty Response", "Failed ($modelUsed)")
            return AiReplyResult.Error(msg, isRetryable = true)
        }
        val allSafe = bubbles.all { sensitiveDetector.validateGeneratedReply(it) }
        if (!allSafe) {
            return AiReplyResult.RejectedSafety("Generated response failed safety validation.")
        }

        _health.value = _health.value.copy(
            firebaseAiStatus = if (providerLabel.startsWith("Personal")) {
                "Personal API Operational"
            } else {
                "Authenticated & Operational"
            },
            modelStatus = "$modelUsed Ready",
            lastSuccessAtMillis = System.currentTimeMillis(),
            lastModelUsed = modelUsed,
            lastErrorMessage = null,
            consecutiveFailures = 0,
            authBlockedUntilMillis = 0L
        )
        return AiReplyResult.Success(
            replies = bubbles,
            modelUsed = modelUsed,
            providerLabel = providerLabel
        )
    }

    private suspend fun executeWithAppCheckRecovery(
        primary: GenerativeModel,
        primaryName: String,
        prompt: String
    ): Pair<String, String> {
        return try {
            runWithFallback(
                primary = primary,
                primaryName = primaryName,
                fallback = fallbackFlashLiteModel,
                fallbackName = MODEL_FLASH_LITE
            ) { model -> collectStreamText(model, prompt) }
        } catch (e: Exception) {
            if (!isAppCheckFailure(e)) throw e
            val diag = AppCheckManager.diagnostics.value
            val now = System.currentTimeMillis()
            if (AppCheckBackoffPolicy.isTooManyAttemptsError(e.message) || diag.cooldownUntilMillis > now) {
                throw e
            }
            Log.w(TAG, "Gemini call hit App Check error; attempting single controlled token refresh.")
            val snapshot = AppCheckManager.verifyOrRefreshToken(context = context, forceRefresh = true)
            if (snapshot.tokenValid != true) {
                throw e
            }
            runWithFallback(
                primary = primary,
                primaryName = primaryName,
                fallback = fallbackFlashLiteModel,
                fallbackName = MODEL_FLASH_LITE
            ) { model -> collectStreamText(model, prompt) }
        }
    }

    private suspend fun collectStreamText(model: GenerativeModel, prompt: String): String {
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
            }
        }
        return buffer.toString().trim()
    }

    private fun resolveModelName(requested: String): String = when (requested.trim()) {
        MODEL_FLASH -> MODEL_FLASH
        MODEL_FLASH_LITE -> MODEL_FLASH_LITE
        else -> MODEL_HYDROGEN
    }

    private fun modelForName(name: String): GenerativeModel = when (name) {
        MODEL_FLASH -> flashModel
        MODEL_FLASH_LITE -> fallbackFlashLiteModel
        else -> primaryHydrogenModel
    }

    private suspend fun recordFailure(
        category: String,
        message: String,
        aiStatus: String = "Error",
        modelStatus: String? = null
    ) {
        _health.value = _health.value.copy(
            firebaseAiStatus = aiStatus,
            modelStatus = modelStatus ?: _health.value.modelStatus,
            lastErrorAtMillis = System.currentTimeMillis(),
            lastErrorMessage = message,
            consecutiveFailures = _health.value.consecutiveFailures + 1
        )
        runCatching { onDiagnosticError?.invoke(category, message) }
    }

    internal fun buildPrompt(request: AiReplyRequest): String = buildString {
        appendLine("Source App: ${request.applicationType.displayName}")
        appendLine("Sender Name: ${request.senderDisplayName}")
        if (request.smartCondition.isNotBlank()) {
            appendLine("Saved Smart Condition / Current Situation: \"${request.smartCondition.trim()}\"")
            appendLine("Situation Rule: Base your answer naturally on this saved situation without inventing locations, activities, or times.")
        } else {
            appendLine("Saved Smart Condition: (None saved — reply naturally based on incoming message and conversation context.)")
        }
        appendLine("Personality: ${request.personality.displayName} - ${request.personality.promptGuidance}")
        appendLine("Target Language Preference: ${request.language} (If incoming message is clearly in Hindi, Hinglish, or English, reply naturally in matching Hindi/Hinglish/English.)")
        appendLine("Length Guideline: ${request.replyLength.maxSentenceGuidance}")
        if (request.customInstructions.isNotBlank()) {
            appendLine("User Custom Instructions: ${request.customInstructions}")
        }
        if (request.conversationContext.isNotEmpty()) {
            appendLine("Recent Context:")
            request.conversationContext.forEach { appendLine("- $it") }
        }
        appendLine("Incoming Message: \"${request.incomingMessage}\"")
        appendLine("Respond ONLY with JSON {\"replies\": [\"...\"]} with 1 reply (or maximum 2 short replies ONLY if genuinely needed for two separate questions/points):")
    }

    private suspend fun runWithFallback(
        primary: GenerativeModel,
        primaryName: String,
        fallback: GenerativeModel,
        fallbackName: String,
        block: suspend (GenerativeModel) -> String
    ): Pair<String, String> {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) } to primaryName
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (primaryName == fallbackName) throw e
            Log.w(TAG, "Primary model $primaryName timed out; failing over to $fallbackName", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (primaryName == fallbackName || !isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model $primaryName hit transient error; failing over to $fallbackName", e)
        }

        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) } to fallbackName
    }

    internal fun classifyAiException(e: Exception): AiReplyResult.Error = classifyException(e)

    private fun isAppCheckFailure(e: Exception): Boolean = isAppCheckException(e)

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if (isAppCheckFailure(e) || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private object BuildConfigFlagHelper {
        fun isDebug(): Boolean = runCatching { com.example.BuildConfig.DEBUG }.getOrDefault(false)
    }

    companion object {
        const val TAG = "GeminiReplyEngine"
        const val MAX_OUTGOING_REPLIES = 2
        const val MODEL_HYDROGEN = "gemini-4-hydrogen"
        const val MODEL_FLASH = "gemini-3.8-flash"
        const val MODEL_FLASH_LITE = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )

        /**
         * Parses Gemini JSON `{"replies": [...]}` (or plain-text fallback) and strictly
         * guarantees between 0 (if unusable) and MAX_OUTGOING_REPLIES (2) distinct bubbles.
         */
        fun parseSmartReplyBubbles(rawText: String): List<String> {
            val cleaned = rawText
                .trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            if (cleaned.isEmpty()) return emptyList()

            val extracted = ArrayList<String>()

            // 1. Try org.json object {"replies": [...]}
            val objParsed = runCatching {
                val obj = JSONObject(cleaned)
                val arr = obj.optJSONArray("replies") ?: obj.optJSONArray("messages")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.optString(i).trim()
                        if (item.isNotEmpty()) extracted.add(item)
                    }
                } else {
                    val single = obj.optString("reply").trim().ifEmpty { obj.optString("text").trim() }
                    if (single.isNotEmpty()) extracted.add(single)
                }
            }

            // 2. Try top-level JSON array ["...", "..."] if nothing extracted yet
            if (extracted.isEmpty() || objParsed.isFailure) {
                runCatching {
                    if (cleaned.startsWith("[")) {
                        val arr = JSONArray(cleaned)
                        for (i in 0 until arr.length()) {
                            val item = arr.optString(i).trim()
                            if (item.isNotEmpty()) extracted.add(item)
                        }
                    }
                }
            }

            // 3. Pure-Kotlin JSON extractor (handles android.jar test stubs & partial JSON wrappers)
            if (extracted.isEmpty() && (cleaned.startsWith("{") || cleaned.startsWith("["))) {
                extracted.addAll(extractJsonReplyStrings(cleaned))
            }

            // 4. Fallback plain text (kept as a single bubble — never splits short answers unnecessarily)
            if (extracted.isEmpty() && !cleaned.startsWith("{") && !cleaned.startsWith("[")) {
                extracted.add(cleaned.trim('"').trim())
            }

            val deduped = LinkedHashSet<String>()
            for (bubble in extracted) {
                val norm = bubble.replace(Regex("\\s+"), " ").trim().take(500)
                if (norm.isNotEmpty()) {
                    deduped.add(norm)
                }
                if (deduped.size >= MAX_OUTGOING_REPLIES) break
            }
            return deduped.toList()
        }

        private fun extractJsonReplyStrings(json: String): List<String> {
            val arrayStart = json.indexOf('[')
            val arrayEnd = json.lastIndexOf(']')
            val slice = if (arrayStart >= 0 && arrayEnd > arrayStart) {
                json.substring(arrayStart + 1, arrayEnd)
            } else {
                // Single object field fallback: "reply": "..." or "text": "..."
                val colonIdx = json.indexOf(':')
                if (colonIdx >= 0) json.substring(colonIdx + 1) else return emptyList()
            }
            val results = ArrayList<String>()
            var i = 0
            while (i < slice.length) {
                if (slice[i] == '"') {
                    i++
                    val sb = StringBuilder()
                    var escaped = false
                    while (i < slice.length) {
                        val ch = slice[i]
                        if (escaped) {
                            when (ch) {
                                'n' -> sb.append(' ')
                                'r' -> Unit
                                't' -> sb.append(' ')
                                '\\', '"', '/' -> sb.append(ch)
                                else -> sb.append(ch)
                            }
                            escaped = false
                        } else if (ch == '\\') {
                            escaped = true
                        } else if (ch == '"') {
                            break
                        } else {
                            sb.append(ch)
                        }
                        i++
                    }
                    val item = sb.toString().trim()
                    if (item.isNotEmpty()) results.add(item)
                }
                i++
            }
            return results
        }

        fun isAppCheckException(e: Exception): Boolean {
            val msg = (e.message ?: e.localizedMessage).orEmpty().lowercase()
            return msg.contains("app check") ||
                msg.contains("appcheck") ||
                msg.contains("attestation") ||
                (msg.contains("403") && (msg.contains("token") || msg.contains("firebase")))
        }

        fun classifyException(e: Exception): AiReplyResult.Error {
            val raw = e.localizedMessage ?: e.message ?: e.javaClass.simpleName
            val lower = raw.lowercase()
            val appCheck = isAppCheckException(e)
            val offline = lower.contains("network") ||
                lower.contains("unable to resolve host") ||
                lower.contains("failed to connect") ||
                lower.contains("no address associated")
            val timeout = e is RequestTimeoutException ||
                lower.contains("timeout") ||
                lower.contains("deadline exceeded")
            val quota = e is QuotaExceededException ||
                lower.contains("quota") ||
                lower.contains("resource_exhausted") ||
                lower.contains("resource exhausted") ||
                lower.contains("429") ||
                lower.contains("rate limit")

            val userMessage = when {
                appCheck -> "Firebase App Check token is invalid or rejected. Please verify/refresh App Check or ensure debug token attestation."
                offline -> "Network error while contacting Gemini AI. Check internet connection and retry."
                timeout -> "Gemini AI request timed out. Tap retry to attempt again."
                quota -> "Gemini AI quota or rate limit reached. Please wait a moment before retrying."
                lower.contains("api key") || lower.contains("unauthenticated") || lower.contains("401") ->
                    "AI backend authentication failed. Verify Firebase AI Logic configuration."
                else -> raw.take(220).ifBlank { "AI service temporarily unavailable." }
            }
            return AiReplyResult.Error(
                message = userMessage,
                isTimeout = timeout,
                isOffline = offline,
                isAppCheckError = appCheck,
                isQuotaExceeded = quota,
                isRetryable = !appCheck || BuildConfigFlagHelper.isDebug()
            )
        }
    }
}
