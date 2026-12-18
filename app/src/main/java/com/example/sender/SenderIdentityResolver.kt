package com.example.sender

import com.example.whatsapp.ApplicationType
import java.security.MessageDigest

class SenderIdentityResolver {

    fun resolve(
        sourcePackage: String,
        applicationType: ApplicationType,
        notificationKey: String,
        notificationTimestamp: Long,
        rawTitle: String?,
        messagingSenderName: String?,
        conversationTitle: String?,
        shortcutId: String?,
        groupConversation: Boolean
    ): SenderIdentity {
        val cleanMsgSender = PhoneNumberNormalizer.cleanText(messagingSenderName)
        val cleanConvTitle = PhoneNumberNormalizer.cleanText(conversationTitle)
        val cleanTitle = PhoneNumberNormalizer.cleanText(rawTitle)

        val chosenName = when {
            cleanMsgSender.isNotEmpty() && !isGenericTitle(cleanMsgSender) -> cleanMsgSender
            cleanConvTitle.isNotEmpty() && !isGenericTitle(cleanConvTitle) -> cleanConvTitle
            cleanTitle.isNotEmpty() && !isGenericTitle(cleanTitle) -> cleanTitle
            else -> ""
        }

        val normalizedPhone = PhoneNumberNormalizer.extractNormalizedDigits(chosenName)
            ?: PhoneNumberNormalizer.extractNormalizedDigits(cleanConvTitle)
            ?: PhoneNumberNormalizer.extractNormalizedDigits(cleanTitle)

        val cleanShortcut = shortcutId?.trim()?.takeIf { it.isNotEmpty() }

        val confidence = when {
            chosenName.isEmpty() -> IdentityConfidence.UNCERTAIN
            groupConversation && cleanConvTitle.isEmpty() && cleanShortcut == null -> IdentityConfidence.UNCERTAIN
            cleanShortcut != null || cleanMsgSender.isNotEmpty() -> {
                if (groupConversation) IdentityConfidence.MEDIUM else IdentityConfidence.HIGH
            }
            !isGenericTitle(chosenName) -> IdentityConfidence.MEDIUM
            else -> IdentityConfidence.UNCERTAIN
        }

        val displayName = chosenName.ifEmpty { "Unknown Sender" }

        val rawStableBasis = buildString {
            append(applicationType.configDocId)
            append("|")
            if (cleanShortcut != null) {
                append("sc:")
                append(cleanShortcut)
            } else if (groupConversation && cleanConvTitle.isNotEmpty()) {
                append("grp:")
                append(cleanConvTitle.lowercase())
            } else if (normalizedPhone != null) {
                append("ph:")
                append(PhoneNumberNormalizer.nationalSignificantDigits(normalizedPhone))
            } else if (chosenName.isNotEmpty()) {
                append("nm:")
                append(chosenName.lowercase())
            } else {
                append("unk:")
                append(notificationKey)
            }
        }

        val identifier = "${applicationType.configDocId}_${sha256Short(rawStableBasis)}"

        return SenderIdentity(
            sourcePackage = sourcePackage,
            applicationType = applicationType,
            senderDisplayName = displayName,
            normalizedPhoneNumber = normalizedPhone,
            conversationTitle = cleanConvTitle.takeIf { it.isNotEmpty() } ?: chosenName.takeIf { it.isNotEmpty() },
            availableSenderIdentifier = identifier,
            notificationKey = notificationKey,
            notificationTimestamp = notificationTimestamp,
            groupConversation = groupConversation,
            identityConfidence = confidence
        )
    }

    private fun isGenericTitle(value: String): Boolean {
        val lower = PhoneNumberNormalizer.normalizeName(value)
        if (lower in GENERIC_TITLES) return true
        return SUMMARY_REGEX.matches(lower)
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        val GENERIC_TITLES = setOf(
            "whatsapp",
            "whatsapp business",
            "new message",
            "new messages",
            "messages",
            "checking for new messages",
            "incoming call",
            "missed call",
            "you"
        )
        val SUMMARY_REGEX = Regex("^\\d+\\s+new\\s+messages?.*$")
    }
}
