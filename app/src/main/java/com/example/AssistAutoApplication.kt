package com.example

import android.app.Application
import com.example.ai.GeminiReplyEngine
import com.example.ai.PersonalGeminiCredentialStore
import com.example.ai.SensitiveContentDetector
import com.example.authorization.AdminAccessGuard
import com.example.authorization.RoleRepository
import com.example.automation.AutomationCoordinator
import com.example.automation.ContactAutomationRepository
import com.example.automation.WhatsAppApplicationRepository
import com.example.database.AssistAutoDatabase
import com.example.database.LocalPreferencesStore
import com.example.network.NetworkMonitor
import com.example.notification.DuplicateMessageManager
import com.example.notification.NotificationParser
import com.example.reply.NotificationReplyManager
import com.example.reply.ReplyConditionEngine
import com.example.reply.ReplyTargetValidator
import com.example.sender.SenderIdentityResolver
import com.example.whatsapp.WhatsAppPackageManager
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(application: Application) {

    val databaseId: String by lazy {
        application.getString(R.string.firestore_database_id)
    }

    val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(databaseId)
    }

    val roomDb: AssistAutoDatabase by lazy {
        AssistAutoDatabase.getInstance(application)
    }

    val prefsStore: LocalPreferencesStore by lazy {
        LocalPreferencesStore(application)
    }

    val personalGeminiStore: PersonalGeminiCredentialStore by lazy {
        PersonalGeminiCredentialStore(application)
    }

    val networkMonitor: NetworkMonitor by lazy {
        NetworkMonitor(application)
    }

    val packageManager: WhatsAppPackageManager by lazy {
        WhatsAppPackageManager(application)
    }

    val sensitiveContentDetector: SensitiveContentDetector by lazy {
        SensitiveContentDetector()
    }

    val targetValidator: ReplyTargetValidator by lazy {
        ReplyTargetValidator()
    }

    val conditionEngine: ReplyConditionEngine by lazy {
        ReplyConditionEngine(sensitiveContentDetector, targetValidator)
    }

    val whatsAppAppRepository: WhatsAppApplicationRepository by lazy {
        WhatsAppApplicationRepository(firestore)
    }

    val geminiReplyEngine: GeminiReplyEngine by lazy {
        GeminiReplyEngine(
            context = application,
            sensitiveDetector = sensitiveContentDetector,
            personalStore = personalGeminiStore,
            onDiagnosticError = { category, message ->
                whatsAppAppRepository.recordSanitizedErrorLog(category = category, message = message)
            }
        )
    }

    val notificationReplyManager: NotificationReplyManager by lazy {
        NotificationReplyManager(application, targetValidator)
    }

    val notificationParser: NotificationParser by lazy {
        NotificationParser(SenderIdentityResolver())
    }

    val duplicateMessageManager: DuplicateMessageManager by lazy {
        DuplicateMessageManager(roomDb.messageProcessingDao())
    }

    val contactAutomationRepository: ContactAutomationRepository by lazy {
        ContactAutomationRepository(
            db = firestore,
            replyHistoryDao = roomDb.replyHistoryDao()
        )
    }

    val roleRepository: RoleRepository by lazy {
        RoleRepository(firestore)
    }

    val adminAccessGuard: AdminAccessGuard by lazy {
        AdminAccessGuard(roleRepository)
    }

    val automationCoordinator: AutomationCoordinator by lazy {
        AutomationCoordinator(
            context = application,
            packageManager = packageManager,
            notificationParser = notificationParser,
            duplicateManager = duplicateMessageManager,
            conditionEngine = conditionEngine,
            geminiEngine = geminiReplyEngine,
            replyManager = notificationReplyManager,
            appRepo = whatsAppAppRepository,
            contactRepo = contactAutomationRepository,
            prefsStore = prefsStore,
            personalGeminiStore = personalGeminiStore,
            networkMonitor = networkMonitor
        )
    }
}

class AssistAutoApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appInitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Note: Firebase App Check is intentionally initialized in MainActivity.onCreate(intent)
        // or lazily via AppCheckManager.ensureInitialized(context) on cold background listener startup.
        container = AppContainer(this)
        // Pre-warm local config cache into RAM so cold background/screen-off replies fire with 0ms wait
        appInitScope.launch {
            runCatching { container.prefsStore.getInstantSnapshot() }
        }
    }
}
