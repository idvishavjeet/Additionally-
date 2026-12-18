package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BusinessCenter
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ai.PersonalGeminiPublicStatus
import com.example.automation.LiveProcessingSnapshot
import com.example.database.LocalAppPrefs
import com.example.firebase.GlobalAdminConfig
import com.example.firebase.UserProfile
import com.example.firebase.WhatsAppAppConfigDoc
import com.example.reply.ReplyAttemptStatus
import com.example.reply.ReplyHistoryRecord
import com.example.ui.components.ActionTileRow
import com.example.ui.components.AssistCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.whatsapp.ApplicationType
import com.example.whatsapp.WhatsAppApplication
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    profile: UserProfile?,
    appConfigs: List<WhatsAppAppConfigDoc>,
    installedApps: List<WhatsAppApplication>,
    history: List<ReplyHistoryRecord>,
    globalConfig: GlobalAdminConfig,
    personalGeminiStatus: PersonalGeminiPublicStatus,
    localPrefs: LocalAppPrefs,
    isOnline: Boolean,
    notificationAccessGranted: Boolean,
    listenerConnected: Boolean,
    liveProcessing: LiveProcessingSnapshot,
    darkThemeEnabled: Boolean,
    onToggleTheme: (Boolean) -> Unit,
    onToggleMasterAutoReply: (Boolean) -> Unit,
    onAcceptAiConsent: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onNavigateToAuto: () -> Unit,
    onNavigateToApps: () -> Unit,
    onNavigateToPersonality: () -> Unit,
    onNavigateToHistory: () -> Unit
) {
    val messengerConfig = appConfigs.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_MESSENGER.name }
    val businessConfig = appConfigs.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_BUSINESS.name }
    val messengerInstalled = installedApps.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_MESSENGER }?.installed == true
    val businessInstalled = installedApps.firstOrNull { it.applicationType == ApplicationType.WHATSAPP_BUSINESS }?.installed == true

    val masterEnabled = profile?.masterAutoReplyEnabled ?: localPrefs.masterAutoReplyEnabled
    val messengerEnabled = messengerConfig?.autoReplyEnabled ?: localPrefs.messengerEnabled
    val businessEnabled = businessConfig?.autoReplyEnabled ?: localPrefs.businessEnabled
    val messengerUsesAi = messengerConfig?.useGeminiAi ?: localPrefs.messengerUseGeminiAi
    val businessUsesAi = businessConfig?.useGeminiAi ?: localPrefs.businessUseGeminiAi
    val savedCondition = (profile?.smartCondition?.takeIf { it.isNotBlank() } ?: localPrefs.smartCondition).trim()

    val backgroundActive = listenerConnected && notificationAccessGranted
    val masterActive = masterEnabled &&
        backgroundActive &&
        !globalConfig.emergencyPause &&
        !globalConfig.maintenanceMode &&
        globalConfig.globalAutomationEnabled &&
        profile?.suspended != true

    val totalProcessed = history.size
    val totalSent = history.count { it.attemptStatus == ReplyAttemptStatus.SENT }
    val totalFailed = history.count { it.attemptStatus == ReplyAttemptStatus.FAILED }

    val timeFmt = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    val photoUrl = profile?.photoUrl.orEmpty()
                    if (photoUrl.isNotBlank()) {
                        AsyncImage(
                            model = photoUrl,
                            contentDescription = "User profile picture",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = (profile?.displayName?.firstOrNull() ?: 'A').uppercase(),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Welcome back,",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = profile?.displayName ?: "Assist Auto User",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = { onToggleTheme(!darkThemeEnabled) },
                    modifier = Modifier.testTag("home_theme_toggle_button")
                ) {
                    Icon(
                        imageVector = if (darkThemeEnabled) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = "Toggle light or dark theme"
                    )
                }
            }
        }

        // Offline / service alerts
        if (!isOnline) {
            item {
                AssistCard(containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Offline mode — saved instant auto-replies still work immediately; Gemini AI replies require internet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }
        }

        if (globalConfig.maintenanceMode || globalConfig.emergencyPause || !globalConfig.globalAutomationEnabled || profile?.suspended == true) {
            item {
                val msg = when {
                    profile?.suspended == true -> "Your account automation is currently suspended."
                    globalConfig.maintenanceMode -> globalConfig.maintenanceMessage.ifBlank { "Service temporarily unavailable for maintenance." }
                    else -> "Automation service is temporarily paused."
                }
                AssistCard(containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.15f)) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        if (globalConfig.announcementActive && globalConfig.announcementBody.isNotBlank()) {
            item {
                AssistCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Rounded.Campaign, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            if (globalConfig.announcementTitle.isNotBlank()) {
                                Text(
                                    text = globalConfig.announcementTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = globalConfig.announcementBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Notification permission prompt when missing
        if (!notificationAccessGranted) {
            item {
                AssistCard(borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Notification Access Required",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Grant Notification Access so Assist Auto can reply immediately in the background or when the screen is off.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = onOpenNotificationSettings,
                            modifier = Modifier.testTag("grant_notification_access_button")
                        ) {
                            Text("Enable Notification Access")
                        }
                    }
                }
            }
        }

        // Optional AI consent prompt for Gemini AI replies
        if (profile != null && !profile.aiConsentAccepted) {
            item {
                AssistCard(borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Optional Gemini AI Processing",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Fixed instant auto-replies work right away. Accept AI consent if you want Google Gemini AI to craft smart replies.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = onAcceptAiConsent,
                            modifier = Modifier.testTag("accept_ai_consent_button")
                        ) {
                            Text("Enable Gemini AI Processing")
                        }
                    }
                }
            }
        }

        // Master Auto Reply Card
        item {
            AssistCard(
                borderColor = if (masterActive) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        StatusPill(
                            text = if (masterActive) "Instant Auto Reply Active" else "Auto Reply Paused",
                            color = if (masterActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Master Automation",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (masterActive) {
                                "Replies trigger immediately in background & screen-off using each notification's exact reply action."
                            } else {
                                "Turn on Master Automation and enable WhatsApp Messenger or Business to auto-reply."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = masterEnabled,
                        onCheckedChange = onToggleMasterAutoReply,
                        modifier = Modifier.testTag("home_master_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }

        // My Current Situation & AI Engine Summary
        item {
            AssistCard(
                borderColor = if (!globalConfig.geminiEnabled && !personalGeminiStatus.isReadyForUse) {
                    MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                }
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
                        Text("My Current Situation & AI", style = MaterialTheme.typography.titleMedium)
                        StatusPill(
                            text = when {
                                globalConfig.geminiEnabled -> "Admin Gemini"
                                personalGeminiStatus.isReadyForUse -> "Personal Gemini"
                                else -> "Configure API"
                            },
                            color = when {
                                globalConfig.geminiEnabled -> MaterialTheme.colorScheme.primary
                                personalGeminiStatus.isReadyForUse -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.error
                            }
                        )
                    }
                    Text(
                        text = if (savedCondition.isNotBlank()) {
                            "Saved Situation: \"$savedCondition\""
                        } else {
                            "No Smart Condition saved — Gemini replies naturally from conversation context."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!globalConfig.geminiEnabled && !personalGeminiStatus.isReadyForUse) {
                        Text(
                            text = "Configure Your Gemini API to Continue AI Auto-Reply.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    TextButton(
                        onClick = onNavigateToAuto,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.testTag("home_manage_situation_button")
                    ) {
                        Text("Update Current Situation")
                    }
                }
            }
        }

        // Background Status Section (real live state, never faked)
        item {
            SectionHeader(
                title = "Background Operation Status",
                subtitle = "Real-time listener, service & sync telemetry"
            )
            Spacer(modifier = Modifier.height(8.dp))
            AssistCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusLine(
                        label = "Notification Access",
                        value = if (notificationAccessGranted) "Enabled" else "Disabled",
                        positive = notificationAccessGranted
                    )
                    StatusLine(
                        label = "Background Processing",
                        value = when {
                            backgroundActive -> "Active"
                            notificationAccessGranted -> "Waiting to Bind"
                            else -> "Disabled"
                        },
                        positive = backgroundActive
                    )
                    StatusLine(
                        label = "WhatsApp Messenger",
                        value = if (messengerEnabled) "Enabled" else "Disabled",
                        positive = messengerEnabled
                    )
                    StatusLine(
                        label = "WhatsApp Business",
                        value = if (businessEnabled) "Enabled" else "Disabled",
                        positive = businessEnabled
                    )
                    StatusLine(
                        label = "Firebase Sync",
                        value = if (isOnline) "Connected" else "Disconnected",
                        positive = isOnline
                    )

                    val lastTime = if (localPrefs.lastProcessedTimeMillis > 0L) {
                        "${timeFmt.format(Date(localPrefs.lastProcessedTimeMillis))} (${localPrefs.lastProcessedAppName} • ${localPrefs.lastProcessedStatus})"
                    } else {
                        "No notifications processed yet"
                    }
                    Text(
                        text = "Last processed: $lastTime",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (localPrefs.lastProcessingError.isNotBlank()) {
                        Text(
                            text = "Last error: ${localPrefs.lastProcessingError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenNotificationSettings,
                            modifier = Modifier.weight(1f).testTag("home_notif_settings_button")
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Notifications", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onOpenBatterySettings,
                            modifier = Modifier.weight(1f).testTag("home_battery_settings_button")
                        ) {
                            Icon(Icons.Rounded.BatteryAlert, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Battery", maxLines = 1)
                        }
                    }
                }
            }
        }

        // Dual WhatsApp Status Cards
        item {
            SectionHeader(
                title = "WhatsApp Applications",
                subtitle = "Independent instant reply & Gemini AI controls"
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PackageMiniStatusCard(
                    title = "Messenger",
                    packageId = ApplicationType.WHATSAPP_MESSENGER.packageName,
                    installed = messengerInstalled,
                    autoReply = messengerEnabled,
                    useAi = messengerUsesAi,
                    liveStatus = liveProcessing.messengerStatus,
                    accent = MaterialTheme.colorScheme.primary,
                    icon = Icons.Rounded.Chat,
                    modifier = Modifier.weight(1f),
                    testTag = "home_messenger_card",
                    onClick = onNavigateToApps
                )
                PackageMiniStatusCard(
                    title = "Business",
                    packageId = ApplicationType.WHATSAPP_BUSINESS.packageName,
                    installed = businessInstalled,
                    autoReply = businessEnabled,
                    useAi = businessUsesAi,
                    liveStatus = liveProcessing.businessStatus,
                    accent = MaterialTheme.colorScheme.secondary,
                    icon = Icons.Rounded.BusinessCenter,
                    modifier = Modifier.weight(1f),
                    testTag = "home_business_card",
                    onClick = onNavigateToApps
                )
            }
        }

        // Real Metrics Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricTile(
                    label = "Processed",
                    value = totalProcessed.toString(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Sent",
                    value = totalSent.toString(),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Failed",
                    value = totalFailed.toString(),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Quick Actions
        item {
            SectionHeader(title = "Quick Actions")
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionTileRow(
                    title = "Configure WhatsApp Auto-Reply",
                    subtitle = "Set Messenger & Business messages independently",
                    icon = Icons.Rounded.Apps,
                    tint = MaterialTheme.colorScheme.primary,
                    testTag = "home_quick_apps",
                    onClick = onNavigateToApps
                )
                ActionTileRow(
                    title = "AI Personality & Reply Test",
                    subtitle = "Customize Gemini AI tone & run preview replies",
                    icon = Icons.Rounded.Psychology,
                    tint = MaterialTheme.colorScheme.secondary,
                    testTag = "home_quick_ai",
                    onClick = onNavigateToPersonality
                )
                ActionTileRow(
                    title = "Reply History",
                    subtitle = "Inspect Messenger & Business SENT / FAILED logs",
                    icon = Icons.Rounded.History,
                    tint = MaterialTheme.colorScheme.primary,
                    testTag = "home_quick_history",
                    onClick = onNavigateToHistory
                )
            }
        }

        // Recent Activity
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(title = "Recent Activity", modifier = Modifier.weight(1f))
                TextButton(
                    onClick = onNavigateToHistory,
                    modifier = Modifier.testTag("home_view_all_history")
                ) {
                    Text("View All")
                }
            }
        }

        if (history.isEmpty()) {
            item {
                AssistCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No reply activity recorded yet",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Incoming WhatsApp auto-replies will appear here immediately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(history.take(5), key = { it.id }) { item ->
                HistoryMiniItem(record = item)
            }
        }
    }
}

@Composable
private fun StatusLine(
    label: String,
    value: String,
    positive: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        StatusPill(
            text = value,
            color = if (positive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun PackageMiniStatusCard(
    title: String,
    packageId: String,
    installed: Boolean,
    autoReply: Boolean,
    useAi: Boolean,
    liveStatus: String,
    accent: androidx.compose.ui.graphics.Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit
) {
    AssistCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = packageId,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (installed) "Installed" else "Not Installed",
                style = MaterialTheme.typography.bodySmall,
                color = if (installed) accent else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Auto-Reply: ${if (autoReply) "ON" else "OFF"} • ${if (useAi) "Gemini AI" else "Instant Fixed"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = liveStatus,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            TextButton(
                onClick = onClick,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.testTag(testTag)
            ) {
                Text("Configure", color = accent)
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    AssistCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HistoryMiniItem(record: ReplyHistoryRecord) {
    val formatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val senderHeader = if (record.senderPhoneNumber.isNotBlank()) {
        "${record.senderDisplayName} (${record.senderPhoneNumber})"
    } else {
        record.senderDisplayName
    }
    AssistCard {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$senderHeader • ${record.applicationType.displayName}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatter.format(Date(record.processedAtMillis)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = record.attemptStatus.label,
                style = MaterialTheme.typography.labelMedium,
                color = when (record.attemptStatus) {
                    ReplyAttemptStatus.SENT -> MaterialTheme.colorScheme.primary
                    ReplyAttemptStatus.FAILED -> MaterialTheme.colorScheme.error
                    ReplyAttemptStatus.PENDING -> MaterialTheme.colorScheme.secondary
                }
            )
            if (record.aiResponsePreview.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = record.aiResponsePreview,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
