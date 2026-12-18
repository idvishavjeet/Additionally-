package com.example

import com.example.ai.AiPersonality
import com.example.ai.AiReplyRequest
import com.example.ai.GeminiReplyEngine
import com.example.ai.PersonalGeminiDefaults
import com.example.ai.ReplyLength
import com.example.ai.SensitiveContentDetector
import com.example.authorization.RoleEvaluator
import com.example.authorization.UserRole
import com.example.notification.NotificationParser
import com.example.reply.AppAutomationPolicy
import com.example.reply.ConditionCheckInput
import com.example.reply.ConditionEvaluationResult
import com.example.reply.GlobalAutomationPolicy
import com.example.reply.ReplyAttemptStatus
import com.example.reply.ReplyConditionEngine
import com.example.reply.ReplyTarget
import com.example.reply.ReplyTargetValidator
import com.example.reply.TargetValidationResult
import com.example.sender.IdentityConfidence
import com.example.sender.PhoneNumberNormalizer
import com.example.sender.SenderIdentity
import com.example.sender.SenderIdentityResolver
import com.example.whatsapp.ApplicationType
import com.example.whatsapp.WhatsAppPackageRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WhatsAppPackageAndConditionTest {

    private val resolver = SenderIdentityResolver()
    private val validator = ReplyTargetValidator()
    private val detector = SensitiveContentDetector()
    private val conditionEngine = ReplyConditionEngine(detector, validator)

    private fun buildSender(
        appType: ApplicationType = ApplicationType.WHATSAPP_MESSENGER,
        name: String = "Aarav",
        key: String = "0|${appType.packageName}|10|tag|1000",
        group: Boolean = false,
        confidence: IdentityConfidence = IdentityConfidence.HIGH
    ): SenderIdentity {
        val resolved = resolver.resolve(
            sourcePackage = appType.packageName,
            applicationType = appType,
            notificationKey = key,
            notificationTimestamp = 1_700_000_000_000L,
            rawTitle = name,
            messagingSenderName = name,
            conversationTitle = name,
            shortcutId = "sc_$name",
            groupConversation = group
        )
        return resolved.copy(identityConfidence = confidence)
    }

    private fun buildTarget(
        sender: SenderIdentity,
        hasAction: Boolean = true,
        freeForm: Boolean = true,
        expiresAt: Long = 2_000_000L,
        valid: Boolean = true
    ): ReplyTarget = ReplyTarget(
        sourcePackage = sender.sourcePackage,
        applicationType = sender.applicationType,
        notificationKey = sender.notificationKey,
        notificationIdentity = sender.notificationKey,
        senderIdentity = sender,
        conversationIdentity = sender.senderDisplayName,
        originalPendingIntent = null,
        remoteInput = null,
        replyActionIdentifier = "Reply",
        createdAt = 1_000L,
        expiresAt = expiresAt,
        valid = valid,
        hasReplyActionTarget = hasAction,
        freeFormInputAllowed = freeForm
    )

    private fun basePolicy(
        appType: ApplicationType = ApplicationType.WHATSAPP_MESSENGER,
        installed: Boolean = true,
        autoReply: Boolean = true,
        autoReplyMessage: String = "I am currently unavailable and will reply shortly.",
        useGeminiAi: Boolean = false,
        groupReply: Boolean = false
    ) = AppAutomationPolicy(
        applicationType = appType,
        installed = installed,
        autoReplyEnabled = autoReply,
        autoReplyMessage = autoReplyMessage,
        useGeminiAi = useGeminiAi,
        groupReplyEnabled = groupReply
    )

    @Test
    fun `package registry strictly accepts only WhatsApp Messenger and WhatsApp Business`() {
        assertTrue(WhatsAppPackageRegistry.isSupportedPackage("com.whatsapp"))
        assertTrue(WhatsAppPackageRegistry.isSupportedPackage("com.whatsapp.w4b"))
        assertFalse(WhatsAppPackageRegistry.isSupportedPackage("org.telegram.messenger"))
        assertFalse(WhatsAppPackageRegistry.isSupportedPackage("com.instagram.android"))
        assertFalse(WhatsAppPackageRegistry.isSupportedPackage(null))

        assertEquals(ApplicationType.WHATSAPP_MESSENGER, ApplicationType.fromPackageName("com.whatsapp"))
        assertEquals(ApplicationType.WHATSAPP_BUSINESS, ApplicationType.fromPackageName("com.whatsapp.w4b"))
        assertNull(ApplicationType.fromPackageName("com.unknown.chat"))
    }

    @Test
    fun `sender resolver isolates identical display names across Messenger and Business and extracts phone numbers`() {
        val messengerSender = resolver.resolve(
            sourcePackage = "com.whatsapp",
            applicationType = ApplicationType.WHATSAPP_MESSENGER,
            notificationKey = "key1",
            notificationTimestamp = 100L,
            rawTitle = "Priya",
            messagingSenderName = "Priya",
            conversationTitle = "Priya",
            shortcutId = null,
            groupConversation = false
        )
        val businessSender = resolver.resolve(
            sourcePackage = "com.whatsapp.w4b",
            applicationType = ApplicationType.WHATSAPP_BUSINESS,
            notificationKey = "key2",
            notificationTimestamp = 100L,
            rawTitle = "Priya",
            messagingSenderName = "Priya",
            conversationTitle = "Priya",
            shortcutId = null,
            groupConversation = false
        )
        assertNotEquals(messengerSender.availableSenderIdentifier, businessSender.availableSenderIdentifier)

        val phoneSender = resolver.resolve(
            sourcePackage = "com.whatsapp",
            applicationType = ApplicationType.WHATSAPP_MESSENGER,
            notificationKey = "key_phone",
            notificationTimestamp = 100L,
            rawTitle = "\u202A+91 98765 43210\u202C",
            messagingSenderName = null,
            conversationTitle = null,
            shortcutId = null,
            groupConversation = false
        )
        assertEquals("919876543210", phoneSender.normalizedPhoneNumber)
        assertEquals("919876543210", PhoneNumberNormalizer.extractNormalizedDigits("+91-98765-43210"))
    }

    @Test
    fun `reply target validator blocks cross-sender, cross-package, expired, and removed notification targets`() {
        val senderA = buildSender(ApplicationType.WHATSAPP_MESSENGER, "SenderA", "key_a")
        val senderB = buildSender(ApplicationType.WHATSAPP_MESSENGER, "SenderB", "key_b")
        val senderABusiness = buildSender(ApplicationType.WHATSAPP_BUSINESS, "SenderA", "key_abiz")

        val targetForA = buildTarget(senderA, expiresAt = 10_000L)

        // Exact match with active notification succeeds
        assertEquals(
            TargetValidationResult.Valid,
            validator.validateForSubmission(
                targetForA,
                senderA,
                isNotificationStillActive = { it == "key_a" },
                nowMillis = 5_000L
            )
        )

        // Cross-sender & cross-package blocked
        assertTrue(
            validator.validateForSubmission(targetForA, senderB, isNotificationStillActive = { true }, nowMillis = 5_000L)
                is TargetValidationResult.Rejected
        )
        assertTrue(
            validator.validateForSubmission(targetForA, senderABusiness, isNotificationStillActive = { true }, nowMillis = 5_000L)
                is TargetValidationResult.Rejected
        )

        // Removed notification aborts submission
        assertTrue(
            validator.validateForSubmission(targetForA, senderA, isNotificationStillActive = { false }, nowMillis = 5_000L)
                is TargetValidationResult.Rejected
        )

        // Expired target aborts submission
        assertTrue(
            validator.validateForSubmission(targetForA, senderA, isNotificationStillActive = { true }, nowMillis = 15_000L)
                is TargetValidationResult.Rejected
        )

        // Non-freeform / missing RemoteInput marks unsupported
        val choiceTarget = buildTarget(senderA, freeForm = false, expiresAt = 10_000L)
        val choiceRes = validator.validateForPreparation(choiceTarget, senderA, nowMillis = 5_000L)
        assertTrue(choiceRes is TargetValidationResult.Rejected && choiceRes.unsupportedAction)

        val missingTarget = buildTarget(senderA, hasAction = false, expiresAt = 10_000L)
        val missingRes = validator.validateForPreparation(missingTarget, senderA, nowMillis = 5_000L)
        assertTrue(missingRes is TargetValidationResult.Rejected && missingRes.unsupportedAction)
    }

    @Test
    fun `instant fixed auto-reply has zero cooldown, no allowlist requirement, and works offline`() {
        val unknownSender = buildSender(
            appType = ApplicationType.WHATSAPP_MESSENGER,
            name = "New Stranger Contact",
            key = "k_unknown",
            confidence = IdentityConfidence.HIGH
        )
        val target = buildTarget(unknownSender, expiresAt = 50_000L)

        val fixedInput = ConditionCheckInput(
            sourcePackage = "com.whatsapp",
            applicationType = ApplicationType.WHATSAPP_MESSENGER,
            masterAutoReplyEnabled = true,
            aiConsentAccepted = false,
            userSuspended = false,
            notificationPermissionGranted = true,
            isNetworkAvailable = false, // Offline! Fixed reply MUST still succeed
            appPolicy = basePolicy(useGeminiAi = false),
            globalPolicy = GlobalAutomationPolicy(geminiEnabled = false), // Fixed reply ignores Gemini ON/OFF
            senderIdentity = unknownSender,
            messageText = "Hello! Is anyone available?",
            isDuplicate = false,
            replyTarget = target,
            nowMillis = 10_000L
        )

        // 1. Fixed instant reply is immediately eligible offline & without allowlist or AI consent
        assertEquals(ConditionEvaluationResult.EligibleFixedReply, conditionEngine.evaluate(fixedInput))

        // 2. Second independent message 1ms later is ALSO immediately eligible (zero cooldown!)
        val secondSender = buildSender(ApplicationType.WHATSAPP_MESSENGER, "Another Sender", "k_second")
        val secondInput = fixedInput.copy(
            senderIdentity = secondSender,
            replyTarget = buildTarget(secondSender, expiresAt = 50_000L),
            nowMillis = 10_001L
        )
        assertEquals(ConditionEvaluationResult.EligibleFixedReply, conditionEngine.evaluate(secondInput))

        // 3. Exact duplicate notification fingerprint is still blocked
        val duplicate = conditionEngine.evaluate(fixedInput.copy(isDuplicate = true))
        assertTrue(duplicate is ConditionEvaluationResult.Denied && !duplicate.isProcessingError)

        // 4. WhatsApp Messenger disabled does not affect WhatsApp Business when Business is enabled
        val businessSender = buildSender(ApplicationType.WHATSAPP_BUSINESS, "Client", "k_biz")
        val businessInput = fixedInput.copy(
            sourcePackage = "com.whatsapp.w4b",
            applicationType = ApplicationType.WHATSAPP_BUSINESS,
            appPolicy = basePolicy(appType = ApplicationType.WHATSAPP_BUSINESS, autoReply = true, useGeminiAi = false),
            senderIdentity = businessSender,
            replyTarget = buildTarget(businessSender, expiresAt = 50_000L)
        )
        assertEquals(ConditionEvaluationResult.EligibleFixedReply, conditionEngine.evaluate(businessInput))
    }

    @Test
    fun `gemini ai reply checks consent, Admin OFF personal key requirement, sensitive OTPs, network state, and groups`() {
        val sender = buildSender(ApplicationType.WHATSAPP_BUSINESS, "Rohan", "k_ai")
        val target = buildTarget(sender, expiresAt = 50_000L)

        val aiInput = ConditionCheckInput(
            sourcePackage = "com.whatsapp.w4b",
            applicationType = ApplicationType.WHATSAPP_BUSINESS,
            masterAutoReplyEnabled = true,
            aiConsentAccepted = true,
            hasPersonalGeminiConfig = false,
            userSuspended = false,
            dailyRequestsUsed = 0,
            monthlyRequestsUsed = 0,
            notificationPermissionGranted = true,
            isNetworkAvailable = true,
            appPolicy = basePolicy(appType = ApplicationType.WHATSAPP_BUSINESS, useGeminiAi = true),
            globalPolicy = GlobalAutomationPolicy(geminiEnabled = true),
            senderIdentity = sender,
            messageText = "Can you send your business hours?",
            isDuplicate = false,
            replyTarget = target,
            nowMillis = 10_000L
        )

        // 1. Online AI reply eligible when Admin Gemini is ON
        assertEquals(ConditionEvaluationResult.EligibleAiReply, conditionEngine.evaluate(aiInput))

        // 2. When Admin Gemini is OFF and personal API is NOT configured -> strict denial, NO silent fallback
        val adminOffNoPersonal = conditionEngine.evaluate(
            aiInput.copy(
                globalPolicy = GlobalAutomationPolicy(geminiEnabled = false),
                hasPersonalGeminiConfig = false
            )
        )
        assertTrue(adminOffNoPersonal is ConditionEvaluationResult.Denied && adminOffNoPersonal.isProcessingError)
        assertEquals(
            "Configure Your Gemini API to Continue AI Auto-Reply.",
            (adminOffNoPersonal as ConditionEvaluationResult.Denied).reason
        )

        // 3. When Admin Gemini is OFF and user configured their Personal Gemini API -> EligibleAiReply even if admin daily quota is full
        val adminOffWithPersonal = conditionEngine.evaluate(
            aiInput.copy(
                globalPolicy = GlobalAutomationPolicy(geminiEnabled = false, dailyQuotaPerUser = 0),
                hasPersonalGeminiConfig = true,
                dailyRequestsUsed = 999
            )
        )
        assertEquals(ConditionEvaluationResult.EligibleAiReply, adminOffWithPersonal)

        // 4. Offline AI reply fails cleanly
        val offlineRes = conditionEngine.evaluate(aiInput.copy(isNetworkAvailable = false))
        assertTrue(offlineRes is ConditionEvaluationResult.Denied && offlineRes.isProcessingError)

        // 5. OTP / sensitive message skipped safely
        val otpRes = conditionEngine.evaluate(aiInput.copy(messageText = "Your OTP verification code is 492811"))
        assertTrue(otpRes is ConditionEvaluationResult.Denied)

        // 6. Group chat when groupReplyEnabled = false -> Denied
        val groupSender = buildSender(ApplicationType.WHATSAPP_BUSINESS, "Team", "k_grp", group = true)
        val groupRes = conditionEngine.evaluate(
            aiInput.copy(senderIdentity = groupSender, replyTarget = buildTarget(groupSender, expiresAt = 50_000L))
        )
        assertTrue(groupRes is ConditionEvaluationResult.Denied)

        // 7. Missing AI consent returns PendingRetry
        val noConsentRes = conditionEngine.evaluate(aiInput.copy(aiConsentAccepted = false))
        assertTrue(noConsentRes is ConditionEvaluationResult.Denied && noConsentRes.isPendingRetry)
    }

    @Test
    fun `smart 1 or 2 reply parser enforces max 2 bubbles, strips fences, deduplicates, and preserves single answers`() {
        val singleJson = """{"replies": ["I am outside for urgent work right now and will call you back shortly."]}"""
        assertEquals(
            listOf("I am outside for urgent work right now and will call you back shortly."),
            GeminiReplyEngine.parseSmartReplyBubbles(singleJson)
        )

        val dualFencedJson = """
            ```json
            {
              "replies": [
                "I am travelling right now so calls might break.",
                "I should reach home by evening and will message you."
              ]
            }
            ```
        """.trimIndent()
        assertEquals(
            listOf(
                "I am travelling right now so calls might break.",
                "I should reach home by evening and will message you."
            ),
            GeminiReplyEngine.parseSmartReplyBubbles(dualFencedJson)
        )

        val overMaxJson = """{"replies": ["One", "Two", "Three", "Four"]}"""
        assertEquals(listOf("One", "Two"), GeminiReplyEngine.parseSmartReplyBubbles(overMaxJson))

        val duplicateJson = """{"replies": ["Sorry I am busy right now.", "Sorry I am busy right now."]}"""
        assertEquals(listOf("Sorry I am busy right now."), GeminiReplyEngine.parseSmartReplyBubbles(duplicateJson))

        val plainFallback = "Haan bhai, abhi meeting mein hoon, baad mein call karta hoon."
        assertEquals(listOf(plainFallback), GeminiReplyEngine.parseSmartReplyBubbles(plainFallback))

        assertTrue(GeminiReplyEngine.parseSmartReplyBubbles("   ").isEmpty())
    }

    @Test
    fun `gemini prompt includes saved smart condition and multilingual Hindi Hinglish English instructions`() {
        val engine = GeminiReplyEngine()
        val withCondition = engine.buildPrompt(
            AiReplyRequest(
                userId = "u1",
                applicationType = ApplicationType.WHATSAPP_MESSENGER,
                senderDisplayName = "Karan",
                incomingMessage = "Where are you right now?",
                smartCondition = "I am outside for urgent work.",
                personality = AiPersonality.FRIENDLY,
                language = "English",
                replyLength = ReplyLength.SHORT
            )
        )
        assertTrue(withCondition.contains("I am outside for urgent work."))
        assertTrue(withCondition.contains("without inventing locations, activities, or times"))
        assertTrue(withCondition.contains("Hindi"))
        assertTrue(withCondition.contains("Hinglish"))

        val withoutCondition = engine.buildPrompt(
            AiReplyRequest(
                userId = "u1",
                applicationType = ApplicationType.WHATSAPP_BUSINESS,
                senderDisplayName = "Maya",
                incomingMessage = "Are you open today?",
                smartCondition = "",
                personality = AiPersonality.PROFESSIONAL,
                language = "English",
                replyLength = ReplyLength.SHORT
            )
        )
        assertTrue(withoutCondition.contains("None saved"))
    }

    @Test
    fun `notification parser filters outgoing self messages and system status notifications`() {
        // Outgoing self-message in MessagingStyle (null person)
        assertTrue(
            NotificationParser.isOutgoingOrSystemStatusNotification(
                hasMessagingStyle = true,
                messageHasPerson = false,
                messageAuthorName = null,
                messageAuthorKey = null,
                selfUserName = "Vishwajeet",
                selfUserKey = "self",
                rawTitle = "You",
                messageText = "Okay I will call you"
            )
        )

        // Outgoing message matching selfUserName
        assertTrue(
            NotificationParser.isOutgoingOrSystemStatusNotification(
                hasMessagingStyle = true,
                messageHasPerson = true,
                messageAuthorName = "Vishwajeet",
                messageAuthorKey = "k_other",
                selfUserName = "Vishwajeet",
                selfUserKey = "self",
                rawTitle = "Priya",
                messageText = "Sent by me"
            )
        )

        // WhatsApp system status notification
        assertTrue(
            NotificationParser.isOutgoingOrSystemStatusNotification(
                hasMessagingStyle = false,
                messageHasPerson = false,
                messageAuthorName = null,
                messageAuthorKey = null,
                selfUserName = null,
                selfUserKey = null,
                rawTitle = "WhatsApp",
                messageText = "Checking for new messages"
            )
        )

        // Genuine incoming notification
        assertFalse(
            NotificationParser.isOutgoingOrSystemStatusNotification(
                hasMessagingStyle = true,
                messageHasPerson = true,
                messageAuthorName = "Priya",
                messageAuthorKey = "priya_key",
                selfUserName = "Vishwajeet",
                selfUserKey = "self",
                rawTitle = "Priya",
                messageText = "Where are you?"
            )
        )
    }

    @Test
    fun `personal gemini endpoint validation rejects insecure or local URLs and masks keys cleanly`() {
        assertTrue(PersonalGeminiDefaults.validateEndpoint("https://generativelanguage.googleapis.com").isSuccess)
        assertTrue(PersonalGeminiDefaults.validateEndpoint("http://generativelanguage.googleapis.com").isFailure)
        assertTrue(PersonalGeminiDefaults.validateEndpoint("https://localhost:8080").isFailure)
        assertTrue(PersonalGeminiDefaults.validateEndpoint("https://192.168.1.10").isFailure)

        assertEquals("AIza••••9876", PersonalGeminiDefaults.maskApiKey("AIzaSyDummyKey9876"))
        assertEquals("••••••••", PersonalGeminiDefaults.maskApiKey("short"))
        assertEquals("", PersonalGeminiDefaults.maskApiKey("  "))
    }

    @Test
    fun `sensitive detector validates both incoming messages and AI output`() {
        assertTrue(detector.evaluateIncomingMessage("Please send your UPI PIN and CVV").isSensitive)
        assertFalse(detector.evaluateIncomingMessage("See you at lunch tomorrow!").isSensitive)

        assertFalse(detector.validateGeneratedReply(""))
        assertFalse(detector.validateGeneratedReply("As an AI language model, I cannot do that."))
        assertTrue(detector.validateGeneratedReply("Sure, I will see you at 1 PM tomorrow!"))
    }

    @Test
    fun `role evaluator grants ADMIN only when Firestore user document exists with admin boolean true`() {
        assertEquals(UserRole.USER, RoleEvaluator.evaluateAdminFlag(documentExists = false, adminField = true))
        assertEquals(UserRole.USER, RoleEvaluator.evaluateAdminFlag(documentExists = true, adminField = null))
        assertEquals(UserRole.USER, RoleEvaluator.evaluateAdminFlag(documentExists = true, adminField = false))
        assertEquals(UserRole.USER, RoleEvaluator.evaluateAdminFlag(documentExists = true, adminField = "true"))
        assertEquals(UserRole.ADMIN, RoleEvaluator.evaluateAdminFlag(documentExists = true, adminField = true))
    }

    @Test
    fun `gemini exception classifier identifies App Check 403, network, timeout, and quota errors`() {
        val appCheckErr = GeminiReplyEngine.classifyException(
            IllegalStateException("403 Firebase App Check token is invalid.")
        )
        assertTrue(appCheckErr.isAppCheckError)
        assertFalse(appCheckErr.isOffline)
        assertFalse(appCheckErr.isQuotaExceeded)

        val offlineErr = GeminiReplyEngine.classifyException(
            IllegalStateException("Unable to resolve host generativelanguage.googleapis.com")
        )
        assertTrue(offlineErr.isOffline)
        assertTrue(offlineErr.isRetryable)

        val timeoutErr = GeminiReplyEngine.classifyException(
            IllegalStateException("Deadline exceeded while contacting Gemini")
        )
        assertTrue(timeoutErr.isTimeout)

        val quotaErr = GeminiReplyEngine.classifyException(
            IllegalStateException("RESOURCE_EXHAUSTED: Quota limit exceeded (429)")
        )
        assertTrue(quotaErr.isQuotaExceeded)
    }

    @Test
    fun `firestore rules enforce strict admin RBAC, appSettings geminiEnabled, smartCondition, and bubbleCount`() {
        val rulesFile = listOf(
            File("firestore.rules"),
            File("../firestore.rules")
        ).firstOrNull { it.exists() }
        if (rulesFile != null) {
            val text = rulesFile.readText()
            assertFalse(text.contains("jaichauhan6397@gmail.com"))
            assertTrue(text.contains(".data.admin == true"))
            assertTrue(text.contains("['SENT', 'FAILED', 'PENDING']"))
            assertTrue(text.contains("adminErrorLogs"))
            assertTrue(text.contains("match /appSettings/{settingId}"))
            assertTrue(text.contains("geminiEnabled"))
            assertTrue(text.contains("smartCondition"))
            assertTrue(text.contains("bubbleCount"))
        }
    }

    @Test
    fun `domain enums and 3-status ReplyAttemptStatus fallback safely on unknown raw strings`() {
        assertEquals(AiPersonality.FRIENDLY, AiPersonality.fromRaw("NON_EXISTENT"))
        assertEquals(ReplyLength.SHORT, ReplyLength.fromRaw(null))
        assertEquals(IdentityConfidence.UNCERTAIN, IdentityConfidence.fromRaw("BAD"))

        assertEquals(ReplyAttemptStatus.SENT, ReplyAttemptStatus.fromRaw("SENT"))
        assertEquals(ReplyAttemptStatus.SENT, ReplyAttemptStatus.fromRaw("REPLY_ACTION_ATTEMPTED"))
        assertEquals(ReplyAttemptStatus.PENDING, ReplyAttemptStatus.fromRaw("PENDING"))
        assertEquals(ReplyAttemptStatus.FAILED, ReplyAttemptStatus.fromRaw("FAILED"))
        assertEquals(ReplyAttemptStatus.FAILED, ReplyAttemptStatus.fromRaw("BLOCKED"))
        assertEquals(ReplyAttemptStatus.FAILED, ReplyAttemptStatus.fromRaw("ERR"))
    }

    @Test
    fun `app check backoff policy throttles too many attempts and 403 without secret leakage`() {
        val now = 1_000_000L
        assertTrue(com.example.firebase.AppCheckBackoffPolicy.isTooManyAttemptsError("Too many attempts."))
        assertTrue(com.example.firebase.AppCheckBackoffPolicy.isTooManyAttemptsError("HTTP 429 rate limit exceeded"))
        assertTrue(com.example.firebase.AppCheckBackoffPolicy.isAttestationRejectedError("403 App attestation failed"))
        assertTrue(com.example.firebase.AppCheckBackoffPolicy.isNetworkError("Unable to resolve host"))

        // Exponential backoff on 'Too many attempts': 30s -> 60s -> 120s -> 240s -> capped 300s
        assertEquals(now + 30_000L, com.example.firebase.AppCheckBackoffPolicy.computeCooldownMillis("Too many attempts.", 1, now))
        assertEquals(now + 60_000L, com.example.firebase.AppCheckBackoffPolicy.computeCooldownMillis("Too many attempts.", 2, now))
        assertEquals(now + 240_000L, com.example.firebase.AppCheckBackoffPolicy.computeCooldownMillis("Too many attempts.", 4, now))

        // Exponential backoff on HTTP 403: 15s -> 30s
        assertEquals(now + 15_000L, com.example.firebase.AppCheckBackoffPolicy.computeCooldownMillis("403 invalid app check", 1, now))
        assertEquals(now + 30_000L, com.example.firebase.AppCheckBackoffPolicy.computeCooldownMillis("403 invalid app check", 2, now))

        // Network errors should NOT lock out retry cooldown
        assertEquals(0L, com.example.firebase.AppCheckBackoffPolicy.computeCooldownMillis("network timeout", 1, now))

        val debugMsg = com.example.firebase.AppCheckBackoffPolicy.sanitizeErrorMessage(
            rawMessage = "Too many attempts",
            isDebugBuild = true,
            cooldownUntilMillis = now + 30_000L,
            nowMillis = now
        )
        assertTrue(debugMsg.contains("30s"))
        assertTrue(debugMsg.contains("Firebase Console"))
        assertFalse(debugMsg.contains("AIza"))

        val releaseMsg = com.example.firebase.AppCheckBackoffPolicy.sanitizeErrorMessage(
            rawMessage = "403 App attestation failed",
            isDebugBuild = false,
            cooldownUntilMillis = now + 15_000L,
            nowMillis = now
        )
        assertTrue(releaseMsg.contains("Play Integrity"))
    }
}
