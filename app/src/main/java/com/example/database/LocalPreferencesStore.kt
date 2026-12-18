package com.example.database

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.firebase.GlobalAdminConfig
import com.example.firebase.WhatsAppAppConfigDoc
import com.example.whatsapp.ApplicationType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.assistAutoDataStore: DataStore<Preferences> by preferencesDataStore(name = "assist_auto_prefs")

data class LocalAppPrefs(
    val darkThemeEnabled: Boolean = true,
    val activeUserId: String = "",
    val masterAutoReplyEnabled: Boolean = false,
    val aiConsentAccepted: Boolean = false,
    val userSuspended: Boolean = false,
    val smartCondition: String = "",
    // Independent WhatsApp Messenger config cached for 0ms background auto-reply
    val messengerEnabled: Boolean = false,
    val messengerAutoReplyMessage: String = WhatsAppAppConfigDoc.DEFAULT_AUTO_REPLY_MESSAGE,
    val messengerUseGeminiAi: Boolean = false,
    val messengerGroupReplyEnabled: Boolean = false,
    val messengerPersonality: String = "FRIENDLY",
    val messengerLanguage: String = "Hinglish",
    val messengerReplyLength: String = "SHORT",
    val messengerCustomInstructions: String = "",
    val messengerSmartCondition: String = "",
    // Independent WhatsApp Business config cached for 0ms background auto-reply
    val businessEnabled: Boolean = false,
    val businessAutoReplyMessage: String = WhatsAppAppConfigDoc.DEFAULT_BUSINESS_REPLY_MESSAGE,
    val businessUseGeminiAi: Boolean = false,
    val businessGroupReplyEnabled: Boolean = false,
    val businessPersonality: String = "PROFESSIONAL",
    val businessLanguage: String = "English",
    val businessReplyLength: String = "SHORT",
    val businessCustomInstructions: String = "",
    val businessSmartCondition: String = "",
    // Cached global flags
    val adminGeminiEnabled: Boolean = true,
    val globalAutomationEnabled: Boolean = true,
    val messengerFeatureEnabled: Boolean = true,
    val businessFeatureEnabled: Boolean = true,
    val emergencyPause: Boolean = false,
    val maintenanceMode: Boolean = false,
    val activeModel: String = "gemini-4-hydrogen",
    // Live background telemetry
    val lastProcessedTimeMillis: Long = 0L,
    val lastProcessedAppName: String = "",
    val lastProcessedStatus: String = "",
    val lastProcessingError: String = ""
)

class LocalPreferencesStore(private val context: Context) {

    @Volatile
    private var cachedSnapshot: LocalAppPrefs? = null

    private object Keys {
        val DARK_THEME = booleanPreferencesKey("dark_theme_enabled")
        val ACTIVE_USER_ID = stringPreferencesKey("active_user_id")
        val MASTER_AUTO_REPLY = booleanPreferencesKey("master_auto_reply")
        val AI_CONSENT = booleanPreferencesKey("ai_consent_accepted")
        val USER_SUSPENDED = booleanPreferencesKey("user_suspended")
        val SMART_CONDITION = stringPreferencesKey("smart_condition")

        val MSG_ENABLED = booleanPreferencesKey("msg_enabled")
        val MSG_REPLY_TEXT = stringPreferencesKey("msg_reply_text")
        val MSG_USE_AI = booleanPreferencesKey("msg_use_ai")
        val MSG_GROUP_REPLY = booleanPreferencesKey("msg_group_reply")
        val MSG_PERSONALITY = stringPreferencesKey("msg_personality")
        val MSG_LANGUAGE = stringPreferencesKey("msg_language")
        val MSG_LENGTH = stringPreferencesKey("msg_length")
        val MSG_CUSTOM_INST = stringPreferencesKey("msg_custom_inst")
        val MSG_SMART_CONDITION = stringPreferencesKey("msg_smart_condition")

        val BIZ_ENABLED = booleanPreferencesKey("biz_enabled")
        val BIZ_REPLY_TEXT = stringPreferencesKey("biz_reply_text")
        val BIZ_USE_AI = booleanPreferencesKey("biz_use_ai")
        val BIZ_GROUP_REPLY = booleanPreferencesKey("biz_group_reply")
        val BIZ_PERSONALITY = stringPreferencesKey("biz_personality")
        val BIZ_LANGUAGE = stringPreferencesKey("biz_language")
        val BIZ_LENGTH = stringPreferencesKey("biz_length")
        val BIZ_CUSTOM_INST = stringPreferencesKey("biz_custom_inst")
        val BIZ_SMART_CONDITION = stringPreferencesKey("biz_smart_condition")

        val ADMIN_GEMINI_ENABLED = booleanPreferencesKey("admin_gemini_enabled")
        val GLOBAL_AUTO_ENABLED = booleanPreferencesKey("global_auto_enabled")
        val GLOBAL_MSG_FEATURE = booleanPreferencesKey("global_msg_feature")
        val GLOBAL_BIZ_FEATURE = booleanPreferencesKey("global_biz_feature")
        val EMERGENCY_PAUSE = booleanPreferencesKey("emergency_pause")
        val MAINTENANCE_MODE = booleanPreferencesKey("maintenance_mode")
        val ACTIVE_MODEL = stringPreferencesKey("active_model")

        val LAST_PROCESSED_TIME = longPreferencesKey("last_processed_time")
        val LAST_PROCESSED_APP = stringPreferencesKey("last_processed_app")
        val LAST_PROCESSED_STATUS = stringPreferencesKey("last_processed_status")
        val LAST_PROCESSING_ERROR = stringPreferencesKey("last_processing_error")
    }

    val prefsFlow: Flow<LocalAppPrefs> = context.assistAutoDataStore.data.map { prefs ->
        LocalAppPrefs(
            darkThemeEnabled = prefs[Keys.DARK_THEME] ?: true,
            activeUserId = prefs[Keys.ACTIVE_USER_ID] ?: "",
            masterAutoReplyEnabled = prefs[Keys.MASTER_AUTO_REPLY] ?: false,
            aiConsentAccepted = prefs[Keys.AI_CONSENT] ?: false,
            userSuspended = prefs[Keys.USER_SUSPENDED] ?: false,
            smartCondition = prefs[Keys.SMART_CONDITION] ?: "",
            messengerEnabled = prefs[Keys.MSG_ENABLED] ?: false,
            messengerAutoReplyMessage = prefs[Keys.MSG_REPLY_TEXT]
                ?: WhatsAppAppConfigDoc.DEFAULT_AUTO_REPLY_MESSAGE,
            messengerUseGeminiAi = prefs[Keys.MSG_USE_AI] ?: false,
            messengerGroupReplyEnabled = prefs[Keys.MSG_GROUP_REPLY] ?: false,
            messengerPersonality = prefs[Keys.MSG_PERSONALITY] ?: "FRIENDLY",
            messengerLanguage = prefs[Keys.MSG_LANGUAGE] ?: "Hinglish",
            messengerReplyLength = prefs[Keys.MSG_LENGTH] ?: "SHORT",
            messengerCustomInstructions = prefs[Keys.MSG_CUSTOM_INST] ?: "",
            messengerSmartCondition = prefs[Keys.MSG_SMART_CONDITION] ?: "",
            businessEnabled = prefs[Keys.BIZ_ENABLED] ?: false,
            businessAutoReplyMessage = prefs[Keys.BIZ_REPLY_TEXT]
                ?: WhatsAppAppConfigDoc.DEFAULT_BUSINESS_REPLY_MESSAGE,
            businessUseGeminiAi = prefs[Keys.BIZ_USE_AI] ?: false,
            businessGroupReplyEnabled = prefs[Keys.BIZ_GROUP_REPLY] ?: false,
            businessPersonality = prefs[Keys.BIZ_PERSONALITY] ?: "PROFESSIONAL",
            businessLanguage = prefs[Keys.BIZ_LANGUAGE] ?: "English",
            businessReplyLength = prefs[Keys.BIZ_LENGTH] ?: "SHORT",
            businessCustomInstructions = prefs[Keys.BIZ_CUSTOM_INST] ?: "",
            businessSmartCondition = prefs[Keys.BIZ_SMART_CONDITION] ?: "",
            adminGeminiEnabled = prefs[Keys.ADMIN_GEMINI_ENABLED] ?: true,
            globalAutomationEnabled = prefs[Keys.GLOBAL_AUTO_ENABLED] ?: true,
            messengerFeatureEnabled = prefs[Keys.GLOBAL_MSG_FEATURE] ?: true,
            businessFeatureEnabled = prefs[Keys.GLOBAL_BIZ_FEATURE] ?: true,
            emergencyPause = prefs[Keys.EMERGENCY_PAUSE] ?: false,
            maintenanceMode = prefs[Keys.MAINTENANCE_MODE] ?: false,
            activeModel = prefs[Keys.ACTIVE_MODEL] ?: "gemini-4-hydrogen",
            lastProcessedTimeMillis = prefs[Keys.LAST_PROCESSED_TIME] ?: 0L,
            lastProcessedAppName = prefs[Keys.LAST_PROCESSED_APP] ?: "",
            lastProcessedStatus = prefs[Keys.LAST_PROCESSED_STATUS] ?: "",
            lastProcessingError = prefs[Keys.LAST_PROCESSING_ERROR] ?: ""
        ).also { cachedSnapshot = it }
    }

    suspend fun getInstantSnapshot(): LocalAppPrefs {
        return cachedSnapshot ?: prefsFlow.first().also { cachedSnapshot = it }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.assistAutoDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setActiveUserId(userId: String) {
        context.assistAutoDataStore.edit { it[Keys.ACTIVE_USER_ID] = userId }
    }

    suspend fun setMasterAutoReply(enabled: Boolean) {
        context.assistAutoDataStore.edit { it[Keys.MASTER_AUTO_REPLY] = enabled }
        cachedSnapshot = cachedSnapshot?.copy(masterAutoReplyEnabled = enabled)
    }

    suspend fun setAiConsent(accepted: Boolean) {
        context.assistAutoDataStore.edit { it[Keys.AI_CONSENT] = accepted }
        cachedSnapshot = cachedSnapshot?.copy(aiConsentAccepted = accepted)
    }

    suspend fun setUserSuspended(suspended: Boolean) {
        context.assistAutoDataStore.edit { it[Keys.USER_SUSPENDED] = suspended }
        cachedSnapshot = cachedSnapshot?.copy(userSuspended = suspended)
    }

    suspend fun setSmartCondition(condition: String) {
        val clean = condition.trim().take(500)
        context.assistAutoDataStore.edit { it[Keys.SMART_CONDITION] = clean }
        cachedSnapshot = cachedSnapshot?.copy(smartCondition = clean)
    }

    suspend fun setAdminGeminiEnabled(enabled: Boolean) {
        context.assistAutoDataStore.edit { it[Keys.ADMIN_GEMINI_ENABLED] = enabled }
        cachedSnapshot = cachedSnapshot?.copy(adminGeminiEnabled = enabled)
    }

    suspend fun syncAppConfigFromDoc(doc: WhatsAppAppConfigDoc) {
        val isBusiness = doc.applicationType == ApplicationType.WHATSAPP_BUSINESS.name
        context.assistAutoDataStore.edit { prefs ->
            if (isBusiness) {
                prefs[Keys.BIZ_ENABLED] = doc.autoReplyEnabled
                prefs[Keys.BIZ_REPLY_TEXT] = doc.autoReplyMessage.ifBlank {
                    WhatsAppAppConfigDoc.DEFAULT_BUSINESS_REPLY_MESSAGE
                }
                prefs[Keys.BIZ_USE_AI] = doc.useGeminiAi
                prefs[Keys.BIZ_GROUP_REPLY] = doc.groupReplyEnabled
                prefs[Keys.BIZ_PERSONALITY] = doc.defaultPersonality
                prefs[Keys.BIZ_LANGUAGE] = doc.defaultLanguage
                prefs[Keys.BIZ_LENGTH] = doc.defaultReplyLength
                prefs[Keys.BIZ_CUSTOM_INST] = doc.customInstructions
                prefs[Keys.BIZ_SMART_CONDITION] = doc.smartCondition
            } else {
                prefs[Keys.MSG_ENABLED] = doc.autoReplyEnabled
                prefs[Keys.MSG_REPLY_TEXT] = doc.autoReplyMessage.ifBlank {
                    WhatsAppAppConfigDoc.DEFAULT_AUTO_REPLY_MESSAGE
                }
                prefs[Keys.MSG_USE_AI] = doc.useGeminiAi
                prefs[Keys.MSG_GROUP_REPLY] = doc.groupReplyEnabled
                prefs[Keys.MSG_PERSONALITY] = doc.defaultPersonality
                prefs[Keys.MSG_LANGUAGE] = doc.defaultLanguage
                prefs[Keys.MSG_LENGTH] = doc.defaultReplyLength
                prefs[Keys.MSG_CUSTOM_INST] = doc.customInstructions
                prefs[Keys.MSG_SMART_CONDITION] = doc.smartCondition
            }
        }
        cachedSnapshot = prefsFlow.first()
    }

    suspend fun updateAppSettingsLocal(
        appType: ApplicationType,
        autoReplyEnabled: Boolean? = null,
        autoReplyMessage: String? = null,
        useGeminiAi: Boolean? = null,
        groupReplyEnabled: Boolean? = null,
        personality: String? = null,
        language: String? = null,
        replyLength: String? = null,
        customInstructions: String? = null,
        smartCondition: String? = null
    ) {
        val isBusiness = appType == ApplicationType.WHATSAPP_BUSINESS
        context.assistAutoDataStore.edit { prefs ->
            if (isBusiness) {
                autoReplyEnabled?.let { prefs[Keys.BIZ_ENABLED] = it }
                autoReplyMessage?.let { prefs[Keys.BIZ_REPLY_TEXT] = it }
                useGeminiAi?.let { prefs[Keys.BIZ_USE_AI] = it }
                groupReplyEnabled?.let { prefs[Keys.BIZ_GROUP_REPLY] = it }
                personality?.let { prefs[Keys.BIZ_PERSONALITY] = it }
                language?.let { prefs[Keys.BIZ_LANGUAGE] = it }
                replyLength?.let { prefs[Keys.BIZ_LENGTH] = it }
                customInstructions?.let { prefs[Keys.BIZ_CUSTOM_INST] = it }
                smartCondition?.let { prefs[Keys.BIZ_SMART_CONDITION] = it.trim().take(500) }
            } else {
                autoReplyEnabled?.let { prefs[Keys.MSG_ENABLED] = it }
                autoReplyMessage?.let { prefs[Keys.MSG_REPLY_TEXT] = it }
                useGeminiAi?.let { prefs[Keys.MSG_USE_AI] = it }
                groupReplyEnabled?.let { prefs[Keys.MSG_GROUP_REPLY] = it }
                personality?.let { prefs[Keys.MSG_PERSONALITY] = it }
                language?.let { prefs[Keys.MSG_LANGUAGE] = it }
                replyLength?.let { prefs[Keys.MSG_LENGTH] = it }
                customInstructions?.let { prefs[Keys.MSG_CUSTOM_INST] = it }
                smartCondition?.let { prefs[Keys.MSG_SMART_CONDITION] = it.trim().take(500) }
            }
        }
        cachedSnapshot = prefsFlow.first()
    }

    suspend fun syncGlobalPolicyLocal(config: GlobalAdminConfig) {
        context.assistAutoDataStore.edit { prefs ->
            prefs[Keys.ADMIN_GEMINI_ENABLED] = config.geminiEnabled
            prefs[Keys.GLOBAL_AUTO_ENABLED] = config.globalAutomationEnabled
            prefs[Keys.GLOBAL_MSG_FEATURE] = config.messengerFeatureEnabled
            prefs[Keys.GLOBAL_BIZ_FEATURE] = config.businessFeatureEnabled
            prefs[Keys.EMERGENCY_PAUSE] = config.emergencyPause
            prefs[Keys.MAINTENANCE_MODE] = config.maintenanceMode
            prefs[Keys.ACTIVE_MODEL] = config.activeModel.ifBlank { "gemini-4-hydrogen" }
        }
        cachedSnapshot = prefsFlow.first()
    }

    suspend fun recordProcessingTelemetry(
        timestampMillis: Long,
        appName: String,
        status: String,
        errorMessage: String?
    ) {
        context.assistAutoDataStore.edit { prefs ->
            prefs[Keys.LAST_PROCESSED_TIME] = timestampMillis
            prefs[Keys.LAST_PROCESSED_APP] = appName
            prefs[Keys.LAST_PROCESSED_STATUS] = status
            prefs[Keys.LAST_PROCESSING_ERROR] = errorMessage.orEmpty().take(240)
        }
        cachedSnapshot = cachedSnapshot?.copy(
            lastProcessedTimeMillis = timestampMillis,
            lastProcessedAppName = appName,
            lastProcessedStatus = status,
            lastProcessingError = errorMessage.orEmpty().take(240)
        )
    }

    suspend fun clearSessionPrefs() {
        context.assistAutoDataStore.edit {
            it.remove(Keys.ACTIVE_USER_ID)
            it.remove(Keys.SMART_CONDITION)
            it.remove(Keys.MSG_SMART_CONDITION)
            it.remove(Keys.BIZ_SMART_CONDITION)
            it[Keys.MASTER_AUTO_REPLY] = false
            it[Keys.MSG_ENABLED] = false
            it[Keys.BIZ_ENABLED] = false
        }
        cachedSnapshot = null
    }
}
