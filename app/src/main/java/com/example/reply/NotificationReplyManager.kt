package com.example.reply

import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.example.sender.SenderIdentity

sealed interface ReplySubmissionResult {
    data object Sent : ReplySubmissionResult
    data class Rejected(val reason: String, val isBlocked: Boolean) : ReplySubmissionResult
}

class NotificationReplyManager(
    private val context: Context,
    private val validator: ReplyTargetValidator = ReplyTargetValidator()
) {
    fun submitReply(
        target: ReplyTarget,
        expectedSender: SenderIdentity,
        replyText: String,
        isNotificationStillActive: (String) -> Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): ReplySubmissionResult {
        val cleanReply = replyText.trim()
        if (cleanReply.isEmpty()) {
            return ReplySubmissionResult.Rejected("Reply text cannot be empty.", isBlocked = false)
        }

        val validation = validator.validateForSubmission(
            target = target,
            expectedSender = expectedSender,
            isNotificationStillActive = isNotificationStillActive,
            nowMillis = nowMillis
        )

        if (validation is TargetValidationResult.Rejected) {
            return ReplySubmissionResult.Rejected(
                reason = validation.reason,
                isBlocked = validation.unsupportedAction || validation.reason.contains("mismatch", ignoreCase = true)
            )
        }

        val pendingIntent = target.originalPendingIntent
            ?: return ReplySubmissionResult.Rejected("Original PendingIntent missing.", isBlocked = true)
        val remoteInput = target.remoteInput
            ?: return ReplySubmissionResult.Rejected("Original RemoteInput missing.", isBlocked = true)

        return try {
            val fillInIntent = Intent()
            val resultsBundle = Bundle().apply {
                putCharSequence(remoteInput.resultKey, cleanReply)
            }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), fillInIntent, resultsBundle)
            pendingIntent.send(context, 0, fillInIntent)
            ReplySubmissionResult.Sent
        } catch (e: Exception) {
            Log.e(TAG, "Failed submitting RemoteInput reply action for key=${target.notificationKey}", e)
            ReplySubmissionResult.Rejected(
                reason = e.localizedMessage ?: "PendingIntent delivery failed.",
                isBlocked = false
            )
        }
    }

    private companion object {
        const val TAG = "NotificationReplyMgr"
    }
}
