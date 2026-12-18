package com.example.notification

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.example.reply.ReplyTarget
import com.example.sender.SenderIdentity
import com.example.sender.SenderIdentityResolver
import com.example.whatsapp.ApplicationType
import com.example.whatsapp.WhatsAppPackageRegistry

data class ParsedNotification(
    val sourcePackage: String,
    val applicationType: ApplicationType,
    val notificationKey: String,
    val notificationId: Int,
    val postTimeMillis: Long,
    val senderIdentity: SenderIdentity,
    val messageText: String,
    val recentMessages: List<String>,
    val replyTarget: ReplyTarget?,
    val isSummaryNotification: Boolean,
    val processingFingerprint: String
)

class NotificationParser(
    private val senderIdentityResolver: SenderIdentityResolver = SenderIdentityResolver()
) {

    fun parse(
        sbn: StatusBarNotification,
        nowMillis: Long = System.currentTimeMillis(),
        targetTtlMillis: Long = DEFAULT_TARGET_TTL_MS
    ): ParsedNotification? {
        val packageName = sbn.packageName ?: return null
        if (!WhatsAppPackageRegistry.isSupportedPackage(packageName)) {
            return null
        }
        val appType = ApplicationType.fromPackageName(packageName) ?: return null
        val notification = sbn.notification ?: return null

        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (notification.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
        if (isGroupSummary || isOngoing) {
            return null
        }
        if (notification.category == Notification.CATEGORY_CALL ||
            notification.category == Notification.CATEGORY_PROGRESS ||
            notification.category == Notification.CATEGORY_SERVICE
        ) {
            return null
        }

        val extras = notification.extras
        val rawTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val rawText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val conversationTitle = extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
        val isGroupConversationFlag = extras?.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ?: false

        val messagingStyle = try {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        } catch (_: Exception) {
            null
        }

        val styleMessages = messagingStyle?.messages.orEmpty()
        val latestStyleMessage = styleMessages.lastOrNull()
        val styleSenderName = latestStyleMessage?.person?.name?.toString()
        val styleSenderKey = latestStyleMessage?.person?.key
        val styleUserName = messagingStyle?.user?.name?.toString()
        val styleUserKey = messagingStyle?.user?.key
        val styleConversationTitle = messagingStyle?.conversationTitle?.toString() ?: conversationTitle
        val isGroup = messagingStyle?.isGroupConversation ?: isGroupConversationFlag

        val messageText = (latestStyleMessage?.text?.toString()
            ?: bigText
            ?: rawText)
            .orEmpty()
            .trim()

        // Filter out outgoing self-messages and non-message WhatsApp status banners
        if (isOutgoingOrSystemStatusNotification(
                hasMessagingStyle = messagingStyle != null && latestStyleMessage != null,
                messageHasPerson = latestStyleMessage?.person != null,
                messageAuthorName = styleSenderName,
                messageAuthorKey = styleSenderKey,
                selfUserName = styleUserName,
                selfUserKey = styleUserKey,
                rawTitle = rawTitle,
                messageText = messageText
            )
        ) {
            return null
        }

        val recentContext = styleMessages
            .takeLast(4)
            .mapNotNull { msg ->
                val txt = msg.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val author = msg.person?.name?.toString()?.trim()
                if (!author.isNullOrEmpty()) "$author: $txt" else txt
            }

        val shortcutId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notification.shortcutId
        } else {
            null
        }

        val senderIdentity = senderIdentityResolver.resolve(
            sourcePackage = packageName,
            applicationType = appType,
            notificationKey = sbn.key,
            notificationTimestamp = sbn.postTime,
            rawTitle = rawTitle,
            messagingSenderName = styleSenderName,
            conversationTitle = styleConversationTitle,
            shortcutId = shortcutId,
            groupConversation = isGroup
        )

        val replyAction = findCompatibleReplyAction(notification)
        val replyTarget = if (replyAction != null) {
            ReplyTarget(
                sourcePackage = packageName,
                applicationType = appType,
                notificationKey = sbn.key,
                notificationIdentity = "${sbn.key}#${sbn.id}#${sbn.postTime}",
                senderIdentity = senderIdentity,
                conversationIdentity = shortcutId ?: styleConversationTitle ?: senderIdentity.senderDisplayName,
                originalPendingIntent = replyAction.pendingIntent,
                remoteInput = replyAction.remoteInput,
                replyActionIdentifier = replyAction.actionTitle,
                createdAt = nowMillis,
                expiresAt = nowMillis + targetTtlMillis,
                valid = true
            )
        } else {
            null
        }

        // Stable fingerprint using notification key, package, sender identifier, timestamp, and text hash
        val fingerprint = "${packageName}|${sbn.key}|${senderIdentity.availableSenderIdentifier}|${sbn.postTime}|${messageText.hashCode()}"

        return ParsedNotification(
            sourcePackage = packageName,
            applicationType = appType,
            notificationKey = sbn.key,
            notificationId = sbn.id,
            postTimeMillis = sbn.postTime,
            senderIdentity = senderIdentity,
            messageText = messageText,
            recentMessages = recentContext,
            replyTarget = replyTarget,
            isSummaryNotification = isGroupSummary,
            processingFingerprint = fingerprint
        )
    }

    private data class ExtractedReplyAction(
        val pendingIntent: PendingIntent,
        val remoteInput: RemoteInput,
        val actionTitle: String
    )

    private fun findCompatibleReplyAction(notification: Notification): ExtractedReplyAction? {
        val actions = notification.actions ?: return null
        for (action in actions) {
            val remoteInputs = action.remoteInputs ?: continue
            val pendingIntent = action.actionIntent ?: continue
            val freeFormInput = remoteInputs.firstOrNull { it.allowFreeFormInput }
            if (freeFormInput != null) {
                return ExtractedReplyAction(
                    pendingIntent = pendingIntent,
                    remoteInput = freeFormInput,
                    actionTitle = action.title?.toString() ?: "Reply"
                )
            }
        }
        return null
    }

    companion object {
        const val DEFAULT_TARGET_TTL_MS = 120_000L

        private val SYSTEM_STATUS_PATTERNS = listOf(
            "checking for new messages",
            "whatsapp web is currently active",
            "backing up messages",
            "backup in progress",
            "restoring messages",
            "ongoing voice call",
            "ongoing video call",
            "incoming voice call",
            "incoming video call"
        )

        fun isOutgoingOrSystemStatusNotification(
            hasMessagingStyle: Boolean,
            messageHasPerson: Boolean,
            messageAuthorName: String?,
            messageAuthorKey: String?,
            selfUserName: String?,
            selfUserKey: String?,
            rawTitle: String?,
            messageText: String
        ): Boolean {
            if (messageText.isBlank()) return true

            val lowerText = messageText.trim().lowercase()
            if (SYSTEM_STATUS_PATTERNS.any { lowerText.contains(it) }) {
                return true
            }

            if (hasMessagingStyle) {
                // In Android MessagingStyle, a null Person on a Message denotes the local self-user.
                if (!messageHasPerson) return true
                val cleanAuthor = messageAuthorName?.trim().orEmpty()
                if (cleanAuthor.equals("You", ignoreCase = true) ||
                    cleanAuthor.equals("Me", ignoreCase = true)
                ) {
                    return true
                }
                if (!selfUserKey.isNullOrBlank() && messageAuthorKey == selfUserKey) {
                    return true
                }
                if (!selfUserName.isNullOrBlank() &&
                    cleanAuthor.isNotEmpty() &&
                    cleanAuthor.equals(selfUserName.trim(), ignoreCase = true)
                ) {
                    return true
                }
            }

            if (rawTitle?.trim().equals("You", ignoreCase = true)) {
                return true
            }
            return false
        }
    }
}
