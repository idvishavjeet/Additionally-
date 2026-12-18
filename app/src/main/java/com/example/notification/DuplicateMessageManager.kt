package com.example.notification

import com.example.database.MessageProcessingDao
import com.example.database.MessageProcessingEntity
import com.example.database.ProcessingState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DuplicateMessageManager(
    private val dao: MessageProcessingDao
) {
    private val guardMutex = Mutex()
    private val inFlightFingerprints = LinkedHashSet<String>()

    suspend fun tryAcquireProcessingSlot(
        fingerprint: String,
        sourcePackage: String,
        notificationKey: String,
        senderIdentifier: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        return guardMutex.withLock {
            if (inFlightFingerprints.contains(fingerprint)) {
                return@withLock false
            }
            val existing = dao.getByFingerprint(fingerprint)
            if (existing != null) {
                val withinRetention = (nowMillis - existing.updatedAtMillis) < DUPLICATE_RETENTION_MS
                if (withinRetention) {
                    return@withLock false
                }
            }
            if (inFlightFingerprints.size >= MAX_IN_FLIGHT_CACHE) {
                val first = inFlightFingerprints.firstOrNull()
                if (first != null) inFlightFingerprints.remove(first)
            }
            inFlightFingerprints.add(fingerprint)
            dao.upsert(
                MessageProcessingEntity(
                    fingerprint = fingerprint,
                    sourcePackage = sourcePackage,
                    notificationKey = notificationKey,
                    senderIdentifier = senderIdentifier,
                    state = ProcessingState.RECEIVED.name,
                    generatedReplies = "",
                    bubbleCount = 0,
                    createdAtMillis = nowMillis,
                    updatedAtMillis = nowMillis
                )
            )
            true
        }
    }

    suspend fun saveReplyReady(
        fingerprint: String,
        replies: List<String>,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val joined = replies.joinToString("\n").take(1000)
        dao.updateReplyPayload(
            fingerprint = fingerprint,
            state = ProcessingState.REPLY_READY.name,
            generatedReplies = joined,
            bubbleCount = replies.size,
            updatedAt = nowMillis
        )
    }

    suspend fun updateState(
        fingerprint: String,
        state: ProcessingState,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        dao.updateState(fingerprint, state.name, nowMillis)
        if (state in TERMINAL_STATES) {
            guardMutex.withLock {
                inFlightFingerprints.remove(fingerprint)
            }
        }
    }

    suspend fun cleanupExpired(nowMillis: Long = System.currentTimeMillis()) {
        dao.pruneOlderThan(nowMillis - CLEANUP_AGE_MS)
    }

    companion object {
        private const val MAX_IN_FLIGHT_CACHE = 256
        private const val DUPLICATE_RETENTION_MS = 10 * 60 * 1000L
        private const val CLEANUP_AGE_MS = 24 * 60 * 60 * 1000L
        private val TERMINAL_STATES = setOf(
            ProcessingState.IGNORED,
            ProcessingState.SENT,
            ProcessingState.FAILED
        )
    }
}
