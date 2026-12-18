package com.example.firebase

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val docId: String = "",
    val userId: String = "",
    val displayName: String = "Assist Auto User",
    val email: String = "",
    val photoUrl: String = "",
    val admin: Boolean = false,
    val role: String = "user",
    val masterAutoReplyEnabled: Boolean = false,
    val aiConsentAccepted: Boolean = false,
    val themeMode: String = "DARK",
    val smartCondition: String = "",
    val dailyRequestsUsed: Long = 0L,
    val monthlyRequestsUsed: Long = 0L,
    val suspended: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun isVerifiedAdmin(): Boolean = admin
}

@Keep
@IgnoreExtraProperties
data class WhatsAppAppConfigDoc(
    @DocumentId val configId: String = "",
    val userId: String = "",
    val packageName: String = "",
    val applicationType: String = "",
    val selected: Boolean = true,
    val monitoringEnabled: Boolean = true,
    val autoReplyEnabled: Boolean = false,
    val autoReplyMessage: String = DEFAULT_AUTO_REPLY_MESSAGE,
    val useGeminiAi: Boolean = false,
    val defaultPersonality: String = "FRIENDLY",
    val customInstructions: String = "",
    val smartCondition: String = "",
    val defaultLanguage: String = "English",
    val defaultReplyLength: String = "SHORT",
    val groupReplyEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        const val DEFAULT_AUTO_REPLY_MESSAGE = "Hi! I'm currently unavailable on WhatsApp. I'll reply soon."
        const val DEFAULT_BUSINESS_REPLY_MESSAGE = "Thank you for contacting us on WhatsApp Business. We will get back to you shortly."
    }
}

@Keep
@IgnoreExtraProperties
data class ReplyLogDoc(
    @DocumentId val id: String = "",
    val eventId: String = "",
    val userId: String = "",
    val applicationType: String = "",
    val sourcePackage: String = "",
    val senderDisplayName: String = "",
    val senderPhoneNumber: String = "",
    val senderIdentifier: String = "",
    val incomingPreview: String = "",
    val responsePreview: String = "",
    val bubbleCount: Int = 1,
    val conditionResult: String = "",
    val attemptStatus: String = "PENDING",
    val failureReason: String = "",
    val processedAtMillis: Long = 0L,
    val isSimulation: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppSettingsDoc(
    @DocumentId val id: String = "",
    val geminiEnabled: Boolean = true,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GlobalAdminConfig(
    @DocumentId val id: String = "",
    val geminiEnabled: Boolean = true,
    val globalAutomationEnabled: Boolean = true,
    val messengerFeatureEnabled: Boolean = true,
    val businessFeatureEnabled: Boolean = true,
    val globalGroupPolicyEnabled: Boolean = true,
    val emergencyPause: Boolean = false,
    val geminiProvider: String = "Firebase AI Logic (Gemini)",
    val activeModel: String = "gemini-4-hydrogen",
    val allowedModels: List<String> = listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.8-flash"),
    val dailyQuotaPerUser: Long = 500L,
    val monthlyQuotaPerUser: Long = 10000L,
    val rateLimitPerMinute: Long = 60L,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = "",
    val latestVersionCode: Long = 1L,
    val latestVersionName: String = "1.0",
    val minSupportedVersionCode: Long = 1L,
    val mandatoryUpdate: Boolean = false,
    val changelog: String = "Instant Auto-Reply & Background Reliability Update.",
    val announcementTitle: String = "",
    val announcementBody: String = "",
    val announcementActive: Boolean = false,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminAuditLogDoc(
    @DocumentId val id: String = "",
    val adminUid: String = "",
    val adminEmail: String = "",
    val action: String = "",
    val target: String = "",
    val details: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppErrorLogDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = "",
    val severity: String = "ERROR",
    val message: String = "",
    val appVersion: String = "",
    val createdAtMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)
