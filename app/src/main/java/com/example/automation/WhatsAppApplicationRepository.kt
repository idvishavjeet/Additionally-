package com.example.automation

import android.util.Log
import com.example.BuildConfig
import com.example.ai.AiPersonality
import com.example.ai.ReplyLength
import com.example.firebase.AppSettingsDoc
import com.example.firebase.GlobalAdminConfig
import com.example.firebase.OperationType
import com.example.firebase.UserProfile
import com.example.firebase.WhatsAppAppConfigDoc
import com.example.firebase.handleFirestoreError
import com.example.whatsapp.ApplicationType
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class WhatsAppApplicationRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun ensureUserProfileAndDefaults(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val userDocPath = "users/$uid"
        return try {
            val userRef = db.collection("users").document(uid)
            val snapshot = userRef.get().await()
            if (!snapshot.exists()) {
                val safeDisplayName = user.displayName?.trim()?.takeIf { it.isNotEmpty() }?.take(100)
                    ?: "Assist Auto User"
                val safeEmail = user.email?.trim()?.take(150).orEmpty()
                val safePhoto = user.photoUrl?.toString()?.trim()?.take(500).orEmpty()
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeDisplayName,
                    "email" to safeEmail,
                    "photoUrl" to safePhoto,
                    "admin" to false,
                    "role" to "user",
                    "masterAutoReplyEnabled" to false,
                    "aiConsentAccepted" to false,
                    "themeMode" to "DARK",
                    "smartCondition" to "",
                    "dailyRequestsUsed" to 0L,
                    "monthlyRequestsUsed" to 0L,
                    "suspended" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userRef.set(payload).await()
            }

            ensurePackageConfigIfMissing(uid, ApplicationType.WHATSAPP_MESSENGER)
            ensurePackageConfigIfMissing(uid, ApplicationType.WHATSAPP_BUSINESS)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, userDocPath)
            Result.failure(e)
        }
    }

    private suspend fun ensurePackageConfigIfMissing(uid: String, appType: ApplicationType) {
        val docRef = db.collection("users").document(uid)
            .collection("appConfigs").document(appType.configDocId)
        val snap = docRef.get().await()
        if (!snap.exists()) {
            val isBiz = appType == ApplicationType.WHATSAPP_BUSINESS
            val defaultMsg = if (isBiz) {
                WhatsAppAppConfigDoc.DEFAULT_BUSINESS_REPLY_MESSAGE
            } else {
                WhatsAppAppConfigDoc.DEFAULT_AUTO_REPLY_MESSAGE
            }
            val payload = mapOf(
                "userId" to uid,
                "packageName" to appType.packageName,
                "applicationType" to appType.name,
                "selected" to true,
                "monitoringEnabled" to true,
                "autoReplyEnabled" to false,
                "autoReplyMessage" to defaultMsg,
                "useGeminiAi" to false,
                "defaultPersonality" to if (isBiz) AiPersonality.PROFESSIONAL.name else AiPersonality.FRIENDLY.name,
                "customInstructions" to "",
                "smartCondition" to "",
                "defaultLanguage" to if (isBiz) "English" else "Hinglish",
                "defaultReplyLength" to ReplyLength.SHORT.name,
                "groupReplyEnabled" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeAppConfigs(userId: String): Flow<List<WhatsAppAppConfigDoc>> = flow {
        val path = "users/$userId/appConfigs"
        emitAll(
            db.collection("users").document(userId).collection("appConfigs")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WhatsAppAppConfigDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAppSettings(): Flow<AppSettingsDoc?> {
        val path = "appSettings/global"
        return db.collection("appSettings").document("global")
            .snapshots()
            .map { snapshot ->
                if (!snapshot.exists()) null
                else snapshot.toObject(
                    AppSettingsDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                    firestoreError?.code == FirebaseFirestoreException.Code.NOT_FOUND
                ) {
                    Log.w(TAG, "Using default appSettings/global (${firestoreError.code})")
                    emit(null)
                } else {
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    emit(null)
                }
            }
    }

    fun observeGlobalConfig(): Flow<GlobalAdminConfig> {
        val path = "appConfig/global"
        val configFlow = db.collection("appConfig").document("global")
            .snapshots()
            .map { snapshot ->
                snapshot.toObject(
                    GlobalAdminConfig::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: GlobalAdminConfig()
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (firestoreError?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                    firestoreError?.code == FirebaseFirestoreException.Code.NOT_FOUND
                ) {
                    Log.w(TAG, "Using default GlobalAdminConfig (${firestoreError.code})")
                    emit(GlobalAdminConfig())
                } else {
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser != null) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    emit(GlobalAdminConfig())
                }
            }

        return combine(configFlow, observeAppSettings()) { globalCfg, appSettings ->
            if (appSettings != null) {
                globalCfg.copy(geminiEnabled = appSettings.geminiEnabled)
            } else {
                globalCfg
            }
        }
    }

    suspend fun updateMasterAutoReply(enabled: Boolean): Result<Unit> =
        updateUserField(mapOf("masterAutoReplyEnabled" to enabled))

    suspend fun updateAiConsent(accepted: Boolean): Result<Unit> =
        updateUserField(mapOf("aiConsentAccepted" to accepted))

    suspend fun updateThemeMode(themeMode: String): Result<Unit> =
        updateUserField(mapOf("themeMode" to themeMode))

    suspend fun updateSmartCondition(condition: String): Result<Unit> =
        updateUserField(mapOf("smartCondition" to condition.trim().take(500)))

    suspend fun incrementUsageCounters(): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val uid = user.uid
        val path = "users/$uid"
        return try {
            val userRef = db.collection("users").document(uid)
            val snap = userRef.get().await()
            if (!snap.exists()) {
                ensureUserProfileAndDefaults(user)
            }
            userRef.update(
                mapOf(
                    "dailyRequestsUsed" to FieldValue.increment(1L),
                    "monthlyRequestsUsed" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordSanitizedErrorLog(
        category: String,
        message: String,
        severity: String = "ERROR"
    ) {
        val uid = auth.currentUser?.uid ?: return
        val logId = "err_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val path = "adminErrorLogs/$logId"
        try {
            val sanitizedMsg = message
                .replace(Regex("AIza[0-9A-Za-z_-]{20,}"), "[REDACTED_KEY]")
                .take(300)
            db.collection("adminErrorLogs").document(logId).set(
                mapOf(
                    "userId" to uid,
                    "category" to category.take(40),
                    "severity" to severity.take(20),
                    "message" to sanitizedMsg,
                    "appVersion" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    "createdAtMillis" to System.currentTimeMillis(),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Unable to write sanitized diagnostic log to $path: ${e.message}")
        }
    }

    private suspend fun updateUserField(fields: Map<String, Any>): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val uid = user.uid
        val path = "users/$uid"
        return try {
            val ref = db.collection("users").document(uid)
            val snap = ref.get().await()
            if (!snap.exists()) {
                ensureUserProfileAndDefaults(user)
            }
            val payload = fields.toMutableMap().apply {
                put("updatedAt", FieldValue.serverTimestamp())
            }
            ref.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAppConfig(
        appType: ApplicationType,
        autoReplyEnabled: Boolean? = null,
        autoReplyMessage: String? = null,
        useGeminiAi: Boolean? = null,
        groupReplyEnabled: Boolean? = null,
        defaultPersonality: AiPersonality? = null,
        customInstructions: String? = null,
        smartCondition: String? = null,
        defaultLanguage: String? = null,
        defaultReplyLength: ReplyLength? = null
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val path = "users/$uid/appConfigs/${appType.configDocId}"
        return try {
            ensurePackageConfigIfMissing(uid, appType)
            val updates = mutableMapOf<String, Any>(
                "selected" to true,
                "monitoringEnabled" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            autoReplyEnabled?.let { updates["autoReplyEnabled"] = it }
            autoReplyMessage?.let { updates["autoReplyMessage"] = it.trim().take(500) }
            useGeminiAi?.let { updates["useGeminiAi"] = it }
            groupReplyEnabled?.let { updates["groupReplyEnabled"] = it }
            defaultPersonality?.let { updates["defaultPersonality"] = it.name }
            customInstructions?.let { updates["customInstructions"] = it.take(500) }
            smartCondition?.let { updates["smartCondition"] = it.trim().take(500) }
            defaultLanguage?.let { updates["defaultLanguage"] = it.trim().ifEmpty { "English" }.take(40) }
            defaultReplyLength?.let { updates["defaultReplyLength"] = it.name }

            db.collection("users").document(uid)
                .collection("appConfigs").document(appType.configDocId)
                .update(updates)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAllUserData(userId: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val userRef = db.collection("users").document(userId)
            for (sub in listOf("appConfigs", "senderRules", "replyLogs")) {
                val docs = userRef.collection(sub).get().await()
                for (doc in docs.documents) {
                    doc.reference.delete().await()
                }
            }
            userRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private companion object {
        const val TAG = "WhatsAppAppRepo"
    }
}
