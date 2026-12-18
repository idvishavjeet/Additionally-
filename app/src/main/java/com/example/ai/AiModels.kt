package com.example.ai

import com.example.whatsapp.ApplicationType

enum class AiPersonality(
    val displayName: String,
    val promptGuidance: String
) {
    PROFESSIONAL("Professional", "Polite, clear, business-appropriate, and respectful."),
    FRIENDLY("Friendly", "Warm, approachable, cheerful, and natural."),
    CASUAL("Casual", "Relaxed, everyday conversational tone."),
    CONCISE("Concise", "Direct and minimal with zero fluff."),
    WARM("Warm", "Caring, empathetic, and reassuring."),
    FORMAL("Formal", "Respectful, structured, and courteous."),
    CUSTOM("Custom", "Follow the user's custom style instructions carefully.");

    companion object {
        fun fromRaw(raw: String?): AiPersonality =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: FRIENDLY
    }
}

enum class ReplyLength(
    val displayName: String,
    val maxSentenceGuidance: String
) {
    SHORT("Short", "Keep each bubble concise (under 20 words)."),
    MEDIUM("Medium", "1 to 2 natural, clear sentences."),
    DETAILED("Detailed", "2 to 3 helpful sentences without rambling.");

    companion object {
        fun fromRaw(raw: String?): ReplyLength =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SHORT
    }
}

enum class GeminiRouteMode {
    ADMIN_MANAGED,
    PERSONAL_API,
    PERSONAL_UNCONFIGURED
}

data class AiReplyRequest(
    val userId: String = "",
    val applicationType: ApplicationType,
    val senderDisplayName: String,
    val incomingMessage: String,
    val smartCondition: String = "",
    val personality: AiPersonality,
    val language: String,
    val replyLength: ReplyLength,
    val customInstructions: String = "",
    val conversationContext: List<String> = emptyList(),
    val preferredModelName: String = "gemini-4-hydrogen",
    val adminGeminiEnabled: Boolean = true
)

sealed interface AiReplyResult {
    data class Success(
        val replies: List<String>,
        val modelUsed: String,
        val providerLabel: String = "Firebase AI Logic"
    ) : AiReplyResult {
        val replyText: String get() = replies.joinToString("\n")
    }

    data class RejectedSafety(val reason: String) : AiReplyResult

    data class Error(
        val message: String,
        val isTimeout: Boolean = false,
        val isOffline: Boolean = false,
        val isAppCheckError: Boolean = false,
        val isQuotaExceeded: Boolean = false,
        val isConfigMissing: Boolean = false,
        val isRetryable: Boolean = true
    ) : AiReplyResult
}
