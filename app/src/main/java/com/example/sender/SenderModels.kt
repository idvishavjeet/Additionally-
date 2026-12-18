package com.example.sender

import com.example.whatsapp.ApplicationType

enum class IdentityConfidence {
    HIGH,
    MEDIUM,
    UNCERTAIN;

    companion object {
        fun fromRaw(raw: String?): IdentityConfidence =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNCERTAIN
    }
}

data class SenderIdentity(
    val sourcePackage: String,
    val applicationType: ApplicationType,
    val senderDisplayName: String,
    val normalizedPhoneNumber: String? = null,
    val conversationTitle: String?,
    val availableSenderIdentifier: String,
    val notificationKey: String,
    val notificationTimestamp: Long,
    val groupConversation: Boolean,
    val identityConfidence: IdentityConfidence
)
