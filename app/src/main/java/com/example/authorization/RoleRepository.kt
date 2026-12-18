package com.example.authorization

import android.util.Log
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

enum class UserRole {
    USER,
    ADMIN
}

/**
 * Pure role evaluator extracted for deterministic verification & testing.
 */
object RoleEvaluator {
    fun evaluateAdminFlag(documentExists: Boolean, adminField: Any?): UserRole {
        if (!documentExists) return UserRole.USER
        return if (adminField == true) UserRole.ADMIN else UserRole.USER
    }
}

class RoleRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val lastResolvedRoleByUid = MutableStateFlow<Pair<String, UserRole>?>(null)

    fun clearCachedRole() {
        lastResolvedRoleByUid.value = null
    }

    /**
     * Real-time Firestore listener on `users/{userId}` checking boolean `admin == true`.
     * Missing doc, missing field, false value, or any error strictly resolves to UserRole.USER.
     */
    fun observeVerifiedRole(userId: String): Flow<UserRole> {
        if (userId.isBlank()) {
            return kotlinx.coroutines.flow.flowOf(UserRole.USER)
        }
        val path = "users/$userId"
        return db.collection("users").document(userId)
            .snapshots()
            .map { snapshot ->
                val activeUid = auth.currentUser?.uid
                if (activeUid != userId) {
                    UserRole.USER
                } else {
                    val role = RoleEvaluator.evaluateAdminFlag(
                        documentExists = snapshot.exists(),
                        adminField = snapshot.get("admin")
                    )
                    lastResolvedRoleByUid.value = userId to role
                    role
                }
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
                emit(UserRole.USER)
            }
    }

    /**
     * Authorizes admin privilege strictly using Firestore `users/{uid}.admin == true`.
     * Never trusts hardcoded email addresses or local client-only overrides.
     */
    suspend fun resolveVerifiedRole(forceRefreshToken: Boolean = false): UserRole {
        val currentUser = auth.currentUser ?: run {
            clearCachedRole()
            return UserRole.USER
        }
        val uid = currentUser.uid
        val path = "users/$uid"

        return try {
            if (forceRefreshToken) {
                currentUser.getIdToken(true).await()
            }
            val userDoc = db.collection("users").document(uid).get().await()
            val role = RoleEvaluator.evaluateAdminFlag(
                documentExists = userDoc.exists(),
                adminField = userDoc.get("admin")
            )
            lastResolvedRoleByUid.value = uid to role
            role
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Log.w(TAG, "Admin check failed for uid=$uid; treating as ordinary USER", e)
            UserRole.USER
        }
    }

    companion object {
        private const val TAG = "RoleRepository"
    }
}

class AdminAccessGuard(private val roleRepository: RoleRepository) {
    suspend fun requireAdminAccess(): Boolean =
        roleRepository.resolveVerifiedRole(forceRefreshToken = true) == UserRole.ADMIN
}
