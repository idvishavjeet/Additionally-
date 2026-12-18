package com.example.whatsapp

enum class ApplicationType(
    val packageName: String,
    val displayName: String,
    val configDocId: String
) {
    WHATSAPP_MESSENGER(
        packageName = "com.whatsapp",
        displayName = "WhatsApp Messenger",
        configDocId = "whatsapp_messenger"
    ),
    WHATSAPP_BUSINESS(
        packageName = "com.whatsapp.w4b",
        displayName = "WhatsApp Business",
        configDocId = "whatsapp_business"
    );

    companion object {
        fun fromPackageName(pkg: String?): ApplicationType? =
            entries.firstOrNull { it.packageName == pkg }
    }
}

data class WhatsAppApplication(
    val packageName: String,
    val applicationName: String,
    val applicationType: ApplicationType,
    val installed: Boolean,
    val selected: Boolean,
    val automationEnabled: Boolean,
    val lastDetectedAt: Long? = null
)
