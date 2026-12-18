package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BusinessCenter
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.PersonalGeminiPublicStatus
import com.example.automation.LiveProcessingSnapshot
import com.example.database.LocalAppPrefs
import com.example.firebase.GlobalAdminConfig
import com.example.firebase.UserProfile
import com.example.firebase.WhatsAppAppConfigDoc
import com.example.ui.components.ActionTileRow
import com.example.ui.components.AssistCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.ToggleSettingRow
import com.example.whatsapp.ApplicationType
import com.example.whatsapp.WhatsAppApplication
import kotlinx.coroutines.launch

private val SMART_CONDITION_EXAMPLES = listOf(
    "I am busy with important work.",
    "I am outside for urgent work.",
    "I am travelling.",
    "I am attending a meeting.",
    "I am currently unavailable.",
    "I am at home and available."
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun AutoScreen(
    profile: UserProfile?,
    appConfigs: List<WhatsAppAppConfigDoc>,
    installedApps: List<WhatsAppApplication>,
    globalConfig: GlobalAdminConfig,
    personalGeminiStatus: PersonalGeminiPublicStatus,
    localPrefs: LocalAppPrefs,
    notificationAccessGranted: Boolean,
    listenerConnected: Boolean,
    liveProcessing: LiveProcessingSnapshot,
    historyCount: Int,
    smartConditionDraft: String,
    isConditionEditorOpen: Boolean,
    smartConditionSaving: Boolean,
    smartConditionError: String?,
    onToggleMasterAutoReply: (Boolean) -> Unit,
    onToggleAiConsent: (Boolean) -> Unit,
    onUpdateSmartConditionDraft: (String) -> Unit,
    onOpenSmartConditionEditor: (Boolean) -> Unit,
    onCloseSmartConditionEditor: () -> Unit,
    onClearSmartConditionDraft: () -> Unit,
    onSaveSmartCondition: () -> Unit,
    onDeleteSavedSmartCondition: () -> Unit,
    onSaveAppSettings: (
        appType: ApplicationType,
        autoReplyEnabled: Boolean,
        autoReplyMessage: String,
        useGeminiAi: Boolean,
        groupReplyEnabled: Boolean,
        smartCondition: String
    ) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRebindListener: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onNavigateToApps: () -> Unit,
    onNavigateToPersonality: () -> Unit,
    onNavigateToHistory: () -> Unit
) {
    val messengerCfg = appConfigs.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_MESSENGER.name }
    val businessCfg = appConfigs.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_BUSINESS.name }
    val messengerInstalled = installedApps.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_MESSENGER }?.installed == true
    val businessInstalled = installedApps.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_BUSINESS }?.installed == true

    val masterEnabled = profile?.masterAutoReplyEnabled ?: localPrefs.masterAutoReplyEnabled
    val aiConsent = profile?.aiConsentAccepted ?: localPrefs.aiConsentAccepted
    val savedCondition = (profile?.smartCondition?.takeIf { it.isNotBlank() } ?: localPrefs.smartCondition).trim()

    var showOppoGuide by remember { mutableStateOf(false) }
    var showDeleteConditionDialog by remember { mutableStateOf(false) }
    val editorBringIntoView = remember { BringIntoViewRequester() }
    val uiScope = rememberCoroutineScope()

    if (showDeleteConditionDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConditionDialog = false },
            title = { Text("Remove Saved Situation?") },
            text = {
                Text("Gemini will stop using this saved situation and reply using incoming message context until you save a new one.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConditionDialog = false
                        onDeleteSavedSmartCondition()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_smart_condition_button")
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConditionDialog = false },
                    modifier = Modifier.testTag("cancel_delete_smart_condition_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // A. Master Auto Reply & Active AI Engine Indicator
        item {
            SectionHeader(
                title = "Master Auto Reply",
                subtitle = "Instant background & screen-off WhatsApp automation"
            )
            Spacer(modifier = Modifier.height(8.dp))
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Gemini Engine", style = MaterialTheme.typography.labelLarge)
                        }
                        when {
                            globalConfig.geminiEnabled -> StatusPill(
                                text = "Admin Managed Gemini Active",
                                color = MaterialTheme.colorScheme.primary
                            )
                            personalGeminiStatus.isReadyForUse -> StatusPill(
                                text = "Personal Gemini Active",
                                color = MaterialTheme.colorScheme.secondary
                            )
                            else -> StatusPill(
                                text = "Personal API Required",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    if (!globalConfig.geminiEnabled && !personalGeminiStatus.isReadyForUse) {
                        AssistCard(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)) {
                            Text(
                                text = "Configure Your Gemini API to Continue AI Auto-Reply. (Open ABOUT tab -> Personal Gemini AI Configuration)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    ToggleSettingRow(
                        title = "Master Auto Reply",
                        subtitle = "Send 1 or max 2 immediate replies for enabled WhatsApp apps",
                        checked = masterEnabled,
                        onCheckedChange = onToggleMasterAutoReply,
                        icon = Icons.Rounded.VerifiedUser,
                        testTag = "auto_master_switch"
                    )
                    ToggleSettingRow(
                        title = "Gemini AI Reply Consent",
                        subtitle = "Allow Gemini AI to craft contextual replies when enabled per app",
                        checked = aiConsent,
                        onCheckedChange = onToggleAiConsent,
                        icon = Icons.Rounded.Psychology,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        testTag = "auto_ai_consent_switch"
                    )
                }
            }
        }

        // B. MY CURRENT SITUATION / SMART CONDITION
        item {
            AssistCard(
                borderColor = if (savedCondition.isNotBlank()) {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                }
            ) {
                Column(
                    modifier = Modifier
                        .padding(16.dp)
                        .bringIntoViewRequester(editorBringIntoView),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Header row with properly aligned Close X (when open) or Open/Edit (when collapsed)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "MY CURRENT SITUATION / SMART CONDITION",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Gemini uses your saved situation naturally across English, Hindi & Hinglish",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isConditionEditorOpen) {
                            IconButton(
                                onClick = onCloseSmartConditionEditor,
                                enabled = !smartConditionSaving,
                                modifier = Modifier.testTag("close_smart_condition_editor_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close Smart Condition editor",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onOpenSmartConditionEditor(savedCondition.isNotBlank()) },
                                modifier = Modifier.testTag("open_smart_condition_editor_button")
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (savedCondition.isNotBlank()) "Edit" else "Open", maxLines = 1)
                            }
                        }
                    }

                    // Saved Condition card — never erased by closing or clearing the editor draft
                    AssistCard(
                        containerColor = if (savedCondition.isNotBlank()) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.42f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Saved Condition",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (savedCondition.isNotBlank()) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                StatusPill(
                                    text = if (savedCondition.isNotBlank()) "ACTIVE" else "EMPTY",
                                    color = if (savedCondition.isNotBlank()) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Text(
                                text = savedCondition.ifBlank {
                                    "No condition saved — Gemini replies naturally using incoming message and conversation context."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("saved_smart_condition_text")
                            )
                            if (savedCondition.isNotBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { onOpenSmartConditionEditor(true) },
                                        enabled = !smartConditionSaving,
                                        modifier = Modifier.weight(1f).testTag("edit_smart_condition_button")
                                    ) {
                                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Edit Condition", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = { showDeleteConditionDialog = true },
                                        enabled = !smartConditionSaving,
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error
                                        ),
                                        modifier = Modifier.weight(1f).testTag("clear_smart_condition_button")
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Clear Saved", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    // Collapsible Editor (persisted across tab switches via ViewModel)
                    if (isConditionEditorOpen) {
                        OutlinedTextField(
                            value = smartConditionDraft,
                            onValueChange = onUpdateSmartConditionDraft,
                            enabled = !smartConditionSaving,
                            label = { Text("My Current Situation") },
                            placeholder = { Text("Describe your current situation...") },
                            supportingText = {
                                Text("${smartConditionDraft.length}/500 characters")
                            },
                            trailingIcon = {
                                if (smartConditionDraft.isNotEmpty()) {
                                    IconButton(
                                        onClick = onClearSmartConditionDraft,
                                        enabled = !smartConditionSaving,
                                        modifier = Modifier.testTag("clear_draft_condition_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Clear,
                                            contentDescription = "Clear situation input"
                                        )
                                    }
                                }
                            },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        uiScope.launch {
                                            editorBringIntoView.bringIntoView()
                                        }
                                    }
                                }
                                .testTag("smart_condition_input")
                        )

                        if (!smartConditionError.isNullOrBlank()) {
                            AssistCard(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)) {
                                Text(
                                    text = smartConditionError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .padding(10.dp)
                                        .testTag("smart_condition_error_text")
                                )
                            }
                        }

                        Text("Quick Situation Examples", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SMART_CONDITION_EXAMPLES.forEach { example ->
                                FilterChip(
                                    selected = smartConditionDraft.trim() == example,
                                    enabled = !smartConditionSaving,
                                    onClick = { onUpdateSmartConditionDraft(example) },
                                    label = { Text(example) }
                                )
                            }
                        }

                        Button(
                            onClick = onSaveSmartCondition,
                            enabled = smartConditionDraft.trim().isNotEmpty() && !smartConditionSaving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("save_smart_condition_button")
                        ) {
                            if (smartConditionSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Saving to Firebase...", maxLines = 1)
                            } else {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save Condition", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        // C. Background Listener & OPPO / Battery Optimization Guidance
        item {
            val bgActive = notificationAccessGranted && listenerConnected
            val waitingForBind = notificationAccessGranted && !listenerConnected
            val listenerStatusLabel = when {
                bgActive -> "Active"
                waitingForBind -> "Waiting to Bind"
                else -> "Disabled"
            }
            val listenerStatusColor = when {
                bgActive -> MaterialTheme.colorScheme.primary
                waitingForBind -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.error
            }
            AssistCard(
                borderColor = listenerStatusColor.copy(alpha = 0.55f)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Background & Screen-Off Listener", style = MaterialTheme.typography.titleMedium)
                        StatusPill(
                            text = listenerStatusLabel,
                            color = listenerStatusColor
                        )
                    }
                    Text(
                        text = when {
                            bgActive ->
                                "NotificationListenerService is bound. Replies work with screen OFF or while using other apps."
                            waitingForBind ->
                                "Notification Access is enabled, waiting for Android to bind the background listener. Tap Reconnect if needed."
                            else ->
                                "Enable Notification Access and disable battery restrictions for reliable screen-off delivery."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenNotificationSettings,
                            modifier = Modifier.weight(1f).testTag("auto_notif_settings_button")
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Notifications", maxLines = 1)
                        }
                        if (waitingForBind) {
                            OutlinedButton(
                                onClick = onRebindListener,
                                modifier = Modifier.weight(1f).testTag("auto_rebind_listener_button")
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Reconnect", maxLines = 1)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onOpenBatterySettings,
                                modifier = Modifier.weight(1f).testTag("auto_battery_settings_button")
                            ) {
                                Icon(Icons.Rounded.BatteryAlert, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Battery", maxLines = 1)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { showOppoGuide = !showOppoGuide },
                            modifier = Modifier.testTag("toggle_oppo_guidance_button")
                        ) {
                            Text(if (showOppoGuide) "Hide OPPO / Device Guide" else "OPPO & Battery Setup Guide")
                        }
                        Row {
                            if (waitingForBind) {
                                TextButton(
                                    onClick = onOpenBatterySettings,
                                    modifier = Modifier.testTag("auto_battery_settings_button")
                                ) {
                                    Text("Battery")
                                }
                            }
                            TextButton(
                                onClick = onOpenAppInfoSettings,
                                modifier = Modifier.testTag("open_app_info_settings_button")
                            ) {
                                Icon(Icons.Rounded.SettingsApplications, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("App Info")
                            }
                        }
                    }

                    if (showOppoGuide) {
                        AssistCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "OPPO / ColorOS Background Checklist",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "1. App Info -> Battery Usage -> Enable 'Allow Background Activity' & 'Allow Auto-Launch'.\n" +
                                        "2. Battery Optimization -> Set Assist Auto to 'Don't optimize'.\n" +
                                        "3. Recent Apps -> Tap menu on Assist Auto -> Lock app.\n" +
                                        "Note: If you Force Stop the app from system settings, Android pauses all listeners until you reopen Assist Auto.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // D. Independent WhatsApp Messenger Card
        item {
            SectionHeader(
                title = "WhatsApp Messenger (com.whatsapp)",
                subtitle = "Independent auto-reply, Smart Condition & live state"
            )
            Spacer(modifier = Modifier.height(8.dp))
            InstantPackageCard(
                appType = ApplicationType.WHATSAPP_MESSENGER,
                installed = messengerInstalled,
                initialEnabled = messengerCfg?.autoReplyEnabled ?: localPrefs.messengerEnabled,
                initialMessage = (messengerCfg?.autoReplyMessage?.takeIf { it.isNotBlank() }
                    ?: localPrefs.messengerAutoReplyMessage),
                initialUseAi = messengerCfg?.useGeminiAi ?: localPrefs.messengerUseGeminiAi,
                initialGroupReply = messengerCfg?.groupReplyEnabled ?: localPrefs.messengerGroupReplyEnabled,
                initialSmartCondition = messengerCfg?.smartCondition ?: localPrefs.messengerSmartCondition,
                liveStatus = liveProcessing.messengerStatus,
                accentColor = MaterialTheme.colorScheme.primary,
                icon = Icons.Rounded.Chat,
                onSave = onSaveAppSettings
            )
        }

        // E. Independent WhatsApp Business Card
        item {
            SectionHeader(
                title = "WhatsApp Business (com.whatsapp.w4b)",
                subtitle = "Completely separate auto-reply & situation settings"
            )
            Spacer(modifier = Modifier.height(8.dp))
            InstantPackageCard(
                appType = ApplicationType.WHATSAPP_BUSINESS,
                installed = businessInstalled,
                initialEnabled = businessCfg?.autoReplyEnabled ?: localPrefs.businessEnabled,
                initialMessage = (businessCfg?.autoReplyMessage?.takeIf { it.isNotBlank() }
                    ?: localPrefs.businessAutoReplyMessage),
                initialUseAi = businessCfg?.useGeminiAi ?: localPrefs.businessUseGeminiAi,
                initialGroupReply = businessCfg?.groupReplyEnabled ?: localPrefs.businessGroupReplyEnabled,
                initialSmartCondition = businessCfg?.smartCondition ?: localPrefs.businessSmartCondition,
                liveStatus = liveProcessing.businessStatus,
                accentColor = MaterialTheme.colorScheme.secondary,
                icon = Icons.Rounded.BusinessCenter,
                onSave = onSaveAppSettings
            )
        }

        // F. Dedicated App Setup & AI Personality
        item {
            ActionTileRow(
                title = "WhatsApp App Selection View",
                subtitle = "Full-screen package status & setup cards",
                icon = Icons.Rounded.Apps,
                tint = MaterialTheme.colorScheme.primary,
                testTag = "auto_open_whatsapp_selection",
                onClick = onNavigateToApps
            )
            Spacer(modifier = Modifier.height(10.dp))
            ActionTileRow(
                title = "AI Personality & Preview Studio",
                subtitle = "Tone, language, length & 1-2 bubble Gemini preview",
                icon = Icons.Rounded.Psychology,
                tint = MaterialTheme.colorScheme.secondary,
                testTag = "auto_open_personality_settings",
                onClick = onNavigateToPersonality
            )
        }

        // G. Safety & Target Binding Safeguards
        item {
            SectionHeader(
                title = "Instant Reply Safeguards",
                subtitle = "Zero artificial cooldowns while strictly preventing wrong-chat replies"
            )
            Spacer(modifier = Modifier.height(8.dp))
            AssistCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SafetyRow(
                        icon = Icons.Rounded.Security,
                        title = "Exact Notification Binding",
                        desc = "Replies are sent strictly through the original notification's RemoteInput & PendingIntent."
                    )
                    SafetyRow(
                        icon = Icons.Rounded.Lock,
                        title = "Duplicate & Outgoing Filtering",
                        desc = "Room fingerprint states prevent replying twice or replying to your own outgoing messages."
                    )
                }
            }
        }

        // H. Reply History
        item {
            ActionTileRow(
                title = "Reply History",
                subtitle = "$historyCount recorded Messenger & Business events",
                icon = Icons.Rounded.History,
                tint = MaterialTheme.colorScheme.primary,
                trailingBadge = "$historyCount",
                testTag = "auto_open_reply_history",
                onClick = onNavigateToHistory
            )
        }
    }
}

@Composable
private fun InstantPackageCard(
    appType: ApplicationType,
    installed: Boolean,
    initialEnabled: Boolean,
    initialMessage: String,
    initialUseAi: Boolean,
    initialGroupReply: Boolean,
    initialSmartCondition: String,
    liveStatus: String,
    accentColor: androidx.compose.ui.graphics.Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onSave: (
        appType: ApplicationType,
        autoReplyEnabled: Boolean,
        autoReplyMessage: String,
        useGeminiAi: Boolean,
        groupReplyEnabled: Boolean,
        smartCondition: String
    ) -> Unit
) {
    val prefix = appType.configDocId
    var enabled by remember(appType, initialEnabled) { mutableStateOf(initialEnabled) }
    var message by remember(appType, initialMessage) { mutableStateOf(initialMessage) }
    var useAi by remember(appType, initialUseAi) { mutableStateOf(initialUseAi) }
    var groupReply by remember(appType, initialGroupReply) { mutableStateOf(initialGroupReply) }
    var appSmartCondition by remember(appType, initialSmartCondition) { mutableStateOf(initialSmartCondition) }

    AssistCard(
        borderColor = if (enabled) accentColor.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(icon, contentDescription = null, tint = accentColor)
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(appType.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Status: $liveStatus",
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor
                        )
                    }
                }
                StatusPill(
                    text = if (installed) "Installed" else "Not Installed",
                    color = if (installed) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ToggleSettingRow(
                title = "Enable Instant Auto-Reply",
                subtitle = "Reply immediately to incoming ${appType.displayName} messages",
                checked = enabled,
                onCheckedChange = { checked ->
                    enabled = checked
                    onSave(appType, checked, message, useAi, groupReply, appSmartCondition)
                },
                accentColor = accentColor,
                testTag = "${prefix}_autoreply_switch"
            )

            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                label = { Text("Saved Fixed Auto-Reply Message") },
                placeholder = { Text("Enter instant reply text...") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${prefix}_reply_message_input")
            )

            ToggleSettingRow(
                title = "Use Gemini AI Replies",
                subtitle = "Generate 1 or max 2 natural replies using your Saved Condition",
                checked = useAi,
                onCheckedChange = { checked ->
                    useAi = checked
                    onSave(appType, enabled, message, checked, groupReply, appSmartCondition)
                },
                accentColor = MaterialTheme.colorScheme.secondary,
                testTag = "${prefix}_use_ai_switch"
            )

            if (useAi) {
                OutlinedTextField(
                    value = appSmartCondition,
                    onValueChange = { appSmartCondition = it.take(500) },
                    label = { Text("${appType.displayName} Specific Situation (Optional)") },
                    placeholder = { Text("Leave blank to use your main Smart Condition") },
                    minLines = 1,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${prefix}_smart_condition_input")
                )
            }

            ToggleSettingRow(
                title = "Reply in Group Chats",
                subtitle = "Include group notifications when a direct reply action exists",
                checked = groupReply,
                onCheckedChange = { checked ->
                    groupReply = checked
                    onSave(appType, enabled, message, useAi, checked, appSmartCondition)
                },
                accentColor = MaterialTheme.colorScheme.tertiary,
                testTag = "${prefix}_group_switch"
            )

            Button(
                onClick = { onSave(appType, enabled, message, useAi, groupReply, appSmartCondition) },
                enabled = message.isNotBlank() || useAi,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${prefix}_save_button")
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Save ${appType.displayName} Settings")
            }
        }
    }
}

@Composable
private fun SafetyRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    desc: String
) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp)
        )
        Column(modifier = Modifier.padding(start = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
