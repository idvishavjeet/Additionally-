package com.example.reply

import android.app.PendingIntent
import android.app.RemoteInput
import com.example.sender.SenderIdentity
import com.example.whatsapp.ApplicationType

data class ReplyTarget(
    val sourcePackage: String,
    val applicationType: ApplicationType,
    val notificationKey: String,
    val notificationIdentity: String,
    val senderIdentity: SenderIdentity,
    val conversationIdentity: String,
    val originalPendingIntent: PendingIntent?,
    val remoteInput: RemoteInput?,
    val replyActionIdentifier: String,
    val createdAt: Long,
    val expiresAt: Long,
    val valid: Boolean = true,
    val hasReplyActionTarget: Boolean = (originalPendingIntent != null && remoteInput != null),
    val freeFormInputAllowed: Boolean = (remoteInput?.allowFreeFormInput == true)
)

enum class ReplyAttemptStatus(val label: String) {
    SENT("SENT"),
    FAILED("FAILED"),
    PENDING("PENDING");

    companion object {
        fun fromRaw(raw: String?): ReplyAttemptStatus = when (raw?.trim()?.uppercase()) {
            "SENT", "REPLY_ACTION_ATTEMPTED" -> SENT
            "PENDING", "MANUAL_APPROVAL_REQUIRED", "AI_REPLY_GENERATED" -> PENDING
            "FAILED", "BLOCKED", "UNSUPPORTED_NOTIFICATION", "REPLY_ATTEMPT_FAILED" -> FAILED
            else -> FAILED
        }
    }
}

data class ReplyHistoryRecord(
    val id: Long = 0,
    val eventId: String = "",
    val applicationType: ApplicationType,
    val sourcePackage: String,
    val senderDisplayName: String,
    val senderPhoneNumber: String = "",
    val senderIdentifier: String,
    val incomingPreview: String,
    val aiResponsePreview: String,
    val bubbleCount: Int = 1,
    val conditionResult: String,
    val attemptStatus: ReplyAttemptStatus,
    val failureReason: String?,
    val processedAtMillis: Long,
    val isSimulation: Boolean = false
)
