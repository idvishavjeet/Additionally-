package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BusinessCenter
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.automation.LiveProcessingSnapshot
import com.example.database.LocalAppPrefs
import com.example.firebase.WhatsAppAppConfigDoc
import com.example.ui.components.AssistCard
import com.example.ui.components.StatusPill
import com.example.ui.components.ToggleSettingRow
import com.example.whatsapp.ApplicationType
import com.example.whatsapp.WhatsAppApplication

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsAppSelectionScreen(
    installedApps: List<WhatsAppApplication>,
    appConfigs: List<WhatsAppAppConfigDoc>,
    localPrefs: LocalAppPrefs,
    liveProcessing: LiveProcessingSnapshot,
    onBack: () -> Unit,
    onSaveAppSettings: (
        appType: ApplicationType,
        autoReplyEnabled: Boolean,
        autoReplyMessage: String,
        useGeminiAi: Boolean,
        groupReplyEnabled: Boolean,
        smartCondition: String
    ) -> Unit
) {
    val messengerApp = installedApps.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_MESSENGER }
    val businessApp = installedApps.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_BUSINESS }
    val messengerConfig = appConfigs.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_MESSENGER.name }
    val businessConfig = appConfigs.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_BUSINESS.name }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("WhatsApp Auto-Reply Setup") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("whatsapp_selection_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = "Configure WhatsApp Messenger and WhatsApp Business independently. Changes save instantly for immediate background & screen-off auto-replies.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // CARD 1: WHATSAPP MESSENGER
            item {
                WhatsAppAppSelectionCard(
                    appType = ApplicationType.WHATSAPP_MESSENGER,
                    title = "WhatsApp Messenger",
                    packageName = ApplicationType.WHATSAPP_MESSENGER.packageName,
                    installed = messengerApp?.installed == true,
                    initialEnabled = messengerConfig?.autoReplyEnabled ?: localPrefs.messengerEnabled,
                    initialMessage = messengerConfig?.autoReplyMessage?.takeIf { it.isNotBlank() }
                        ?: localPrefs.messengerAutoReplyMessage,
                    initialUseAi = messengerConfig?.useGeminiAi ?: localPrefs.messengerUseGeminiAi,
                    initialGroupReply = messengerConfig?.groupReplyEnabled ?: localPrefs.messengerGroupReplyEnabled,
                    initialSmartCondition = messengerConfig?.smartCondition ?: localPrefs.messengerSmartCondition,
                    liveStatus = liveProcessing.messengerStatus,
                    accent = MaterialTheme.colorScheme.primary,
                    icon = Icons.Rounded.Chat,
                    testTagPrefix = "card_whatsapp_messenger",
                    onSave = onSaveAppSettings
                )
            }

            // CARD 2: WHATSAPP BUSINESS
            item {
                WhatsAppAppSelectionCard(
                    appType = ApplicationType.WHATSAPP_BUSINESS,
                    title = "WhatsApp Business",
                    packageName = ApplicationType.WHATSAPP_BUSINESS.packageName,
                    installed = businessApp?.installed == true,
                    initialEnabled = businessConfig?.autoReplyEnabled ?: localPrefs.businessEnabled,
                    initialMessage = businessConfig?.autoReplyMessage?.takeIf { it.isNotBlank() }
                        ?: localPrefs.businessAutoReplyMessage,
                    initialUseAi = businessConfig?.useGeminiAi ?: localPrefs.businessUseGeminiAi,
                    initialGroupReply = businessConfig?.groupReplyEnabled ?: localPrefs.businessGroupReplyEnabled,
                    initialSmartCondition = businessConfig?.smartCondition ?: localPrefs.businessSmartCondition,
                    liveStatus = liveProcessing.businessStatus,
                    accent = MaterialTheme.colorScheme.secondary,
                    icon = Icons.Rounded.BusinessCenter,
                    testTagPrefix = "card_whatsapp_business",
                    onSave = onSaveAppSettings
                )
            }
        }
    }
}

@Composable
private fun WhatsAppAppSelectionCard(
    appType: ApplicationType,
    title: String,
    packageName: String,
    installed: Boolean,
    initialEnabled: Boolean,
    initialMessage: String,
    initialUseAi: Boolean,
    initialGroupReply: Boolean,
    initialSmartCondition: String,
    liveStatus: String,
    accent: Color,
    icon: ImageVector,
    testTagPrefix: String,
    onSave: (
        appType: ApplicationType,
        autoReplyEnabled: Boolean,
        autoReplyMessage: String,
        useGeminiAi: Boolean,
        groupReplyEnabled: Boolean,
        smartCondition: String
    ) -> Unit
) {
    var autoReplyEnabled by remember(appType, initialEnabled) { mutableStateOf(initialEnabled) }
    var message by remember(appType, initialMessage) { mutableStateOf(initialMessage) }
    var useAi by remember(appType, initialUseAi) { mutableStateOf(initialUseAi) }
    var groupReply by remember(appType, initialGroupReply) { mutableStateOf(initialGroupReply) }
    var appSmartCondition by remember(appType, initialSmartCondition) { mutableStateOf(initialSmartCondition) }

    AssistCard(
        borderColor = if (autoReplyEnabled) accent.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accent,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$packageName • $liveStatus",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(
                    text = if (installed) "Installed" else "Not Installed",
                    color = if (installed) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ToggleSettingRow(
                title = "Enable Auto-Reply",
                subtitle = "Reply immediately to $title notifications",
                checked = autoReplyEnabled,
                onCheckedChange = { checked ->
                    autoReplyEnabled = checked
                    onSave(appType, checked, message, useAi, groupReply, appSmartCondition)
                },
                accentColor = accent,
                testTag = "${testTagPrefix}_autoreply_switch"
            )

            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                label = { Text("Saved Fixed Auto-Reply Message") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_message_input")
            )

            ToggleSettingRow(
                title = "Use Gemini AI Replies",
                subtitle = "Generate 1 or max 2 AI responses instead of fixed text",
                checked = useAi,
                onCheckedChange = { checked ->
                    useAi = checked
                    onSave(appType, autoReplyEnabled, message, checked, groupReply, appSmartCondition)
                },
                accentColor = MaterialTheme.colorScheme.secondary,
                testTag = "${testTagPrefix}_ai_switch"
            )

            if (useAi) {
                OutlinedTextField(
                    value = appSmartCondition,
                    onValueChange = { appSmartCondition = it.take(500) },
                    label = { Text("$title Specific Situation (Optional)") },
                    placeholder = { Text("Leave blank to use main Smart Condition") },
                    minLines = 1,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${testTagPrefix}_smart_condition_input")
                )
            }

            ToggleSettingRow(
                title = "Reply in Group Chats",
                subtitle = "Allow auto-reply when group notifications support reply actions",
                checked = groupReply,
                onCheckedChange = { checked ->
                    groupReply = checked
                    onSave(appType, autoReplyEnabled, message, useAi, checked, appSmartCondition)
                },
                accentColor = MaterialTheme.colorScheme.tertiary,
                testTag = "${testTagPrefix}_group_switch"
            )

            Button(
                onClick = { onSave(appType, autoReplyEnabled, message, useAi, groupReply, appSmartCondition) },
                enabled = message.isNotBlank() || useAi,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_save_button")
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Save $title Settings")
            }
        }
    }
}
