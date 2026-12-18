package com.example.automation

import android.util.Log
import com.example.database.ReplyHistoryDao
import com.example.database.ReplyHistoryEntity
import com.example.firebase.OperationType
import com.example.firebase.ReplyLogDoc
import com.example.firebase.handleFirestoreError
import com.example.reply.ReplyAttemptStatus
import com.example.reply.ReplyHistoryRecord
import com.example.whatsapp.ApplicationType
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Manages Reply History across Room (instant local cache) and Cloud Firestore
 * (`/users/{uid}/replyLogs/{eventId}`). Sender allowlist/authorization databases
 * have been removed so incoming messages can trigger immediate replies.
 */
class ContactAutomationRepository(
    private val db: FirebaseFirestore,
    private val replyHistoryDao: ReplyHistoryDao,
    private val auth: FirebaseAuth = Firebase.auth
) {

    fun observeReplyHistory(userId: String, limit: Long = 100L): Flow<List<ReplyHistoryRecord>> {
        val path = "users/$userId/replyLogs"
        val cloudFlow: Flow<List<ReplyHistoryRecord>> = db.collection("users")
            .document(userId)
            .collection("replyLogs")
            .orderBy("processedAtMillis", Query.Direction.DESCENDING)
            .limit(limit.coerceIn(20L, 500L))
            .snapshots()
            .map { snap ->
                snap.toObjects(ReplyLogDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .map { it.toDomain() }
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
                Log.w(TAG, "Cloud replyLogs listener fell back to local Room cache", error)
                emit(emptyList())
            }

        val localFlow: Flow<List<ReplyHistoryRecord>> =
            replyHistoryDao.observeAllForUser(userId).map { list -> list.map { it.toDomain() } }

        return combine(cloudFlow, localFlow) { cloudRecords, localRecords ->
            val merged = LinkedHashMap<String, ReplyHistoryRecord>()
            cloudRecords.forEach { rec ->
                val key = rec.eventId.ifBlank { "${rec.applicationType.name}_${rec.processedAtMillis}_${rec.senderIdentifier}" }
                merged[key] = rec
            }
            localRecords.forEach { rec ->
                val key = rec.eventId.ifBlank { "${rec.applicationType.name}_${rec.processedAtMillis}_${rec.senderIdentifier}" }
                if (!merged.containsKey(key)) {
                    merged[key] = rec
                } else {
                    // Prefer SENT/FAILED final outcome over stale PENDING if one is fresher
                    val existing = merged[key]!!
                    if (existing.attemptStatus == ReplyAttemptStatus.PENDING &&
                        rec.attemptStatus != ReplyAttemptStatus.PENDING
                    ) {
                        merged[key] = rec
                    }
                }
            }
            merged.values.sortedByDescending { it.processedAtMillis }
        }
    }

    suspend fun recordReplyHistoryLocal(
        userId: String,
        record: ReplyHistoryRecord
    ): String {
        val eventId = record.eventId.ifBlank {
            "evt_${record.processedAtMillis}_${UUID.randomUUID().toString().take(8)}"
        }
        replyHistoryDao.insert(
            ReplyHistoryEntity(
                eventId = eventId,
                userId = userId,
                applicationType = record.applicationType.name,
                sourcePackage = record.sourcePackage,
                senderDisplayName = record.senderDisplayName,
                senderPhoneNumber = record.senderPhoneNumber.take(40),
                senderIdentifier = record.senderIdentifier,
                incomingPreview = record.incomingPreview.take(240),
                aiResponsePreview = record.aiResponsePreview.take(500),
                bubbleCount = record.bubbleCount.coerceIn(0, 2),
                conditionResult = record.conditionResult,
                attemptStatus = record.attemptStatus.name,
                failureReason = record.failureReason,
                processedAtMillis = record.processedAtMillis,
                isSimulation = record.isSimulation
            )
        )
        return eventId
    }

    suspend fun syncReplyHistoryToCloud(
        userId: String,
        eventId: String,
        record: ReplyHistoryRecord
    ) {
        if (auth.currentUser?.uid != userId) return
        val path = "users/$userId/replyLogs/$eventId"
        try {
            val payload = mapOf(
                "eventId" to eventId.take(120),
                "userId" to userId,
                "applicationType" to record.applicationType.name,
                "sourcePackage" to record.sourcePackage,
                "senderDisplayName" to record.senderDisplayName.ifBlank { "Unknown" }.take(120),
                "senderPhoneNumber" to record.senderPhoneNumber.take(40),
                "senderIdentifier" to record.senderIdentifier.take(200),
                "incomingPreview" to record.incomingPreview.take(240),
                "responsePreview" to record.aiResponsePreview.take(500),
                "bubbleCount" to record.bubbleCount.coerceIn(0, 2),
                "conditionResult" to record.conditionResult.ifBlank { "Processed" }.take(160),
                "attemptStatus" to record.attemptStatus.name,
                "failureReason" to (record.failureReason?.take(240) ?: ""),
                "processedAtMillis" to record.processedAtMillis,
                "isSimulation" to record.isSimulation,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(userId)
                .collection("replyLogs").document(eventId)
                .set(payload).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
        }
    }

    suspend fun recordReplyHistory(
        userId: String,
        record: ReplyHistoryRecord,
        syncToCloud: Boolean = true
    ) {
        val eventId = recordReplyHistoryLocal(userId, record)
        if (syncToCloud) {
            syncReplyHistoryToCloud(userId, eventId, record)
        }
    }

    suspend fun deleteReplyHistoryRecord(userId: String, record: ReplyHistoryRecord): Result<Unit> {
        return try {
            if (record.id > 0L) {
                replyHistoryDao.deleteById(userId, record.id)
            }
            if (record.eventId.isNotBlank()) {
                replyHistoryDao.deleteByEventId(userId, record.eventId)
                if (auth.currentUser?.uid == userId) {
                    db.collection("users").document(userId)
                        .collection("replyLogs").document(record.eventId)
                        .delete()
                        .await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$userId/replyLogs/${record.eventId}")
            Result.failure(e)
        }
    }

    suspend fun clearReplyHistory(userId: String, appType: ApplicationType? = null): Result<Unit> {
        return try {
            if (appType == null) {
                replyHistoryDao.clearForUser(userId)
            } else {
                replyHistoryDao.clearForAppType(userId, appType.name)
            }

            if (auth.currentUser?.uid == userId) {
                val logsRef = db.collection("users").document(userId).collection("replyLogs")
                val query = if (appType != null) {
                    logsRef.whereEqualTo("applicationType", appType.name)
                } else {
                    logsRef
                }
                val docs = query.get().await().documents
                for (chunk in docs.chunked(400)) {
                    val batch = db.batch()
                    chunk.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$userId/replyLogs")
            Result.failure(e)
        }
    }

    private fun ReplyHistoryEntity.toDomain(): ReplyHistoryRecord {
        return ReplyHistoryRecord(
            id = id,
            eventId = eventId,
            applicationType = ApplicationType.fromPackageName(sourcePackage) ?: ApplicationType.WHATSAPP_MESSENGER,
            sourcePackage = sourcePackage,
            senderDisplayName = senderDisplayName,
            senderPhoneNumber = senderPhoneNumber,
            senderIdentifier = senderIdentifier,
            incomingPreview = incomingPreview,
            aiResponsePreview = aiResponsePreview,
            bubbleCount = bubbleCount.coerceIn(0, 2),
            conditionResult = conditionResult,
            attemptStatus = ReplyAttemptStatus.fromRaw(attemptStatus),
            failureReason = failureReason,
            processedAtMillis = processedAtMillis,
            isSimulation = isSimulation
        )
    }

    private fun ReplyLogDoc.toDomain(): ReplyHistoryRecord {
        val resolvedApp = ApplicationType.fromPackageName(sourcePackage)
            ?: if (applicationType == ApplicationType.WHATSAPP_BUSINESS.name) {
                ApplicationType.WHATSAPP_BUSINESS
            } else {
                ApplicationType.WHATSAPP_MESSENGER
            }
        return ReplyHistoryRecord(
            id = (eventId.ifBlank { id }).hashCode().toLong(),
            eventId = eventId.ifBlank { id },
            applicationType = resolvedApp,
            sourcePackage = sourcePackage.ifBlank { resolvedApp.packageName },
            senderDisplayName = senderDisplayName.ifBlank { "Unknown" },
            senderPhoneNumber = senderPhoneNumber,
            senderIdentifier = senderIdentifier,
            incomingPreview = incomingPreview,
            aiResponsePreview = responsePreview,
            bubbleCount = bubbleCount.coerceIn(0, 2),
            conditionResult = conditionResult,
            attemptStatus = ReplyAttemptStatus.fromRaw(attemptStatus),
            failureReason = failureReason.takeIf { it.isNotBlank() },
            processedAtMillis = processedAtMillis,
            isSimulation = isSimulation
        )
    }

    private companion object {
        const val TAG = "ContactAutoRepo"
    }
}
