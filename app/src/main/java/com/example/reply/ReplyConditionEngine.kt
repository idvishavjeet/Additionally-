package com.example.reply

import com.example.ai.SensitiveContentDetector
import com.example.sender.SenderIdentity
import com.example.whatsapp.ApplicationType

data class AppAutomationPolicy(
    val applicationType: ApplicationType,
    val installed: Boolean = true,
    val autoReplyEnabled: Boolean,
    val autoReplyMessage: String = "",
    val useGeminiAi: Boolean = false,
    val groupReplyEnabled: Boolean = false
)

data class GlobalAutomationPolicy(
    val geminiEnabled: Boolean = true,
    val globalAutomationEnabled: Boolean = true,
    val messengerFeatureEnabled: Boolean = true,
    val businessFeatureEnabled: Boolean = true,
    val emergencyPause: Boolean = false,
    val maintenanceMode: Boolean = false,
    val dailyQuotaPerUser: Int = 500,
    val monthlyQuotaPerUser: Int = 10000
)

data class ConditionCheckInput(
    val sourcePackage: String,
    val applicationType: ApplicationType?,
    val masterAutoReplyEnabled: Boolean,
    val aiConsentAccepted: Boolean = true,
    val hasPersonalGeminiConfig: Boolean = false,
    val userSuspended: Boolean = false,
    val dailyRequestsUsed: Int = 0,
    val monthlyRequestsUsed: Int = 0,
    val notificationPermissionGranted: Boolean,
    val isNetworkAvailable: Boolean,
    val appPolicy: AppAutomationPolicy?,
    val globalPolicy: GlobalAutomationPolicy = GlobalAutomationPolicy(),
    val senderIdentity: SenderIdentity,
    val messageText: String,
    val isDuplicate: Boolean = false,
    val replyTarget: ReplyTarget?,
    val nowMillis: Long = System.currentTimeMillis()
)

sealed interface ConditionEvaluationResult {
    data object EligibleFixedReply : ConditionEvaluationResult
    data object EligibleAiReply : ConditionEvaluationResult
    data class Denied(
        val reason: String,
        val isUnsupportedAction: Boolean = false,
        val isProcessingError: Boolean = false,
        val isPendingRetry: Boolean = false
    ) : ConditionEvaluationResult
}

/**
 * Simplified, zero-delay condition engine for instant auto-reply:
 * - No cooldown timers
 * - No sender allowlist / manual sender authorization required
 * - No quiet-hour schedules
 * - Duplicate notification protection & exact target binding remain strictly enforced
 */
class ReplyConditionEngine(
    private val sensitiveDetector: SensitiveContentDetector = SensitiveContentDetector(),
    private val targetValidator: ReplyTargetValidator = ReplyTargetValidator()
) {

    fun evaluate(input: ConditionCheckInput): ConditionEvaluationResult {
        val appType = input.applicationType
            ?: return ConditionEvaluationResult.Denied("Unsupported source package: ${input.sourcePackage}")

        if (input.globalPolicy.maintenanceMode || input.globalPolicy.emergencyPause) {
            return ConditionEvaluationResult.Denied("Automation paused by service maintenance or emergency policy.")
        }
        if (!input.globalPolicy.globalAutomationEnabled) {
            return ConditionEvaluationResult.Denied("Global automation is currently unavailable.")
        }
        if (appType == ApplicationType.WHATSAPP_MESSENGER && !input.globalPolicy.messengerFeatureEnabled) {
            return ConditionEvaluationResult.Denied("WhatsApp Messenger automation is currently disabled by policy.")
        }
        if (appType == ApplicationType.WHATSAPP_BUSINESS && !input.globalPolicy.businessFeatureEnabled) {
            return ConditionEvaluationResult.Denied("WhatsApp Business automation is currently disabled by policy.")
        }
        if (input.userSuspended) {
            return ConditionEvaluationResult.Denied("Account automation access is suspended.")
        }
        if (!input.notificationPermissionGranted) {
            return ConditionEvaluationResult.Denied("Notification access permission is not active.")
        }
        if (!input.masterAutoReplyEnabled) {
            return ConditionEvaluationResult.Denied("Master Auto Reply is paused.")
        }

        val appPolicy = input.appPolicy
            ?: return ConditionEvaluationResult.Denied("Application configuration missing.")
        if (!appPolicy.installed) {
            return ConditionEvaluationResult.Denied("${appType.displayName} is not installed.")
        }
        if (!appPolicy.autoReplyEnabled) {
            return ConditionEvaluationResult.Denied("Auto Reply is disabled for ${appType.displayName}.")
        }
        if (input.messageText.isBlank()) {
            return ConditionEvaluationResult.Denied("Notification contains no usable message text.")
        }
        if (input.isDuplicate) {
            return ConditionEvaluationResult.Denied("Duplicate notification ignored.")
        }
        if (input.senderIdentity.groupConversation && !appPolicy.groupReplyEnabled) {
            return ConditionEvaluationResult.Denied("Group auto-reply is disabled for ${appType.displayName}.")
        }

        val targetValidation = targetValidator.validateForPreparation(
            target = input.replyTarget,
            expectedSender = input.senderIdentity,
            nowMillis = input.nowMillis
        )
        if (targetValidation is TargetValidationResult.Rejected) {
            return ConditionEvaluationResult.Denied(
                reason = targetValidation.reason,
                isUnsupportedAction = targetValidation.unsupportedAction,
                isProcessingError = true
            )
        }

        // Fast path: fixed message reply executes immediately with ZERO Gemini / network wait
        if (!appPolicy.useGeminiAi) {
            if (appPolicy.autoReplyMessage.isBlank()) {
                return ConditionEvaluationResult.Denied(
                    reason = "No saved auto-reply message configured for ${appType.displayName}.",
                    isProcessingError = true
                )
            }
            return ConditionEvaluationResult.EligibleFixedReply
        }

        // Gemini AI dynamic reply path checks
        if (!input.aiConsentAccepted) {
            return ConditionEvaluationResult.Denied(
                reason = "AI processing consent is required for Gemini AI replies.",
                isPendingRetry = true
            )
        }
        // Admin Gemini OFF -> Personal Gemini API MUST be configured (never fall back silently to Admin Gemini)
        if (!input.globalPolicy.geminiEnabled && !input.hasPersonalGeminiConfig) {
            return ConditionEvaluationResult.Denied(
                reason = "Configure Your Gemini API to Continue AI Auto-Reply.",
                isProcessingError = true
            )
        }
        if (input.globalPolicy.geminiEnabled &&
            (input.dailyRequestsUsed >= input.globalPolicy.dailyQuotaPerUser ||
                input.monthlyRequestsUsed >= input.globalPolicy.monthlyQuotaPerUser)
        ) {
            return ConditionEvaluationResult.Denied(
                reason = "AI request quota reached.",
                isProcessingError = true
            )
        }

        val sensitivity = sensitiveDetector.evaluateIncomingMessage(input.messageText)
        if (sensitivity.isSensitive) {
            return ConditionEvaluationResult.Denied(
                reason = sensitivity.reason ?: "Sensitive content (OTP/PIN) skipped by AI safety guard.",
                isProcessingError = false
            )
        }

        if (!input.isNetworkAvailable) {
            return ConditionEvaluationResult.Denied(
                reason = "Internet unavailable; Gemini AI reply cannot run offline.",
                isProcessingError = true
            )
        }

        return ConditionEvaluationResult.EligibleAiReply
    }
}
