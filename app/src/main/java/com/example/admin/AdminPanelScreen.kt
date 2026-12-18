package com.example.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.authorization.UserRole
import com.example.firebase.AdminAuditLogDoc
import com.example.firebase.UserProfile
import com.example.reply.ReplyAttemptStatus
import com.example.ui.components.AssistCard
import com.example.ui.components.StatusPill
import com.example.ui.components.ToggleSettingRow
import com.example.ui.screens.HistoryDetailCard
import com.example.whatsapp.ApplicationType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdminPanelScreen(
    verifiedRole: UserRole,
    adminViewModel: AdminViewModel,
    onBack: () -> Unit
) {
    if (verifiedRole != UserRole.ADMIN) {
        LaunchedEffect(verifiedRole) {
            onBack()
        }
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Restricted Area") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Access Denied: Administrator privileges (`users/{uid}.admin == true`) required.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        return
    }

    val context = LocalContext.current
    val globalConfig by adminViewModel.globalConfig.collectAsStateWithLifecycle()
    val usersState by adminViewModel.usersState.collectAsStateWithLifecycle()
    val auditLogsState by adminViewModel.auditLogsState.collectAsStateWithLifecycle()
    val errorLogsState by adminViewModel.errorLogsState.collectAsStateWithLifecycle()
    val appCheckDiag by adminViewModel.appCheckDiagnostics.collectAsStateWithLifecycle()
    val aiHealth by adminViewModel.aiHealth.collectAsStateWithLifecycle()
    val isOnline by adminViewModel.isOnline.collectAsStateWithLifecycle()
    val listenerConnected by adminViewModel.listenerConnected.collectAsStateWithLifecycle()
    val installedApps by adminViewModel.installedWhatsAppApps.collectAsStateWithLifecycle()
    val appConfigs by adminViewModel.appConfigs.collectAsStateWithLifecycle()
    val replyActivity by adminViewModel.replyActivity.collectAsStateWithLifecycle()
    val statusMessage by adminViewModel.statusMessage.collectAsStateWithLifecycle()
    val diagnosticBusy by adminViewModel.diagnosticBusy.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        adminViewModel.verifyAppCheck(context, forceRefresh = false)
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        "Diagnostics",
        "AI & Global Config",
        "Reply Activity",
        "Users",
        "Errors & Audit"
    )

    var draft by remember(globalConfig) { mutableStateOf(globalConfig) }
    val timeFmt = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Admin Control Center") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("admin_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            if (!statusMessage.isNullOrBlank()) {
                AssistCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        OutlinedButton(onClick = { adminViewModel.clearStatusMessage() }) {
                            Text("OK")
                        }
                    }
                }
            }

            ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title) },
                        modifier = Modifier.testTag("admin_tab_$index")
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    // TAB 0: Diagnostics
                    0 -> {
                        val projectConnected = appCheckDiag.initialized &&
                            appCheckDiag.projectId.isNotBlank() &&
                            isOnline
                        item {
                            AssistCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("1. Firebase Connection Status", style = MaterialTheme.typography.titleMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        StatusPill(
                                            text = if (isOnline) "Network Online" else "Offline",
                                            color = if (isOnline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                        )
                                        StatusPill(
                                            text = if (listenerConnected) "Notification Service Active" else "Listener Idle",
                                            color = if (listenerConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                    Text(
                                        text = "Firebase Project Connected: ${if (projectConnected) "${appCheckDiag.projectId} (#${appCheckDiag.projectNumber.ifBlank { "334926625336" }})" else "Disconnected / Uninitialized"}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "Firestore Database ID: ${adminViewModel.activeDatabaseId}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Admin UID: ${adminViewModel.activeUserId}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        item {
                            AssistCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("2. Firebase App Check Diagnostics", style = MaterialTheme.typography.titleMedium)
                                        StatusPill(
                                            text = when {
                                                appCheckDiag.isRateLimited -> "RATE LIMITED"
                                                appCheckDiag.tokenValid == true -> "VALID"
                                                appCheckDiag.tokenValid == false -> "INVALID"
                                                else -> "UNCHECKED"
                                            },
                                            color = when {
                                                appCheckDiag.tokenValid == true -> MaterialTheme.colorScheme.primary
                                                appCheckDiag.tokenValid == false -> MaterialTheme.colorScheme.error
                                                else -> MaterialTheme.colorScheme.tertiary
                                            }
                                        )
                                    }
                                    Text("App Check Provider: ${appCheckDiag.providerType}", style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        text = "App Check Token Status: ${
                                            when {
                                                appCheckDiag.isRateLimited -> "Throttled (Too many attempts)"
                                                appCheckDiag.tokenValid == true -> "Valid & Active"
                                                appCheckDiag.tokenValid == false -> "Invalid / Rejected"
                                                else -> "Unchecked"
                                            }
                                        }",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "Token Refresh Status: ${appCheckDiag.tokenRefreshStatus}" +
                                            (appCheckDiag.lastTokenRefreshAtMillis?.let { " (${timeFmt.format(Date(it))})" } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Project: ${appCheckDiag.projectId} • Package: ${appCheckDiag.applicationId}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Debug Intent Token: ${appCheckDiag.debugIntentTokenProvided} • Stored Debug Secret: ${appCheckDiag.hasPersistedDebugSecret}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    appCheckDiag.tokenExpiresAtMillis?.let { exp ->
                                        Text(
                                            text = "Token Expiry: ${timeFmt.format(Date(exp))}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    appCheckDiag.lastError?.let { err ->
                                        Text(
                                            text = "Last App Check Error: $err",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Button(
                                        onClick = { adminViewModel.verifyAppCheck(context, forceRefresh = true) },
                                        enabled = !diagnosticBusy,
                                        modifier = Modifier.fillMaxWidth().testTag("admin_refresh_appcheck_button")
                                    ) {
                                        if (diagnosticBusy) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                            Spacer(modifier = Modifier.width(8.dp))
                                        } else {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null)
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text("Refresh & Verify App Check Token")
                                    }
                                }
                            }
                        }

                        item {
                            val configActive = globalConfig.globalAutomationEnabled &&
                                !globalConfig.emergencyPause &&
                                !globalConfig.maintenanceMode &&
                                isOnline
                            val probeVerified = aiHealth.lastProbeSucceeded == true || aiHealth.lastSuccessAtMillis != null
                            val aiServiceActuallyReady = configActive && (
                                !globalConfig.geminiEnabled ||
                                    (appCheckDiag.tokenValid == true && probeVerified && aiHealth.consecutiveFailures == 0)
                                )
                            val readinessLabel = when {
                                !globalConfig.globalAutomationEnabled || globalConfig.emergencyPause || globalConfig.maintenanceMode -> "PAUSED BY POLICY"
                                !isOnline -> "OFFLINE"
                                !globalConfig.geminiEnabled -> "PERSONAL KEY MODE"
                                appCheckDiag.isRateLimited -> "RATE LIMITED"
                                appCheckDiag.tokenValid == false -> "AUTH BLOCKED (APP CHECK)"
                                aiHealth.consecutiveFailures > 0 -> "AI CALL FAILED"
                                !probeVerified -> "UNVERIFIED — RUN PROBE"
                                aiServiceActuallyReady -> "AI SERVICE READY"
                                else -> "UNVERIFIED"
                            }
                            val readinessColor = when {
                                aiServiceActuallyReady && globalConfig.geminiEnabled -> MaterialTheme.colorScheme.primary
                                readinessLabel == "UNVERIFIED — RUN PROBE" || readinessLabel == "PERSONAL KEY MODE" -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.error
                            }

                            AssistCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("3. Gemini AI Service & API Config Status", style = MaterialTheme.typography.titleMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        StatusPill(
                                            text = if (globalConfig.geminiEnabled) "Admin Gemini: ON" else "Admin Gemini: OFF",
                                            color = if (globalConfig.geminiEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                                        )
                                        StatusPill(
                                            text = readinessLabel,
                                            color = readinessColor
                                        )
                                    }
                                    Text(
                                        text = if (globalConfig.geminiEnabled) {
                                            "API Auth Mode: Admin Managed Gemini (Firebase AI Logic + App Check)"
                                        } else {
                                            "API Auth Mode: Personal Gemini API Required (Admin Gemini OFF — no admin fallback)"
                                        },
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "Firebase AI Logic Status: ${aiHealth.firebaseAiStatus}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "Gemini Model Status: ${aiHealth.modelStatus} (Configured: ${globalConfig.activeModel})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Last Successful Request: ${aiHealth.lastSuccessAtMillis?.let { timeFmt.format(Date(it)) } ?: "None yet"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Last Error: ${aiHealth.lastErrorMessage ?: appCheckDiag.lastError ?: "None"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (aiHealth.lastErrorMessage != null || appCheckDiag.lastError != null) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                    OutlinedButton(
                                        onClick = { adminViewModel.runAiDiagnosticProbe() },
                                        enabled = !diagnosticBusy,
                                        modifier = Modifier.fillMaxWidth().testTag("admin_test_ai_button")
                                    ) {
                                        if (diagnosticBusy) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Running Authenticated Probe...")
                                        } else {
                                            Icon(Icons.Rounded.Security, contentDescription = null)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Run Live Gemini Health Probe")
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            val messengerPkg = installedApps.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_MESSENGER }
                            val businessPkg = installedApps.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_BUSINESS }
                            val messengerCfg = appConfigs.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_MESSENGER.name }
                            val businessCfg = appConfigs.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_BUSINESS.name }
                            AssistCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("4. WhatsApp Messenger & Business Status", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "WhatsApp Messenger (com.whatsapp): Global=${globalConfig.messengerFeatureEnabled}, Installed=${messengerPkg?.installed == true}, AutoReply=${messengerCfg?.autoReplyEnabled == true}, GeminiAI=${messengerCfg?.useGeminiAi == true}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        text = "WhatsApp Business (com.whatsapp.w4b): Global=${globalConfig.businessFeatureEnabled}, Installed=${businessPkg?.installed == true}, AutoReply=${businessCfg?.autoReplyEnabled == true}, GeminiAI=${businessCfg?.useGeminiAi == true}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }

                    // TAB 1: Gemini Model Config, Quotas, Global Feature Flags, Maintenance & Updates
                    1 -> {
                        item {
                            AssistCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Admin Gemini AI Control", style = MaterialTheme.typography.titleMedium)
                                    ToggleSettingRow(
                                        title = if (globalConfig.geminiEnabled) "Gemini AI: ON (Admin Managed)" else "Gemini AI: OFF (Personal Key Required)",
                                        subtitle = if (globalConfig.geminiEnabled) {
                                            "Users use Admin Managed Gemini. Personal Gemini configuration is hidden in About."
                                        } else {
                                            "Admin Gemini disabled. Users must configure their Personal Gemini API in About."
                                        },
                                        checked = globalConfig.geminiEnabled,
                                        onCheckedChange = { enabled ->
                                            draft = draft.copy(geminiEnabled = enabled)
                                            adminViewModel.setGeminiEnabled(enabled)
                                        },
                                        accentColor = if (globalConfig.geminiEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                                        testTag = "admin_gemini_enabled_switch"
                                    )
                                }
                            }
                        }

                        item {
                            AssistCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Global Automation & Feature Flags", style = MaterialTheme.typography.titleMedium)
                                    ToggleSettingRow(
                                        title = "Global Automation Availability",
                                        subtitle = "Master availability across all users",
                                        checked = draft.globalAutomationEnabled,
                                        onCheckedChange = { draft = draft.copy(globalAutomationEnabled = it) },
                                        testTag = "admin_global_auto_switch"
                                    )
                                    ToggleSettingRow(
                                        title = "WhatsApp Messenger Feature",
                                        subtitle = "Allow com.whatsapp automation",
                                        checked = draft.messengerFeatureEnabled,
                                        onCheckedChange = { draft = draft.copy(messengerFeatureEnabled = it) },
                                        testTag = "admin_messenger_feature_switch"
                                    )
                                    ToggleSettingRow(
                                        title = "WhatsApp Business Feature",
                                        subtitle = "Allow com.whatsapp.w4b automation",
                                        checked = draft.businessFeatureEnabled,
                                        onCheckedChange = { draft = draft.copy(businessFeatureEnabled = it) },
                                        testTag = "admin_business_feature_switch"
                                    )
                                    ToggleSettingRow(
                                        title = "Global Group Automation Policy",
                                        subtitle = "Permit users to opt in to group auto-replies",
                                        checked = draft.globalGroupPolicyEnabled,
                                        onCheckedChange = { draft = draft.copy(globalGroupPolicyEnabled = it) },
                                        testTag = "admin_group_policy_switch"
                                    )
                                    ToggleSettingRow(
                                        title = "Emergency Service Pause",
                                        subtitle = "Immediately pause all reply processing",
                                        checked = draft.emergencyPause,
                                        onCheckedChange = { draft = draft.copy(emergencyPause = it) },
                                        accentColor = MaterialTheme.colorScheme.error,
                                        testTag = "admin_emergency_pause_switch"
                                    )
                                }
                            }
                        }

                        item {
                            val totalDailyUsage = (usersState as? AdminStreamState.Success)?.data?.sumOf { it.dailyRequestsUsed } ?: 0L
                            val totalMonthlyUsage = (usersState as? AdminStreamState.Success)?.data?.sumOf { it.monthlyRequestsUsed } ?: 0L
                            AssistCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("Gemini Model Config & AI Quotas", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "Aggregate Replies Recorded: $totalDailyUsage today • $totalMonthlyUsage monthly",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.8-flash").forEach { model ->
                                            FilterChip(
                                                selected = draft.activeModel == model,
                                                onClick = { draft = draft.copy(activeModel = model) },
                                                label = { Text(model) }
                                            )
                                        }
                                    }
                                    OutlinedTextField(
                                        value = draft.dailyQuotaPerUser.toString(),
                                        onValueChange = { v ->
                                            draft = draft.copy(dailyQuotaPerUser = v.filter { it.isDigit() }.toLongOrNull() ?: 0L)
                                        },
                                        label = { Text("Daily Quota Per User") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = draft.monthlyQuotaPerUser.toString(),
                                        onValueChange = { v ->
                                            draft = draft.copy(monthlyQuotaPerUser = v.filter { it.isDigit() }.toLongOrNull() ?: 0L)
                                        },
                                        label = { Text("Monthly Quota Per User") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = draft.rateLimitPerMinute.toString(),
                                        onValueChange = { v ->
                                            draft = draft.copy(rateLimitPerMinute = (v.filter { it.isDigit() }.toLongOrNull() ?: 1L).coerceAtLeast(1L))
                                        },
                                        label = { Text("Rate Limit (requests/min)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        item {
                            AssistCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text("Maintenance, Updates & Announcements", style = MaterialTheme.typography.titleMedium)
                                    ToggleSettingRow(
                                        title = "Maintenance Mode",
                                        subtitle = "Display maintenance banner & pause automation",
                                        checked = draft.maintenanceMode,
                                        onCheckedChange = { draft = draft.copy(maintenanceMode = it) },
                                        accentColor = MaterialTheme.colorScheme.tertiary,
                                        testTag = "admin_maintenance_switch"
                                    )
                                    OutlinedTextField(
                                        value = draft.maintenanceMessage,
                                        onValueChange = { draft = draft.copy(maintenanceMessage = it) },
                                        label = { Text("Maintenance Message") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = draft.latestVersionName,
                                        onValueChange = { draft = draft.copy(latestVersionName = it) },
                                        label = { Text("Latest Version Name") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Show Global Announcement", style = MaterialTheme.typography.bodyMedium)
                                        Switch(
                                            checked = draft.announcementActive,
                                            onCheckedChange = { draft = draft.copy(announcementActive = it) }
                                        )
                                    }
                                    OutlinedTextField(
                                        value = draft.announcementTitle,
                                        onValueChange = { draft = draft.copy(announcementTitle = it) },
                                        label = { Text("Announcement Title") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    OutlinedTextField(
                                        value = draft.announcementBody,
                                        onValueChange = { draft = draft.copy(announcementBody = it) },
                                        label = { Text("Announcement Body") },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Button(
                                        onClick = { adminViewModel.saveGlobalConfig(draft) },
                                        modifier = Modifier.fillMaxWidth().testTag("admin_save_config_button")
                                    ) {
                                        Text("Save Global Configuration")
                                    }
                                }
                            }
                        }
                    }

                    // TAB 2: Reply Activity Monitoring (strictly SENT / FAILED / PENDING)
                    2 -> {
                        item {
                            val sentCount = replyActivity.count { it.attemptStatus == ReplyAttemptStatus.SENT }
                            val failedCount = replyActivity.count { it.attemptStatus == ReplyAttemptStatus.FAILED }
                            val pendingCount = replyActivity.count { it.attemptStatus == ReplyAttemptStatus.PENDING }
                            AssistCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Reply Activity Monitoring", style = MaterialTheme.typography.titleMedium)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        StatusPill(text = "SENT: $sentCount", color = MaterialTheme.colorScheme.primary)
                                        StatusPill(text = "FAILED: $failedCount", color = MaterialTheme.colorScheme.error)
                                        StatusPill(text = "PENDING: $pendingCount", color = MaterialTheme.colorScheme.secondary)
                                    }
                                    Text(
                                        text = "Messenger Events: ${replyActivity.count { it.applicationType == ApplicationType.WHATSAPP_MESSENGER }} • Business Events: ${replyActivity.count { it.applicationType == ApplicationType.WHATSAPP_BUSINESS }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (replyActivity.isEmpty()) {
                            item {
                                AssistCard {
                                    Text(
                                        text = "No reply activity recorded yet.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }
                        } else {
                            items(
                                items = replyActivity.take(40),
                                key = { it.eventId.ifBlank { "${it.id}_${it.processedAtMillis}" } }
                            ) { record ->
                                HistoryDetailCard(record = record)
                            }
                        }
                    }

                    // TAB 3: Users & RBAC Management
                    3 -> {
                        when (val state = usersState) {
                            AdminStreamState.Loading -> item {
                                Text("Loading registered users...", modifier = Modifier.padding(16.dp))
                            }
                            is AdminStreamState.Error -> item {
                                Text(state.message, color = MaterialTheme.colorScheme.error)
                            }
                            is AdminStreamState.Success -> {
                                items(state.data, key = { it.userId }) { user ->
                                    AdminUserCard(
                                        user = user,
                                        onToggleSuspend = {
                                            adminViewModel.toggleUserSuspended(user.userId, !user.suspended)
                                        },
                                        onToggleAdmin = {
                                            adminViewModel.toggleUserAdmin(user.userId, user.email, !user.admin)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // TAB 4: Error Monitoring & Immutable Audit Logs
                    4 -> {
                        item {
                            Text("Error Monitoring", style = MaterialTheme.typography.titleMedium)
                        }
                        when (val errState = errorLogsState) {
                            AdminStreamState.Loading -> item {
                                Text("Loading error diagnostics...", style = MaterialTheme.typography.bodySmall)
                            }
                            is AdminStreamState.Error -> item {
                                Text(errState.message, color = MaterialTheme.colorScheme.error)
                            }
                            is AdminStreamState.Success -> {
                                if (errState.data.isEmpty()) {
                                    item {
                                        AssistCard {
                                            Text(
                                                text = "No sanitized error logs recorded.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(14.dp)
                                            )
                                        }
                                    }
                                } else {
                                    items(errState.data, key = { "err_${it.id}" }) { err ->
                                        AssistCard {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(14.dp),
                                                verticalAlignment = Alignment.Top,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                    Text(
                                                        text = "[${err.category}] • ${timeFmt.format(Date(err.createdAtMillis))}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                    Text(err.message, style = MaterialTheme.typography.bodySmall)
                                                    Text(
                                                        text = "UID: ${err.userId.take(12)} • ${err.appVersion}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                IconButton(onClick = { adminViewModel.deleteErrorLog(err.id) }) {
                                                    Icon(Icons.Rounded.Delete, contentDescription = "Clear Error Entry")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Admin Audit Logs", style = MaterialTheme.typography.titleMedium)
                        }
                        when (val state = auditLogsState) {
                            AdminStreamState.Loading -> item {
                                Text("Loading audit logs...", modifier = Modifier.padding(16.dp))
                            }
                            is AdminStreamState.Error -> item {
                                Text(state.message, color = MaterialTheme.colorScheme.error)
                            }
                            is AdminStreamState.Success -> {
                                items(state.data, key = { "audit_${it.id}" }) { log ->
                                    AdminAuditCard(log = log)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminUserCard(
    user: UserProfile,
    onToggleSuspend: () -> Unit,
    onToggleAdmin: () -> Unit
) {
    AssistCard {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(user.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(user.email.ifBlank { user.userId }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusPill(
                    text = if (user.admin) "ADMIN" else "USER",
                    color = if (user.admin) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Daily: ${user.dailyRequestsUsed} • Monthly: ${user.monthlyRequestsUsed} • Suspended: ${user.suspended}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onToggleSuspend, modifier = Modifier.weight(1f)) {
                    Text(if (user.suspended) "Restore" else "Suspend")
                }
                OutlinedButton(onClick = onToggleAdmin, modifier = Modifier.weight(1f)) {
                    Text(if (user.admin) "Revoke Admin" else "Grant Admin")
                }
            }
        }
    }
}

@Composable
private fun AdminAuditCard(log: AdminAuditLogDoc) {
    AssistCard {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(log.action, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text("Target: ${log.target} • By: ${log.adminEmail}", style = MaterialTheme.typography.bodySmall)
            if (log.details.isNotBlank()) {
                Text(log.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
