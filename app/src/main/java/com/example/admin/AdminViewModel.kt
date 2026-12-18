package com.example.admin

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiPersonality
import com.example.ai.AiReplyRequest
import com.example.ai.AiReplyResult
import com.example.ai.AiServiceHealthSnapshot
import com.example.ai.GeminiReplyEngine
import com.example.ai.ReplyLength
import com.example.automation.ContactAutomationRepository
import com.example.automation.WhatsAppApplicationRepository
import com.example.firebase.AdminAuditLogDoc
import com.example.firebase.AppCheckDiagnosticSnapshot
import com.example.firebase.AppCheckManager
import com.example.firebase.AppErrorLogDoc
import com.example.firebase.GlobalAdminConfig
import com.example.firebase.UserProfile
import com.example.firebase.WhatsAppAppConfigDoc
import com.example.network.NetworkMonitor
import com.example.reply.ReplyHistoryRecord
import com.example.whatsapp.ApplicationType
import com.example.whatsapp.WhatsAppApplication
import com.example.whatsapp.WhatsAppPackageManager
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AdminStreamState<out T> {
    data object Loading : AdminStreamState<Nothing>
    data class Success<T>(val data: T) : AdminStreamState<T>
    data class Error(val message: String) : AdminStreamState<Nothing>
}

class AdminViewModel(
    private val currentUserId: String,
    private val databaseId: String,
    private val adminRepo: AdminRepository,
    appRepo: WhatsAppApplicationRepository,
    contactRepo: ContactAutomationRepository,
    private val geminiEngine: GeminiReplyEngine,
    private val packageManager: WhatsAppPackageManager,
    networkMonitor: NetworkMonitor,
    val listenerConnected: StateFlow<Boolean>
) : ViewModel() {

    val activeDatabaseId: String = databaseId
    val activeUserId: String = currentUserId

    val globalConfig: StateFlow<GlobalAdminConfig> = appRepo.observeGlobalConfig()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = GlobalAdminConfig()
        )

    val appCheckDiagnostics: StateFlow<AppCheckDiagnosticSnapshot> = AppCheckManager.diagnostics
    val aiHealth: StateFlow<AiServiceHealthSnapshot> = geminiEngine.health
    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline

    val appConfigs: StateFlow<List<WhatsAppAppConfigDoc>> =
        appRepo.observeAppConfigs(currentUserId)
            .catch { emit(emptyList()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val replyActivity: StateFlow<List<ReplyHistoryRecord>> =
        contactRepo.observeReplyHistory(currentUserId, 100L)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val installedWhatsAppApps: StateFlow<List<WhatsAppApplication>> =
        appConfigs.map { cfgs ->
            val selected = setOf(
                ApplicationType.WHATSAPP_MESSENGER.packageName,
                ApplicationType.WHATSAPP_BUSINESS.packageName
            )
            val enabled = cfgs.filter { it.autoReplyEnabled }.map { it.packageName }.toSet()
            packageManager.inspectInstalledApplications(selected, enabled)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val usersState: StateFlow<AdminStreamState<List<UserProfile>>> = adminRepo.observeUsers()
        .map<List<UserProfile>, AdminStreamState<List<UserProfile>>> { AdminStreamState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Error observing users", root)
            emit(AdminStreamState.Error(root.message ?: "Unable to load users"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = AdminStreamState.Loading
        )

    val auditLogsState: StateFlow<AdminStreamState<List<AdminAuditLogDoc>>> = adminRepo.observeAuditLogs()
        .map<List<AdminAuditLogDoc>, AdminStreamState<List<AdminAuditLogDoc>>> { AdminStreamState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Error observing audit logs", root)
            emit(AdminStreamState.Error(root.message ?: "Unable to load audit logs"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = AdminStreamState.Loading
        )

    val errorLogsState: StateFlow<AdminStreamState<List<AppErrorLogDoc>>> = adminRepo.observeErrorLogs()
        .map<List<AppErrorLogDoc>, AdminStreamState<List<AppErrorLogDoc>>> { AdminStreamState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Error observing error logs", root)
            emit(AdminStreamState.Error(root.message ?: "Unable to load error logs"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = AdminStreamState.Loading
        )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _diagnosticBusy = MutableStateFlow(false)
    val diagnosticBusy: StateFlow<Boolean> = _diagnosticBusy.asStateFlow()

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun verifyAppCheck(context: Context, forceRefresh: Boolean) {
        if (_diagnosticBusy.value) return
        viewModelScope.launch {
            _diagnosticBusy.value = true
            val result = AppCheckManager.verifyOrRefreshToken(context, forceRefresh = forceRefresh)
            _diagnosticBusy.value = false
            _statusMessage.value = if (result.tokenValid == true) {
                "App Check token verified (${result.providerType})."
            } else {
                result.lastError ?: "App Check verification returned invalid or expired token."
            }
        }
    }

    fun runAiDiagnosticProbe() {
        if (_diagnosticBusy.value) return
        viewModelScope.launch {
            _diagnosticBusy.value = true
            val cfg = globalConfig.value
            val res = geminiEngine.runDiagnosticProbe(
                userId = currentUserId,
                preferredModelName = cfg.activeModel,
                adminGeminiEnabled = cfg.geminiEnabled
            )
            _diagnosticBusy.value = false
            when (res) {
                is AiReplyResult.Success -> {
                    adminRepo.recordAdminAuditAction(
                        action = "AI_DIAGNOSTIC_PASS",
                        target = "Gemini/${res.modelUsed}",
                        details = "Admin health probe succeeded via ${res.providerLabel}."
                    )
                    _statusMessage.value = "Gemini AI healthy (${res.providerLabel} • ${res.modelUsed}): \"${res.replyText}\""
                }
                is AiReplyResult.Error -> _statusMessage.value = "AI probe failed: ${res.message}"
                is AiReplyResult.RejectedSafety -> _statusMessage.value = res.reason
            }
        }
    }

    fun setGeminiEnabled(enabled: Boolean) {
        viewModelScope.launch {
            adminRepo.setGeminiEnabled(enabled)
                .onSuccess {
                    _statusMessage.value = if (enabled) {
                        "Admin Gemini AI turned ON (Admin Managed Gemini Active)."
                    } else {
                        "Admin Gemini AI turned OFF (Users must configure Personal Gemini API in About)."
                    }
                }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to update Gemini AI toggle." }
        }
    }

    fun saveGlobalConfig(config: GlobalAdminConfig) {
        viewModelScope.launch {
            adminRepo.saveGlobalConfig(config)
                .onSuccess { _statusMessage.value = "Global configuration saved and audited." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to save configuration." }
        }
    }

    fun toggleUserSuspended(uid: String, suspended: Boolean) {
        viewModelScope.launch {
            adminRepo.toggleUserSuspended(uid, suspended)
                .onSuccess { _statusMessage.value = if (suspended) "User suspended." else "User restored." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to update user." }
        }
    }

    fun toggleUserAdmin(uid: String, email: String, makeAdmin: Boolean) {
        viewModelScope.launch {
            adminRepo.setUserAdminStatus(uid, email, makeAdmin)
                .onSuccess { _statusMessage.value = if (makeAdmin) "Admin privilege granted." else "Admin privilege revoked." }
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to update admin status." }
        }
    }

    fun deleteErrorLog(logId: String) {
        viewModelScope.launch {
            adminRepo.deleteErrorLog(logId)
                .onFailure { _statusMessage.value = it.localizedMessage ?: "Failed to clear error log." }
        }
    }

    private companion object {
        const val TAG = "AdminViewModel"
    }
}
