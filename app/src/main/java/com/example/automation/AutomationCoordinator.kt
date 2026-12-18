package com.example.automation

import android.content.Context
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.ai.AiPersonality
import com.example.ai.AiReplyRequest
import com.example.ai.AiReplyResult
import com.example.ai.GeminiReplyEngine
import com.example.ai.PersonalGeminiCredentialStore
import com.example.ai.ReplyLength
import com.example.database.LocalPreferencesStore
import com.example.database.ProcessingState
import com.example.firebase.GlobalAdminConfig
import com.example.firebase.UserProfile
import com.example.firebase.WhatsAppAppConfigDoc
import com.example.network.NetworkMonitor
import com.example.notification.DuplicateMessageManager
import com.example.notification.NotificationParser
import com.example.reply.AppAutomationPolicy
import com.example.reply.ConditionCheckInput
import com.example.reply.ConditionEvaluationResult
import com.example.reply.GlobalAutomationPolicy
import com.example.reply.NotificationReplyManager
import com.example.reply.ReplyAttemptStatus
import com.example.reply.ReplyConditionEngine
import com.example.reply.ReplyHistoryRecord
import com.example.reply.ReplySubmissionResult
import com.example.reply.ReplyTarget
import com.example.sender.IdentityConfidence
import com.example.sender.SenderIdentity
import com.example.whatsapp.ApplicationType
import com.example.whatsapp.WhatsAppPackageManager
import com.example.whatsapp.WhatsAppPackageRegistry
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.util.concurrent.ConcurrentHashMap

data class LiveProcessingSnapshot(
    val messengerStatus: String = "Idle",
    val businessStatus: String = "Idle",
    val isProcessingAi: Boolean = false
)

class AutomationCoordinator(
    private val context: Context,
    private val packageManager: WhatsAppPackageManager,
    private val notificationParser: NotificationParser,
    private val duplicateManager: DuplicateMessageManager,
    private val conditionEngine: ReplyConditionEngine,
    private val geminiEngine: GeminiReplyEngine,
    private val replyManager: NotificationReplyManager,
    private val appRepo: WhatsAppApplicationRepository,
    private val contactRepo: ContactAutomationRepository,
    private val prefsStore: LocalPreferencesStore,
    private val personalGeminiStore: PersonalGeminiCredentialStore,
    private val networkMonitor: NetworkMonitor
) {
    // Application-scoped supervisor ensures background & screen-off operation survives Activity closes
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Active notification reply targets keyed strictly by StatusBarNotification.key
    private val activeReplyTargets = ConcurrentHashMap<String, ReplyTarget>()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    private val _liveProcessing = MutableStateFlow(LiveProcessingSnapshot())
    val liveProcessing: StateFlow<LiveProcessingSnapshot> = _liveProcessing.asStateFlow()

    fun setListenerConnected(connected: Boolean) {
        _listenerConnected.value = connected
    }

    fun onNotificationRemoved(notificationKey: String?) {
        if (notificationKey.isNullOrBlank()) return
        activeReplyTargets.remove(notificationKey)
    }

    fun clearAllActiveTargets() {
        activeReplyTargets.clear()
    }

    fun handleIncomingNotification(
        sbn: StatusBarNotification,
        isNotificationAccessGranted: Boolean
    ) {
        val pkg = sbn.packageName ?: return
        if (!WhatsAppPackageRegistry.isSupportedPackage(pkg)) return

        val parsed = notificationParser.parse(sbn) ?: return
        val target = parsed.replyTarget
        if (target != null) {
            activeReplyTargets[parsed.notificationKey] = target
        }

        scope.launch {
            processNotificationInstant(
                parsed = parsed,
                isNotificationAccessGranted = isNotificationAccessGranted
            )
        }
    }

    private suspend fun processNotificationInstant(
        parsed: com.example.notification.ParsedNotification,
        isNotificationAccessGranted: Boolean
    ) {
        // Read cached configuration in-memory/DataStore — ZERO blocking network calls before replying
        val prefs = prefsStore.getInstantSnapshot()
        val uid = Firebase.auth.currentUser?.uid ?: prefs.activeUserId
        if (uid.isBlank()) {
            Log.w(TAG, "No active user session; skipping notification from ${parsed.sourcePackage}")
            return
        }

        // Prevent duplicate replies for the exact same notification event without blocking new incoming messages
        val acquired = duplicateManager.tryAcquireProcessingSlot(
            fingerprint = parsed.processingFingerprint,
            sourcePackage = parsed.sourcePackage,
            notificationKey = parsed.notificationKey,
            senderIdentifier = parsed.senderIdentity.availableSenderIdentifier
        )
        if (!acquired) {
            return
        }

        val appType = parsed.applicationType
        val isBusiness = appType == ApplicationType.WHATSAPP_BUSINESS
        val appEnabled = if (isBusiness) prefs.businessEnabled else prefs.messengerEnabled
        val savedReplyMessage = if (isBusiness) prefs.businessAutoReplyMessage else prefs.messengerAutoReplyMessage
        val useGeminiAi = if (isBusiness) prefs.businessUseGeminiAi else prefs.messengerUseGeminiAi
        val groupReplyEnabled = if (isBusiness) prefs.businessGroupReplyEnabled else prefs.messengerGroupReplyEnabled
        val hasPersonalGemini = personalGeminiStore.getPublicStatus(uid).isReadyForUse

        val checkInput = ConditionCheckInput(
            sourcePackage = parsed.sourcePackage,
            applicationType = appType,
            masterAutoReplyEnabled = prefs.masterAutoReplyEnabled,
            aiConsentAccepted = prefs.aiConsentAccepted,
            hasPersonalGeminiConfig = hasPersonalGemini,
            userSuspended = prefs.userSuspended,
            notificationPermissionGranted = isNotificationAccessGranted,
            isNetworkAvailable = networkMonitor.isCurrentlyOnline(),
            appPolicy = AppAutomationPolicy(
                applicationType = appType,
                installed = packageManager.isPackageInstalled(parsed.sourcePackage),
                autoReplyEnabled = appEnabled,
                autoReplyMessage = savedReplyMessage,
                useGeminiAi = useGeminiAi,
                groupReplyEnabled = groupReplyEnabled
            ),
            globalPolicy = GlobalAutomationPolicy(
                geminiEnabled = prefs.adminGeminiEnabled,
                globalAutomationEnabled = prefs.globalAutomationEnabled,
                messengerFeatureEnabled = prefs.messengerFeatureEnabled,
                businessFeatureEnabled = prefs.businessFeatureEnabled,
                emergencyPause = prefs.emergencyPause,
                maintenanceMode = prefs.maintenanceMode
            ),
            senderIdentity = parsed.senderIdentity,
            messageText = parsed.messageText,
            isDuplicate = false,
            replyTarget = parsed.replyTarget
        )

        val now = System.currentTimeMillis()
        val phoneFormatted = parsed.senderIdentity.normalizedPhoneNumber?.let { "+$it" }.orEmpty()

        try {
            when (val eval = conditionEngine.evaluate(checkInput)) {
                is ConditionEvaluationResult.Denied -> {
                    val state = if (eval.isProcessingError || eval.isPendingRetry) {
                        ProcessingState.FAILED
                    } else {
                        ProcessingState.IGNORED
                    }
                    duplicateManager.updateState(parsed.processingFingerprint, state)

                    if (prefs.masterAutoReplyEnabled && appEnabled && (eval.isProcessingError || eval.isPendingRetry)) {
                        val status = if (eval.isPendingRetry) ReplyAttemptStatus.PENDING else ReplyAttemptStatus.FAILED
                        updateAppLiveStatus(appType, "${status.label}: ${eval.reason}")
                        prefsStore.recordProcessingTelemetry(now, appType.displayName, status.label, eval.reason)
                        val record = ReplyHistoryRecord(
                            applicationType = appType,
                            sourcePackage = parsed.sourcePackage,
                            senderDisplayName = parsed.senderIdentity.senderDisplayName,
                            senderPhoneNumber = phoneFormatted,
                            senderIdentifier = parsed.senderIdentity.availableSenderIdentifier,
                            incomingPreview = parsed.messageText,
                            aiResponsePreview = "",
                            bubbleCount = 0,
                            conditionResult = eval.reason,
                            attemptStatus = status,
                            failureReason = eval.reason,
                            processedAtMillis = now
                        )
                        persistHistoryAsync(uid, record)
                    } else {
                        updateAppLiveStatus(appType, "Skipped: ${eval.reason}")
                    }
                    return
                }

                ConditionEvaluationResult.EligibleFixedReply -> {
                    updateAppLiveStatus(appType, "Sending instant reply...")
                    val fixedBubbles = listOf(savedReplyMessage.trim())
                    duplicateManager.saveReplyReady(parsed.processingFingerprint, fixedBubbles)
                    submitAndRecordReplies(
                        uid = uid,
                        parsed = parsed,
                        phoneFormatted = phoneFormatted,
                        replies = fixedBubbles,
                        conditionTag = "Instant Fixed Auto-Reply"
                    )
                    return
                }

                ConditionEvaluationResult.EligibleAiReply -> {
                    duplicateManager.updateState(parsed.processingFingerprint, ProcessingState.PROCESSING)
                    _liveProcessing.value = _liveProcessing.value.copy(isProcessingAi = true)
                    updateAppLiveStatus(appType, "Generating Gemini AI reply...")

                    val personality = AiPersonality.fromRaw(
                        if (isBusiness) prefs.businessPersonality else prefs.messengerPersonality
                    )
                    val language = (if (isBusiness) prefs.businessLanguage else prefs.messengerLanguage)
                        .ifBlank { "English" }
                    val replyLength = ReplyLength.fromRaw(
                        if (isBusiness) prefs.businessReplyLength else prefs.messengerReplyLength
                    )
                    val customInstructions = if (isBusiness) {
                        prefs.businessCustomInstructions
                    } else {
                        prefs.messengerCustomInstructions
                    }
                    val appSmartCondition = if (isBusiness) {
                        prefs.businessSmartCondition
                    } else {
                        prefs.messengerSmartCondition
                    }
                    val effectiveSmartCondition = appSmartCondition.ifBlank { prefs.smartCondition }

                    val aiResult = geminiEngine.generateReply(
                        AiReplyRequest(
                            userId = uid,
                            applicationType = appType,
                            senderDisplayName = parsed.senderIdentity.senderDisplayName,
                            incomingMessage = parsed.messageText,
                            smartCondition = effectiveSmartCondition,
                            personality = personality,
                            language = language,
                            replyLength = replyLength,
                            customInstructions = customInstructions,
                            conversationContext = parsed.recentMessages,
                            preferredModelName = prefs.activeModel,
                            adminGeminiEnabled = prefs.adminGeminiEnabled
                        )
                    )
                    _liveProcessing.value = _liveProcessing.value.copy(isProcessingAi = false)

                    when (aiResult) {
                        is AiReplyResult.Success -> {
                            val replies = aiResult.replies.take(GeminiReplyEngine.MAX_OUTGOING_REPLIES)
                            duplicateManager.saveReplyReady(parsed.processingFingerprint, replies)
                            submitAndRecordReplies(
                                uid = uid,
                                parsed = parsed,
                                phoneFormatted = phoneFormatted,
                                replies = replies,
                                conditionTag = "${aiResult.providerLabel} (${aiResult.modelUsed})"
                            )
                        }
                        is AiReplyResult.RejectedSafety -> {
                            val errTime = System.currentTimeMillis()
                            duplicateManager.updateState(parsed.processingFingerprint, ProcessingState.IGNORED)
                            updateAppLiveStatus(appType, "FAILED: ${aiResult.reason}")
                            prefsStore.recordProcessingTelemetry(errTime, appType.displayName, "FAILED", aiResult.reason)
                            persistHistoryAsync(
                                uid = uid,
                                record = ReplyHistoryRecord(
                                    applicationType = appType,
                                    sourcePackage = parsed.sourcePackage,
                                    senderDisplayName = parsed.senderIdentity.senderDisplayName,
                                    senderPhoneNumber = phoneFormatted,
                                    senderIdentifier = parsed.senderIdentity.availableSenderIdentifier,
                                    incomingPreview = parsed.messageText,
                                    aiResponsePreview = "",
                                    bubbleCount = 0,
                                    conditionResult = "Safety Guard",
                                    attemptStatus = ReplyAttemptStatus.FAILED,
                                    failureReason = aiResult.reason,
                                    processedAtMillis = errTime
                                )
                            )
                        }
                        is AiReplyResult.Error -> {
                            val errTime = System.currentTimeMillis()
                            duplicateManager.updateState(parsed.processingFingerprint, ProcessingState.FAILED)
                            updateAppLiveStatus(appType, "FAILED: ${aiResult.message}")
                            prefsStore.recordProcessingTelemetry(errTime, appType.displayName, "FAILED", aiResult.message)
                            persistHistoryAsync(
                                uid = uid,
                                record = ReplyHistoryRecord(
                                    applicationType = appType,
                                    sourcePackage = parsed.sourcePackage,
                                    senderDisplayName = parsed.senderIdentity.senderDisplayName,
                                    senderPhoneNumber = phoneFormatted,
                                    senderIdentifier = parsed.senderIdentity.availableSenderIdentifier,
                                    incomingPreview = parsed.messageText,
                                    aiResponsePreview = "",
                                    bubbleCount = 0,
                                    conditionResult = if (aiResult.isConfigMissing) "Personal Gemini required" else "AI generation failed",
                                    attemptStatus = ReplyAttemptStatus.FAILED,
                                    failureReason = aiResult.message,
                                    processedAtMillis = errTime
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            _liveProcessing.value = _liveProcessing.value.copy(isProcessingAi = false)
            throw e
        } catch (e: Exception) {
            _liveProcessing.value = _liveProcessing.value.copy(isProcessingAi = false)
            val errMsg = e.localizedMessage ?: "Unexpected notification processing error."
            Log.e(TAG, "Error processing notification", e)
            duplicateManager.updateState(parsed.processingFingerprint, ProcessingState.FAILED)
            updateAppLiveStatus(appType, "FAILED: $errMsg")
            prefsStore.recordProcessingTelemetry(System.currentTimeMillis(), appType.displayName, "FAILED", errMsg)
            scope.launch {
                appRepo.recordSanitizedErrorLog(category = "WHATSAPP_REPLY", message = errMsg)
            }
        }
    }

    private suspend fun submitAndRecordReplies(
        uid: String,
        parsed: com.example.notification.ParsedNotification,
        phoneFormatted: String,
        replies: List<String>,
        conditionTag: String
    ) {
        val appType = parsed.applicationType
        val cleanReplies = replies.map { it.trim() }.filter { it.isNotEmpty() }.take(GeminiReplyEngine.MAX_OUTGOING_REPLIES)
        if (cleanReplies.isEmpty()) {
            duplicateManager.updateState(parsed.processingFingerprint, ProcessingState.FAILED)
            return
        }

        val target = activeReplyTargets[parsed.notificationKey]
        if (target == null) {
            val now = System.currentTimeMillis()
            val reason = "Original notification was removed before reply submission."
            duplicateManager.updateState(parsed.processingFingerprint, ProcessingState.FAILED)
            updateAppLiveStatus(appType, "FAILED: $reason")
            prefsStore.recordProcessingTelemetry(now, appType.displayName, "FAILED", reason)
            persistHistoryAsync(
                uid = uid,
                record = ReplyHistoryRecord(
                    applicationType = appType,
                    sourcePackage = parsed.sourcePackage,
                    senderDisplayName = parsed.senderIdentity.senderDisplayName,
                    senderPhoneNumber = phoneFormatted,
                    senderIdentifier = parsed.senderIdentity.availableSenderIdentifier,
                    incomingPreview = parsed.messageText,
                    aiResponsePreview = cleanReplies.joinToString("\n"),
                    bubbleCount = 0,
                    conditionResult = conditionTag,
                    attemptStatus = ReplyAttemptStatus.FAILED,
                    failureReason = reason,
                    processedAtMillis = now
                )
            )
            return
        }

        val sentTexts = ArrayList<String>(cleanReplies.size)
        var failureReason: String? = null

        for ((index, bubbleText) in cleanReplies.withIndex()) {
            if (index > 0) {
                // Cooperative coroutine yield before second bubble without adding artificial waiting
                yield()
            }
            val submission = replyManager.submitReply(
                target = target,
                expectedSender = parsed.senderIdentity,
                replyText = bubbleText,
                isNotificationStillActive = { key -> activeReplyTargets.containsKey(key) }
            )
            when (submission) {
                ReplySubmissionResult.Sent -> {
                    sentTexts.add(bubbleText)
                }
                is ReplySubmissionResult.Rejected -> {
                    failureReason = if (sentTexts.isEmpty()) {
                        submission.reason
                    } else {
                        "Sent ${sentTexts.size} of ${cleanReplies.size} replies: ${submission.reason}"
                    }
                    break
                }
            }
        }

        val now = System.currentTimeMillis()
        if (sentTexts.size == cleanReplies.size) {
            // Only mark SENT after RemoteInput + PendingIntent executes cleanly for all planned bubbles
            duplicateManager.updateState(parsed.processingFingerprint, ProcessingState.SENT)
            val statusMsg = if (sentTexts.size == 2) {
                "SENT (2 replies) to ${parsed.senderIdentity.senderDisplayName}"
            } else {
                "SENT to ${parsed.senderIdentity.senderDisplayName}"
            }
            updateAppLiveStatus(appType, statusMsg)
            prefsStore.recordProcessingTelemetry(now, appType.displayName, "SENT", null)
            persistHistoryAsync(
                uid = uid,
                record = ReplyHistoryRecord(
                    applicationType = appType,
                    sourcePackage = parsed.sourcePackage,
                    senderDisplayName = parsed.senderIdentity.senderDisplayName,
                    senderPhoneNumber = phoneFormatted,
                    senderIdentifier = parsed.senderIdentity.availableSenderIdentifier,
                    incomingPreview = parsed.messageText,
                    aiResponsePreview = sentTexts.joinToString("\n"),
                    bubbleCount = sentTexts.size,
                    conditionResult = conditionTag,
                    attemptStatus = ReplyAttemptStatus.SENT,
                    failureReason = null,
                    processedAtMillis = now
                ),
                incrementUsage = true
            )
        } else {
            val err = failureReason ?: "Reply submission failed."
            duplicateManager.updateState(parsed.processingFingerprint, ProcessingState.FAILED)
            updateAppLiveStatus(appType, "FAILED: $err")
            prefsStore.recordProcessingTelemetry(now, appType.displayName, "FAILED", err)
            persistHistoryAsync(
                uid = uid,
                record = ReplyHistoryRecord(
                    applicationType = appType,
                    sourcePackage = parsed.sourcePackage,
                    senderDisplayName = parsed.senderIdentity.senderDisplayName,
                    senderPhoneNumber = phoneFormatted,
                    senderIdentifier = parsed.senderIdentity.availableSenderIdentifier,
                    incomingPreview = parsed.messageText,
                    aiResponsePreview = sentTexts.joinToString("\n").ifBlank { cleanReplies.joinToString("\n") },
                    bubbleCount = sentTexts.size,
                    conditionResult = conditionTag,
                    attemptStatus = ReplyAttemptStatus.FAILED,
                    failureReason = err,
                    processedAtMillis = now
                ),
                incrementUsage = sentTexts.isNotEmpty()
            )
            scope.launch {
                appRepo.recordSanitizedErrorLog(
                    category = "WHATSAPP_REPLY",
                    message = "${appType.displayName} reply FAILED: $err"
                )
            }
        }
    }

    private suspend fun persistHistoryAsync(
        uid: String,
        record: ReplyHistoryRecord,
        incrementUsage: Boolean = false
    ) {
        val eventId = contactRepo.recordReplyHistoryLocal(uid, record)
        // Fire-and-forget cloud sync so instant reply never blocks on Firestore
        scope.launch {
            contactRepo.syncReplyHistoryToCloud(uid, eventId, record)
            if (incrementUsage) {
                appRepo.incrementUsageCounters()
            }
        }
    }

    private fun updateAppLiveStatus(appType: ApplicationType, statusText: String) {
        _liveProcessing.value = if (appType == ApplicationType.WHATSAPP_BUSINESS) {
            _liveProcessing.value.copy(businessStatus = statusText)
        } else {
            _liveProcessing.value.copy(messengerStatus = statusText)
        }
    }

    /**
     * Dry-run AI & configuration preview for testing Gemini responses without sending any live WhatsApp message.
     */
    suspend fun runInteractiveSimulation(
        userId: String,
        appType: ApplicationType,
        senderName: String,
        incomingMessage: String,
        isGroup: Boolean,
        appConfigDoc: WhatsAppAppConfigDoc?,
        globalConfig: GlobalAdminConfig,
        userProfile: UserProfile?
    ): SimulationResult {
        val now = System.currentTimeMillis()
        val cleanName = senderName.trim().ifEmpty { "Test Contact" }
        val syntheticSender = SenderIdentity(
            sourcePackage = appType.packageName,
            applicationType = appType,
            senderDisplayName = cleanName,
            conversationTitle = cleanName,
            availableSenderIdentifier = "${appType.configDocId}_sim_${cleanName.lowercase().hashCode()}",
            notificationKey = "sim|${appType.packageName}|$now",
            notificationTimestamp = now,
            groupConversation = isGroup,
            identityConfidence = if (isGroup) IdentityConfidence.MEDIUM else IdentityConfidence.HIGH
        )

        val personality = AiPersonality.fromRaw(appConfigDoc?.defaultPersonality)
        val language = appConfigDoc?.defaultLanguage?.takeIf { it.isNotBlank() } ?: "English"
        val replyLength = ReplyLength.fromRaw(appConfigDoc?.defaultReplyLength)
        val customInstructions = appConfigDoc?.customInstructions.orEmpty()
        val prefs = prefsStore.getInstantSnapshot()
        val effectiveSmartCondition = appConfigDoc?.smartCondition?.takeIf { it.isNotBlank() }
            ?: userProfile?.smartCondition?.takeIf { it.isNotBlank() }
            ?: prefs.smartCondition

        if (!networkMonitor.isCurrentlyOnline()) {
            val reason = "Internet unavailable — connect to the internet to test Gemini AI."
            contactRepo.recordReplyHistory(
                userId = userId,
                record = ReplyHistoryRecord(
                    applicationType = appType,
                    sourcePackage = appType.packageName,
                    senderDisplayName = "$cleanName (Dry Run)",
                    senderIdentifier = syntheticSender.availableSenderIdentifier,
                    incomingPreview = incomingMessage,
                    aiResponsePreview = "",
                    bubbleCount = 0,
                    conditionResult = "Network check failed",
                    attemptStatus = ReplyAttemptStatus.FAILED,
                    failureReason = reason,
                    processedAtMillis = now,
                    isSimulation = true
                ),
                syncToCloud = true
            )
            return SimulationResult(
                statusLabel = "Internet unavailable",
                conditionSummary = reason,
                generatedReply = null,
                isSuccess = false,
                isRetryable = true
            )
        }

        if (!globalConfig.geminiEnabled && !personalGeminiStore.getPublicStatus(userId).isReadyForUse) {
            val reason = "Configure Your Gemini API to Continue AI Auto-Reply."
            contactRepo.recordReplyHistory(
                userId = userId,
                record = ReplyHistoryRecord(
                    applicationType = appType,
                    sourcePackage = appType.packageName,
                    senderDisplayName = "$cleanName (Dry Run)",
                    senderIdentifier = syntheticSender.availableSenderIdentifier,
                    incomingPreview = incomingMessage,
                    aiResponsePreview = "",
                    bubbleCount = 0,
                    conditionResult = "Personal Gemini required",
                    attemptStatus = ReplyAttemptStatus.FAILED,
                    failureReason = reason,
                    processedAtMillis = now,
                    isSimulation = true
                ),
                syncToCloud = true
            )
            return SimulationResult(
                statusLabel = "Personal Gemini not configured",
                conditionSummary = reason,
                generatedReply = null,
                isSuccess = false,
                isRetryable = false
            )
        }

        if (globalConfig.geminiEnabled && userProfile != null && userProfile.dailyRequestsUsed >= globalConfig.dailyQuotaPerUser) {
            val reason = "Daily AI request quota reached."
            contactRepo.recordReplyHistory(
                userId = userId,
                record = ReplyHistoryRecord(
                    applicationType = appType,
                    sourcePackage = appType.packageName,
                    senderDisplayName = "$cleanName (Dry Run)",
                    senderIdentifier = syntheticSender.availableSenderIdentifier,
                    incomingPreview = incomingMessage,
                    aiResponsePreview = "",
                    bubbleCount = 0,
                    conditionResult = "Quota limit",
                    attemptStatus = ReplyAttemptStatus.FAILED,
                    failureReason = reason,
                    processedAtMillis = now,
                    isSimulation = true
                ),
                syncToCloud = true
            )
            return SimulationResult(
                statusLabel = "Quota reached",
                conditionSummary = reason,
                generatedReply = null,
                isSuccess = false,
                isRetryable = false
            )
        }

        val aiResult = geminiEngine.generateReply(
            AiReplyRequest(
                userId = userId,
                applicationType = appType,
                senderDisplayName = syntheticSender.senderDisplayName,
                incomingMessage = incomingMessage,
                smartCondition = effectiveSmartCondition,
                personality = personality,
                language = language,
                replyLength = replyLength,
                customInstructions = customInstructions,
                preferredModelName = globalConfig.activeModel,
                adminGeminiEnabled = globalConfig.geminiEnabled
            )
        )

        return when (aiResult) {
            is AiReplyResult.Success -> {
                if (globalConfig.geminiEnabled) {
                    appRepo.incrementUsageCounters()
                }
                contactRepo.recordReplyHistory(
                    userId = userId,
                    record = ReplyHistoryRecord(
                        applicationType = appType,
                        sourcePackage = appType.packageName,
                        senderDisplayName = "$cleanName (Dry Run)",
                        senderIdentifier = syntheticSender.availableSenderIdentifier,
                        incomingPreview = incomingMessage,
                        aiResponsePreview = aiResult.replyText,
                        bubbleCount = aiResult.replies.size,
                        conditionResult = "Dry-run preview (${aiResult.providerLabel} • ${aiResult.modelUsed})",
                        attemptStatus = ReplyAttemptStatus.SENT,
                        failureReason = null,
                        processedAtMillis = System.currentTimeMillis(),
                        isSimulation = true
                    ),
                    syncToCloud = true
                )
                SimulationResult(
                    statusLabel = "${aiResult.replies.size} bubble${if (aiResult.replies.size == 1) "" else "s"} generated (${aiResult.providerLabel})",
                    conditionSummary = buildString {
                        append("Package: ${appType.displayName} • Personality: ${personality.displayName} • Language: $language")
                        if (effectiveSmartCondition.isNotBlank()) {
                            append(" • Situation active")
                        }
                    },
                    generatedReply = aiResult.replyText,
                    generatedReplies = aiResult.replies,
                    isSuccess = true
                )
            }
            is AiReplyResult.RejectedSafety -> {
                contactRepo.recordReplyHistory(
                    userId = userId,
                    record = ReplyHistoryRecord(
                        applicationType = appType,
                        sourcePackage = appType.packageName,
                        senderDisplayName = "$cleanName (Dry Run)",
                        senderIdentifier = syntheticSender.availableSenderIdentifier,
                        incomingPreview = incomingMessage,
                        aiResponsePreview = "",
                        bubbleCount = 0,
                        conditionResult = "Safety guard triggered",
                        attemptStatus = ReplyAttemptStatus.FAILED,
                        failureReason = aiResult.reason,
                        processedAtMillis = System.currentTimeMillis(),
                        isSimulation = true
                    ),
                    syncToCloud = true
                )
                SimulationResult(
                    statusLabel = "Blocked by safety guard",
                    conditionSummary = aiResult.reason,
                    generatedReply = null,
                    isSuccess = false,
                    isRetryable = false
                )
            }
            is AiReplyResult.Error -> {
                contactRepo.recordReplyHistory(
                    userId = userId,
                    record = ReplyHistoryRecord(
                        applicationType = appType,
                        sourcePackage = appType.packageName,
                        senderDisplayName = "$cleanName (Dry Run)",
                        senderIdentifier = syntheticSender.availableSenderIdentifier,
                        incomingPreview = incomingMessage,
                        aiResponsePreview = "",
                        bubbleCount = 0,
                        conditionResult = "AI generation failed",
                        attemptStatus = ReplyAttemptStatus.FAILED,
                        failureReason = aiResult.message,
                        processedAtMillis = System.currentTimeMillis(),
                        isSimulation = true
                    ),
                    syncToCloud = true
                )
                SimulationResult(
                    statusLabel = if (aiResult.isAppCheckError) "App Check verification error" else "AI service error",
                    conditionSummary = aiResult.message,
                    generatedReply = null,
                    isSuccess = false,
                    isRetryable = aiResult.isRetryable
                )
            }
        }
    }

    private companion object {
        const val TAG = "AutomationCoordinator"
    }
}

data class SimulationResult(
    val statusLabel: String,
    val conditionSummary: String,
    val generatedReply: String?,
    val generatedReplies: List<String> = emptyList(),
    val isSuccess: Boolean,
    val isRetryable: Boolean = false
)
