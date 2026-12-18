package com.example.reply

import com.example.sender.SenderIdentity
import com.example.whatsapp.WhatsAppPackageRegistry

sealed interface TargetValidationResult {
    data object Valid : TargetValidationResult
    data class Rejected(val reason: String, val unsupportedAction: Boolean = false) : TargetValidationResult
}

class ReplyTargetValidator {

    fun validateForPreparation(
        target: ReplyTarget?,
        expectedSender: SenderIdentity,
        nowMillis: Long = System.currentTimeMillis()
    ): TargetValidationResult {
        return validateCommon(target, expectedSender, nowMillis)
    }

    fun validateForSubmission(
        target: ReplyTarget?,
        expectedSender: SenderIdentity,
        isNotificationStillActive: (String) -> Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): TargetValidationResult {
        val common = validateCommon(target, expectedSender, nowMillis)
        if (common is TargetValidationResult.Rejected) return common

        val nonNullTarget = target!!
        if (!isNotificationStillActive(nonNullTarget.notificationKey)) {
            return TargetValidationResult.Rejected(
                reason = "Original notification was removed or dismissed before reply submission."
            )
        }
        return TargetValidationResult.Valid
    }

    private fun validateCommon(
        target: ReplyTarget?,
        expectedSender: SenderIdentity,
        nowMillis: Long
    ): TargetValidationResult {
        if (target == null) {
            return TargetValidationResult.Rejected(
                reason = "Notification does not provide a compatible RemoteInput reply action.",
                unsupportedAction = true
            )
        }
        if (!target.valid) {
            return TargetValidationResult.Rejected("Reply target has been invalidated.")
        }
        if (!WhatsAppPackageRegistry.isSupportedPackage(target.sourcePackage)) {
            return TargetValidationResult.Rejected("Unsupported source package: ${target.sourcePackage}")
        }
        if (!target.hasReplyActionTarget) {
            return TargetValidationResult.Rejected(
                reason = "Original notification PendingIntent or RemoteInput is unavailable.",
                unsupportedAction = true
            )
        }
        if (!target.freeFormInputAllowed) {
            return TargetValidationResult.Rejected(
                reason = "Notification RemoteInput does not allow free-form text.",
                unsupportedAction = true
            )
        }
        if (nowMillis > target.expiresAt) {
            return TargetValidationResult.Rejected("Reply target expired before submission.")
        }
        // Strict package, notificationKey, and sender isolation
        if (target.sourcePackage != expectedSender.sourcePackage ||
            target.applicationType != expectedSender.applicationType
        ) {
            return TargetValidationResult.Rejected(
                "Cross-application reply target mismatch blocked (${target.sourcePackage} vs ${expectedSender.sourcePackage})."
            )
        }
        if (target.notificationKey != expectedSender.notificationKey) {
            return TargetValidationResult.Rejected(
                "Cross-notification reply target mismatch blocked."
            )
        }
        if (target.senderIdentity.availableSenderIdentifier != expectedSender.availableSenderIdentifier) {
            return TargetValidationResult.Rejected(
                "Cross-sender reply target mismatch blocked."
            )
        }
        return TargetValidationResult.Valid
    }
}
