package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiPersonality
import com.example.ai.PersonalConnectionTestResult
import com.example.ai.PersonalGeminiCredentialStore
import com.example.ai.PersonalGeminiDefaults
import com.example.ai.PersonalGeminiPublicStatus
import com.example.ai.PersonalGeminiRestClient
import com.example.ai.ReplyLength
import com.example.authorization.RoleRepository
import com.example.authorization.UserRole
import com.example.automation.AutomationCoordinator
import com.example.automation.ContactAutomationRepository
import com.example.automation.LiveProcessingSnapshot
import com.example.automation.SimulationResult
import com.example.automation.WhatsAppApplicationRepository
import com.example.database.LocalAppPrefs
import com.example.database.LocalPreferencesStore
import com.example.firebase.GlobalAdminConfig
import com.example.firebase.UserProfile
import com.example.firebase.WhatsAppAppConfigDoc
import com.example.network.NetworkMonitor
import com.example.notification.AssistNotificationListenerService
import com.example.reply.ReplyHistoryRecord
import com.example.whatsapp.ApplicationType
import com.example.whatsapp.WhatsAppApplication
import com.example.whatsapp.WhatsAppPackageManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DashboardStreamState<out T> {
    data object Loading : DashboardStreamState<Nothing>
    data class Success<T>(val data: T) : DashboardStreamState<T>
    data class Error(val message: String) : DashboardStreamState<Nothing>
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val currentUserId: String,
    private val appRepo: WhatsAppApplicationRepository,
    private val contactRepo: ContactAutomationRepository,
    private val roleRepo: RoleRepository,
    private val coordinator: AutomationCoordinator,
    private val packageManager: WhatsAppPackageManager,
    private val prefsStore: LocalPreferencesStore,
    private val personalGeminiStore: PersonalGeminiCredentialStore,
    networkMonitor: NetworkMonitor
) : ViewModel() {

    val localPrefs: StateFlow<LocalAppPrefs> = prefsStore.prefsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, LocalAppPrefs())

    val userProfileState: StateFlow<DashboardStreamState<UserProfile?>> =
        appRepo.observeUserProfile(currentUserId)
            .map<UserProfile?, DashboardStreamState<UserProfile?>> { DashboardStreamState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing user profile", root)
                emit(DashboardStreamState.Error(root.message ?: "Failed to load profile"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = DashboardStreamState.Loading
            )

    val appConfigsState: StateFlow<DashboardStreamState<List<WhatsAppAppConfigDoc>>> =
        appRepo.observeAppConfigs(currentUserId)
            .map<List<WhatsAppAppConfigDoc>, DashboardStreamState<List<WhatsAppAppConfigDoc>>> {
                DashboardStreamState.Success(it)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing app configs", root)
                emit(DashboardStreamState.Error(root.message ?: "Failed to load WhatsApp settings"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = DashboardStreamState.Loading
            )

    private val _historyLimit = MutableStateFlow(50L)
    val historyLimit: StateFlow<Long> = _historyLimit.asStateFlow()

    private val _historyLoading = MutableStateFlow(true)
    val historyLoading: StateFlow<Boolean> = _historyLoading.asStateFlow()

    val replyHistory: StateFlow<List<ReplyHistoryRecord>> =
        _historyLimit
            .flatMapLatest { limit ->
                _historyLoading.value = true
                contactRepo.observeReplyHistory(currentUserId, limit)
                    .onEach { _historyLoading.value = false }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val globalConfig: StateFlow<GlobalAdminConfig> =
        appRepo.observeGlobalConfig()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), GlobalAdminConfig())

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline
    val listenerConnected: StateFlow<Boolean> = coordinator.listenerConnected
    val liveProcessing: StateFlow<LiveProcessingSnapshot> = coordinator.liveProcessing

    val verifiedRole: StateFlow<UserRole> =
        roleRepo.observeVerifiedRole(currentUserId)
            .stateIn(viewModelScope, SharingStarted.Eagerly, UserRole.USER)

    private val _personalGeminiStatus = MutableStateFlow(
        personalGeminiStore.getPublicStatus(currentUserId)
    )
    val personalGeminiStatus: StateFlow<PersonalGeminiPublicStatus> = _personalGeminiStatus.asStateFlow()

    private val _personalTestLoading = MutableStateFlow(false)
    val personalTestLoading: StateFlow<Boolean> = _personalTestLoading.asStateFlow()

    private val _notificationAccessGranted = MutableStateFlow(false)
    val notificationAccessGranted: StateFlow<Boolean> = _notificationAccessGranted.asStateFlow()

    private val _installedApps = MutableStateFlow<List<WhatsAppApplication>>(emptyList())
    val installedApps: StateFlow<List<WhatsAppApplication>> = _installedApps.asStateFlow()

    private val _simulationLoading = MutableStateFlow(false)
    val simulationLoading: StateFlow<Boolean> = _simulationLoading.asStateFlow()

    private val _simulationResult = MutableStateFlow<SimulationResult?>(null)
    val simulationResult: StateFlow<SimulationResult?> = _simulationResult.asStateFlow()

    private val _smartConditionDraft = MutableStateFlow("")
    val smartConditionDraft: StateFlow<String> = _smartConditionDraft.asStateFlow()

    private val _isSmartConditionEditorOpen = MutableStateFlow(false)
    val isSmartConditionEditorOpen: StateFlow<Boolean> = _isSmartConditionEditorOpen.asStateFlow()

    private val _smartConditionSaving = MutableStateFlow(false)
    val smartConditionSaving: StateFlow<Boolean> = _smartConditionSaving.asStateFlow()

    private val _smartConditionError = MutableStateFlow<String?>(null)
    val smartConditionError: StateFlow<String?> = _smartConditionError.asStateFlow()

    @Volatile
    private var hasSeededConditionDraft = false

    @Volatile
    private var hasUserToggledConditionEditor = false

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage.asStateFlow()

    init {
        initializeSession()
    }

    private fun initializeSession() {
        viewModelScope.launch {
            prefsStore.setActiveUserId(currentUserId)
            val initialSnapshot = prefsStore.getInstantSnapshot()
            if (!hasSeededConditionDraft && initialSnapshot.smartCondition.isNotBlank()) {
                _smartConditionDraft.value = initialSnapshot.smartCondition
                hasSeededConditionDraft = true
            }
            _personalGeminiStatus.value = personalGeminiStore.getPublicStatus(currentUserId)
            Firebase.auth.currentUser?.let { user ->
                appRepo.ensureUserProfileAndDefaults(user)
            }
            roleRepo.resolveVerifiedRole(forceRefreshToken = false)
        }

        // Automatically clear transient network errors in App Check diagnostics on reconnect
        viewModelScope.launch {
            var wasOffline = !isOnline.value
            isOnline.collect { online ->
                if (online && wasOffline) {
                    com.example.firebase.AppCheckManager.onNetworkRestored()
                }
                wasOffline = !online
            }
        }

        // Keep local DataStore + in-memory snapshot continuously synced with Firestore
        // so background & screen-off instant replies always have 0ms local access.
        viewModelScope.launch {
            combine(userProfileState, appConfigsState, globalConfig) { profileState, configsState, global ->
                val profile = (profileState as? DashboardStreamState.Success)?.data
                val configs = (configsState as? DashboardStreamState.Success)?.data.orEmpty()
                Triple(profile, configs, global)
            }.collect { (profile, configs, global) ->
                if (profile != null) {
                    prefsStore.setMasterAutoReply(profile.masterAutoReplyEnabled)
                    prefsStore.setAiConsent(profile.aiConsentAccepted)
                    prefsStore.setUserSuspended(profile.suspended)
                    prefsStore.setSmartCondition(profile.smartCondition)

                    val saved = profile.smartCondition.trim()
                    if (!hasSeededConditionDraft) {
                        _smartConditionDraft.value = saved
                        hasSeededConditionDraft = true
                    }
                    if (!hasUserToggledConditionEditor) {
                        _isSmartConditionEditorOpen.value = saved.isBlank()
                    }
                }
                configs.forEach { doc ->
                    prefsStore.syncAppConfigFromDoc(doc)
                }
                prefsStore.syncGlobalPolicyLocal(global)

                val enabled = configs.filter { it.autoReplyEnabled }.map { it.packageName }.toSet()
                _installedApps.value = packageManager.inspectInstalledApplications(
                    selectedPackages = setOf(
                        ApplicationType.WHATSAPP_MESSENGER.packageName,
                        ApplicationType.WHATSAPP_BUSINESS.packageName
                    ),
                    enabledPackages = enabled
                )
            }
        }
    }

    fun refreshDeviceStatus(context: Context) {
        val granted = AssistNotificationListenerService.isNotificationAccessEnabled(context)
        _notificationAccessGranted.value = granted
        if (!granted) {
            coordinator.setListenerConnected(false)
        } else if (!listenerConnected.value) {
            AssistNotificationListenerService.requestServiceRebind(context)
        }
        val configs = (appConfigsState.value as? DashboardStreamState.Success)?.data.orEmpty()
        val enabled = configs.filter { it.autoReplyEnabled }.map { it.packageName }.toSet()
        _installedApps.value = packageManager.inspectInstalledApplications(
            selectedPackages = setOf(
                ApplicationType.WHATSAPP_MESSENGER.packageName,
                ApplicationType.WHATSAPP_BUSINESS.packageName
            ),
            enabledPackages = enabled
        )
    }

    fun rebindListenerService(context: Context) {
        val granted = AssistNotificationListenerService.isNotificationAccessEnabled(context)
        _notificationAccessGranted.value = granted
        if (!granted) {
            coordinator.setListenerConnected(false)
            _uiMessage.value = "Grant Notification Access in Android Settings first."
            return
        }
        AssistNotificationListenerService.requestServiceRebind(context)
        _uiMessage.value = "Requested Notification Listener reconnect."
    }

    fun loadMoreHistory() {
        _historyLimit.value = (_historyLimit.value + 50L).coerceAtMost(500L)
    }

    fun prepareForSignOut() {
        roleRepo.clearCachedRole()
        coordinator.clearAllActiveTargets()
        viewModelScope.launch {
            prefsStore.clearSessionPrefs()
        }
    }

    fun clearUiMessage() {
        _uiMessage.value = null
    }

    fun toggleMasterAutoReply(enabled: Boolean) {
        viewModelScope.launch {
            prefsStore.setMasterAutoReply(enabled)
            appRepo.updateMasterAutoReply(enabled)
                .onFailure {
                    _uiMessage.value = "Updated locally. Cloud sync deferred: ${it.localizedMessage ?: "network error"}"
                }
        }
    }

    fun acceptAiConsent(accepted: Boolean) {
        viewModelScope.launch {
            prefsStore.setAiConsent(accepted)
            appRepo.updateAiConsent(accepted)
                .onFailure {
                    _uiMessage.value = it.localizedMessage ?: "Failed to update AI consent."
                }
        }
    }

    fun toggleTheme(darkEnabled: Boolean) {
        viewModelScope.launch {
            prefsStore.setDarkTheme(darkEnabled)
            appRepo.updateThemeMode(if (darkEnabled) "DARK" else "LIGHT")
        }
    }

    fun updateSmartConditionDraft(text: String) {
        hasSeededConditionDraft = true
        _smartConditionDraft.value = text.take(500)
        if (_smartConditionError.value != null) {
            _smartConditionError.value = null
        }
    }

    fun openSmartConditionEditor(prefillFromSaved: Boolean = false) {
        hasUserToggledConditionEditor = true
        _smartConditionError.value = null
        if (prefillFromSaved) {
            val saved = ((userProfileState.value as? DashboardStreamState.Success)?.data?.smartCondition
                ?.takeIf { it.isNotBlank() }
                ?: localPrefs.value.smartCondition).trim()
            _smartConditionDraft.value = saved
            hasSeededConditionDraft = true
        }
        _isSmartConditionEditorOpen.value = true
    }

    fun closeSmartConditionEditor() {
        hasUserToggledConditionEditor = true
        _smartConditionError.value = null
        _isSmartConditionEditorOpen.value = false
    }

    fun clearSmartConditionDraft() {
        hasSeededConditionDraft = true
        _smartConditionDraft.value = ""
        _smartConditionError.value = null
    }

    fun saveSmartCondition(condition: String = _smartConditionDraft.value) {
        if (_smartConditionSaving.value) return
        val clean = condition.trim().take(500)
        if (clean.isEmpty()) {
            _smartConditionError.value = "Enter a situation description before saving."
            return
        }
        if (!isOnline.value) {
            _smartConditionError.value = "No internet connection. Connect to the internet to save to Firebase."
            return
        }

        viewModelScope.launch {
            _smartConditionSaving.value = true
            _smartConditionError.value = null
            try {
                val syncResult = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                    appRepo.updateSmartCondition(clean)
                }
                when {
                    syncResult == null -> {
                        _smartConditionError.value = "Save timed out waiting for Firebase confirmation. Your draft was kept."
                    }
                    syncResult.isSuccess -> {
                        prefsStore.setSmartCondition(clean)
                        _smartConditionDraft.value = clean
                        hasSeededConditionDraft = true
                        hasUserToggledConditionEditor = true
                        _isSmartConditionEditorOpen.value = false
                        _uiMessage.value = "Current situation saved for Gemini replies."
                    }
                    else -> {
                        val err = syncResult.exceptionOrNull()?.localizedMessage ?: "Failed to save current situation."
                        _smartConditionError.value = err
                    }
                }
            } finally {
                _smartConditionSaving.value = false
            }
        }
    }

    fun deleteSavedSmartCondition() {
        if (_smartConditionSaving.value) return
        if (!isOnline.value) {
            _smartConditionError.value = "No internet connection. Connect to remove your saved condition."
            return
        }

        viewModelScope.launch {
            _smartConditionSaving.value = true
            _smartConditionError.value = null
            try {
                val syncResult = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                    appRepo.updateSmartCondition("")
                }
                when {
                    syncResult == null -> {
                        _smartConditionError.value = "Delete timed out waiting for Firebase confirmation."
                    }
                    syncResult.isSuccess -> {
                        prefsStore.setSmartCondition("")
                        _smartConditionDraft.value = ""
                        hasSeededConditionDraft = true
                        hasUserToggledConditionEditor = true
                        _isSmartConditionEditorOpen.value = false
                        _uiMessage.value = "Saved situation removed."
                    }
                    else -> {
                        val err = syncResult.exceptionOrNull()?.localizedMessage ?: "Failed to remove saved situation."
                        _smartConditionError.value = err
                    }
                }
            } finally {
                _smartConditionSaving.value = false
            }
        }
    }

    fun savePersonalGemini(
        apiKeyInput: String,
        modelName: String,
        endpoint: String,
        enabled: Boolean
    ) {
        val existing = personalGeminiStore.loadConfig(currentUserId)
        val resolvedKey = apiKeyInput.trim().ifBlank { existing.apiKey }
        if (resolvedKey.isBlank()) {
            _uiMessage.value = "Enter a valid Gemini API key to save."
            return
        }
        val cleanEndpoint = PersonalGeminiDefaults.validateEndpoint(endpoint).getOrElse {
            _uiMessage.value = it.message ?: "Endpoint must be a valid HTTPS URL (e.g., ${PersonalGeminiDefaults.DEFAULT_ENDPOINT})."
            return
        }
        val cleanModel = modelName.trim().ifBlank { PersonalGeminiDefaults.DEFAULT_MODEL }
        personalGeminiStore.saveConfig(
            userId = currentUserId,
            enabled = enabled,
            apiKey = resolvedKey,
            modelName = cleanModel,
            endpoint = cleanEndpoint
        ).onSuccess { status ->
            _personalGeminiStatus.value = status
            _uiMessage.value = "Personal Gemini configuration encrypted and saved on device."
        }.onFailure { err ->
            _uiMessage.value = err.message ?: "Failed to save personal Gemini configuration."
        }
    }

    fun testPersonalGeminiConnection(
        apiKeyInput: String,
        modelName: String,
        endpoint: String
    ) {
        val existing = personalGeminiStore.loadConfig(currentUserId)
        val resolvedKey = apiKeyInput.trim().ifBlank { existing.apiKey }
        if (resolvedKey.isBlank()) {
            _uiMessage.value = "Enter your Gemini API key before testing."
            return
        }
        val cleanEndpoint = PersonalGeminiDefaults.validateEndpoint(endpoint).getOrElse {
            _uiMessage.value = it.message ?: "Endpoint must use HTTPS before testing."
            return
        }
        val cleanModel = modelName.trim().ifBlank { PersonalGeminiDefaults.DEFAULT_MODEL }
        viewModelScope.launch {
            _personalTestLoading.value = true
            when (
                val result = PersonalGeminiRestClient.testConnection(
                    apiKey = resolvedKey,
                    modelName = cleanModel,
                    endpoint = cleanEndpoint
                )
            ) {
                is PersonalConnectionTestResult.Success -> {
                    personalGeminiStore.saveConfig(
                        userId = currentUserId,
                        enabled = true,
                        apiKey = resolvedKey,
                        modelName = result.modelName,
                        endpoint = cleanEndpoint
                    )
                    val msg = "Connected (${result.modelName}): ${result.responsePreview.ifBlank { "OK" }}"
                    personalGeminiStore.updateTestResult(
                        userId = currentUserId,
                        success = true,
                        message = msg
                    )
                    _uiMessage.value = msg
                }
                is PersonalConnectionTestResult.Failure -> {
                    personalGeminiStore.updateTestResult(
                        userId = currentUserId,
                        success = false,
                        message = result.errorMessage
                    )
                    _uiMessage.value = result.errorMessage
                }
            }
            _personalGeminiStatus.value = personalGeminiStore.getPublicStatus(currentUserId)
            _personalTestLoading.value = false
        }
    }

    fun deletePersonalGemini() {
        personalGeminiStore.deleteConfig(currentUserId)
        _personalGeminiStatus.value = personalGeminiStore.getPublicStatus(currentUserId)
        _uiMessage.value = "Personal Gemini configuration deleted from device."
    }

    fun updateAppConfig(
        appType: ApplicationType,
        autoReplyEnabled: Boolean? = null,
        autoReplyMessage: String? = null,
        useGeminiAi: Boolean? = null,
        groupReplyEnabled: Boolean? = null,
        defaultPersonality: AiPersonality? = null,
        customInstructions: String? = null,
        smartCondition: String? = null,
        defaultLanguage: String? = null,
        defaultReplyLength: ReplyLength? = null,
        showSaveConfirmation: Boolean = false
    ) {
        viewModelScope.launch {
            // Save to DataStore + RAM immediately so the background service picks it up in 0ms
            prefsStore.updateAppSettingsLocal(
                appType = appType,
                autoReplyEnabled = autoReplyEnabled,
                autoReplyMessage = autoReplyMessage,
                useGeminiAi = useGeminiAi,
                groupReplyEnabled = groupReplyEnabled,
                personality = defaultPersonality?.name,
                language = defaultLanguage,
                replyLength = defaultReplyLength?.name,
                customInstructions = customInstructions,
                smartCondition = smartCondition
            )

            if (showSaveConfirmation) {
                _uiMessage.value = "${appType.displayName} settings saved locally."
            }

            appRepo.updateAppConfig(
                appType = appType,
                autoReplyEnabled = autoReplyEnabled,
                autoReplyMessage = autoReplyMessage,
                useGeminiAi = useGeminiAi,
                groupReplyEnabled = groupReplyEnabled,
                defaultPersonality = defaultPersonality,
                customInstructions = customInstructions,
                smartCondition = smartCondition,
                defaultLanguage = defaultLanguage,
                defaultReplyLength = defaultReplyLength
            ).onSuccess {
                if (showSaveConfirmation) {
                    _uiMessage.value = "${appType.displayName} settings saved and synced."
                }
            }.onFailure {
                _uiMessage.value = "Saved on device; cloud sync failed: ${it.localizedMessage ?: "Offline"}"
            }
        }
    }

    fun deleteHistoryRecord(record: ReplyHistoryRecord) {
        viewModelScope.launch {
            contactRepo.deleteReplyHistoryRecord(currentUserId, record)
                .onSuccess { _uiMessage.value = "Reply history entry deleted." }
                .onFailure { _uiMessage.value = it.localizedMessage ?: "Failed to delete entry." }
        }
    }

    fun clearHistory(appType: ApplicationType? = null) {
        viewModelScope.launch {
            contactRepo.clearReplyHistory(currentUserId, appType)
                .onSuccess {
                    _uiMessage.value = if (appType == null) {
                        "All reply history cleared."
                    } else {
                        "${appType.displayName} reply history cleared."
                    }
                }
                .onFailure {
                    _uiMessage.value = it.localizedMessage ?: "Failed to clear history."
                }
        }
    }

    fun runAiSimulation(
        appType: ApplicationType,
        senderName: String,
        incomingMessage: String,
        isGroup: Boolean
    ) {
        if (incomingMessage.isBlank()) {
            _uiMessage.value = "Enter a sample incoming message to test AI reply."
            return
        }
        viewModelScope.launch {
            _simulationLoading.value = true
            val configs = (appConfigsState.value as? DashboardStreamState.Success)?.data.orEmpty()
            val configDoc = configs.firstOrNull { it.applicationType == appType.name }
            val profile = (userProfileState.value as? DashboardStreamState.Success)?.data
            val result = coordinator.runInteractiveSimulation(
                userId = currentUserId,
                appType = appType,
                senderName = senderName,
                incomingMessage = incomingMessage,
                isGroup = isGroup,
                appConfigDoc = configDoc,
                globalConfig = globalConfig.value,
                userProfile = profile
            )
            _simulationResult.value = result
            _simulationLoading.value = false
        }
    }

    fun deleteAccountAndData(onDeleted: () -> Unit) {
        viewModelScope.launch {
            contactRepo.clearReplyHistory(currentUserId, null)
            personalGeminiStore.deleteConfig(currentUserId)
            _personalGeminiStatus.value = PersonalGeminiPublicStatus()
            roleRepo.clearCachedRole()
            coordinator.clearAllActiveTargets()
            prefsStore.clearSessionPrefs()
            appRepo.deleteAllUserData(currentUserId)
                .onSuccess {
                    try {
                        Firebase.auth.currentUser?.delete()
                    } catch (_: Exception) {
                        // User data is wiped and signed out even if recent login is needed for Auth delete
                    }
                    onDeleted()
                }
                .onFailure {
                    _uiMessage.value = it.localizedMessage ?: "Failed to delete account data."
                }
        }
    }

    private companion object {
        const val TAG = "MainViewModel"
    }
}
