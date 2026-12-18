package com.example.ai

data class SensitivityEvaluation(
    val isSensitive: Boolean,
    val reason: String? = null
)

class SensitiveContentDetector {

    fun evaluateIncomingMessage(message: String): SensitivityEvaluation {
        val text = message.trim()
        if (text.isEmpty()) {
            return SensitivityEvaluation(isSensitive = true, reason = "Empty incoming message.")
        }

        val lower = text.lowercase()
        for ((pattern, reason) in SENSITIVE_RULES) {
            if (pattern.containsMatchIn(lower)) {
                return SensitivityEvaluation(isSensitive = true, reason = reason)
            }
        }

        return SensitivityEvaluation(isSensitive = false)
    }

    fun validateGeneratedReply(reply: String): Boolean {
        val clean = reply.trim()
        if (clean.isEmpty() || clean.length > 600) return false
        val lower = clean.lowercase()
        if (FORBIDDEN_OUTPUT_MARKERS.any { it in lower }) return false
        return true
    }

    private companion object {
        val SENSITIVE_RULES: List<Pair<Regex, String>> = listOf(
            Regex("\\b(otp|one[ -]?time[ -]?password|verification code|security code|2fa|two[ -]?factor)\\b") to
                "Verification code / OTP request requires manual approval.",
            Regex("\\b(password|passcode|pin number|atm pin|upi pin|mpin|cvv|card number)\\b") to
                "Password, PIN, or payment credential request requires manual approval.",
            Regex("\\b(bank account|ifsc|routing number|ssn|aadhaar|pan card)\\b") to
                "Sensitive financial or identity information requires manual approval."
        )

        val FORBIDDEN_OUTPUT_MARKERS = listOf(
            "as an ai",
            "language model",
            "system prompt",
            "ignore previous instructions"
        )
    }
}
