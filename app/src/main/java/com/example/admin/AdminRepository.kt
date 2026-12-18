package com.example.admin

import com.example.authorization.AdminAccessGuard
import com.example.firebase.AdminAuditLogDoc
import com.example.firebase.AppErrorLogDoc
import com.example.firebase.GlobalAdminConfig
import com.example.firebase.OperationType
import com.example.firebase.UserProfile
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class AdminRepository(
    private val db: FirebaseFirestore,
    private val adminAccessGuard: AdminAccessGuard,
    private val auth: FirebaseAuth = Firebase.auth
) {

    fun observeUsers(): Flow<List<UserProfile>> =
        db.collection("users")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(100)
            .snapshots()
            .map { snap ->
                snap.toObjects(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val toLog = firestoreError ?: (error as? Exception)
                if (toLog != null) handleFirestoreError(toLog, OperationType.LIST, "users")
                throw error
            }

    fun observeAuditLogs(): Flow<List<AdminAuditLogDoc>> =
        db.collection("adminAuditLogs")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(100)
            .snapshots()
            .map { snap ->
                snap.toObjects(AdminAuditLogDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val toLog = firestoreError ?: (error as? Exception)
                if (toLog != null) handleFirestoreError(toLog, OperationType.LIST, "adminAuditLogs")
                throw error
            }

    fun observeErrorLogs(): Flow<List<AppErrorLogDoc>> =
        db.collection("adminErrorLogs")
            .orderBy("createdAtMillis", Query.Direction.DESCENDING)
            .limit(100)
            .snapshots()
            .map { snap ->
                snap.toObjects(AppErrorLogDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val toLog = firestoreError ?: (error as? Exception)
                if (toLog != null) handleFirestoreError(toLog, OperationType.LIST, "adminErrorLogs")
                throw error
            }

    suspend fun deleteErrorLog(logId: String): Result<Unit> {
        if (!adminAccessGuard.requireAdminAccess()) {
            return Result.failure(SecurityException("Administrator access denied."))
        }
        return try {
            db.collection("adminErrorLogs").document(logId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "adminErrorLogs/$logId")
            Result.failure(e)
        }
    }

    suspend fun setGeminiEnabled(enabled: Boolean): Result<Unit> {
        if (!adminAccessGuard.requireAdminAccess()) {
            return Result.failure(SecurityException("Administrator access denied."))
        }
        return try {
            db.collection("appSettings").document("global").set(
                mapOf(
                    "geminiEnabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val globalSnap = db.collection("appConfig").document("global").get().await()
            if (globalSnap.exists()) {
                db.collection("appConfig").document("global").update(
                    mapOf(
                        "geminiEnabled" to enabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                saveGlobalConfig(GlobalAdminConfig(geminiEnabled = enabled)).getOrThrow()
            }
            writeAuditLog(
                action = if (enabled) "ENABLE_ADMIN_GEMINI" else "DISABLE_ADMIN_GEMINI",
                target = "appSettings/global",
                details = "Admin set geminiEnabled=$enabled"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "appSettings/global")
            Result.failure(e)
        }
    }

    suspend fun saveGlobalConfig(config: GlobalAdminConfig): Result<Unit> {
        if (!adminAccessGuard.requireAdminAccess()) {
            return Result.failure(SecurityException("Administrator access denied."))
        }
        val path = "appConfig/global"
        return try {
            val payload = mapOf(
                "geminiEnabled" to config.geminiEnabled,
                "globalAutomationEnabled" to config.globalAutomationEnabled,
                "messengerFeatureEnabled" to config.messengerFeatureEnabled,
                "businessFeatureEnabled" to config.businessFeatureEnabled,
                "globalGroupPolicyEnabled" to config.globalGroupPolicyEnabled,
                "emergencyPause" to config.emergencyPause,
                "geminiProvider" to config.geminiProvider.ifBlank { "Firebase AI Logic (Gemini)" }.take(60),
                "activeModel" to config.activeModel.ifBlank { "gemini-4-hydrogen" }.take(60),
                "allowedModels" to config.allowedModels.ifEmpty {
                    listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.8-flash")
                }.take(10),
                "dailyQuotaPerUser" to config.dailyQuotaPerUser.coerceIn(0L, 100000L),
                "monthlyQuotaPerUser" to config.monthlyQuotaPerUser.coerceIn(0L, 1000000L),
                "rateLimitPerMinute" to config.rateLimitPerMinute.coerceIn(1L, 600L),
                "maintenanceMode" to config.maintenanceMode,
                "maintenanceMessage" to config.maintenanceMessage.take(300),
                "latestVersionCode" to config.latestVersionCode.coerceAtLeast(1L),
                "latestVersionName" to config.latestVersionName.ifBlank { "1.0" }.take(30),
                "minSupportedVersionCode" to config.minSupportedVersionCode.coerceAtLeast(1L),
                "mandatoryUpdate" to config.mandatoryUpdate,
                "changelog" to config.changelog.take(1000),
                "announcementTitle" to config.announcementTitle.take(120),
                "announcementBody" to config.announcementBody.take(500),
                "announcementActive" to config.announcementActive,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("appConfig").document("global").set(payload).await()
            db.collection("appSettings").document("global").set(
                mapOf(
                    "geminiEnabled" to config.geminiEnabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog(
                action = "UPDATE_GLOBAL_CONFIG",
                target = "appConfig/global",
                details = "GeminiEnabled=${config.geminiEnabled}, Model=${config.activeModel}, Maintenance=${config.maintenanceMode}, EmergencyPause=${config.emergencyPause}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleUserSuspended(targetUid: String, suspended: Boolean): Result<Unit> {
        if (!adminAccessGuard.requireAdminAccess()) {
            return Result.failure(SecurityException("Administrator access denied."))
        }
        val path = "users/$targetUid"
        return try {
            db.collection("users").document(targetUid).update(
                mapOf(
                    "suspended" to suspended,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog(
                action = if (suspended) "SUSPEND_USER" else "UNSUSPEND_USER",
                target = path,
                details = "User suspension set to $suspended"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setUserAdminStatus(targetUid: String, targetEmail: String, makeAdmin: Boolean): Result<Unit> {
        if (!adminAccessGuard.requireAdminAccess()) {
            return Result.failure(SecurityException("Administrator access denied."))
        }
        val path = "users/$targetUid"
        return try {
            db.collection("users").document(targetUid).update(
                mapOf(
                    "admin" to makeAdmin,
                    "role" to if (makeAdmin) "admin" else "user",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            writeAuditLog(
                action = if (makeAdmin) "GRANT_ADMIN_ROLE" else "REVOKE_ADMIN_ROLE",
                target = path,
                details = "Set users/$targetUid.admin=$makeAdmin for $targetEmail"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun recordAdminAuditAction(action: String, target: String, details: String) {
        if (!adminAccessGuard.requireAdminAccess()) return
        writeAuditLog(action = action, target = target, details = details)
    }

    private suspend fun writeAuditLog(action: String, target: String, details: String) {
        val currentUser = auth.currentUser ?: return
        val logId = "audit_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        try {
            db.collection("adminAuditLogs").document(logId).set(
                mapOf(
                    "adminUid" to currentUser.uid,
                    "adminEmail" to (currentUser.email ?: "unknown"),
                    "action" to action.take(120),
                    "target" to target.take(120),
                    "details" to details.take(500),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "adminAuditLogs/$logId")
        }
    }
}
