package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.ai.PersonalGeminiDefaults
import com.example.ai.PersonalGeminiPublicStatus
import com.example.authorization.UserRole
import com.example.firebase.GlobalAdminConfig
import com.example.ui.components.ActionTileRow
import com.example.ui.components.AssistCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.ToggleSettingRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AboutScreen(
    verifiedRole: UserRole,
    globalConfig: GlobalAdminConfig,
    personalGeminiStatus: PersonalGeminiPublicStatus,
    personalTestLoading: Boolean,
    onSavePersonalGemini: (apiKey: String, modelName: String, endpoint: String, enabled: Boolean) -> Unit,
    onTestPersonalGemini: (apiKey: String, modelName: String, endpoint: String) -> Unit,
    onDeletePersonalGemini: () -> Unit,
    onOpenAdminPanel: () -> Unit,
    onDeleteAccountAndData: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var legalDialog by remember { mutableStateOf<LegalDialogType?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showDeletePersonalConfirm by remember { mutableStateOf(false) }

    var apiKeyInput by remember(personalGeminiStatus.maskedKeyPreview) { mutableStateOf("") }
    var apiKeyVisible by remember { mutableStateOf(false) }
    var modelInput by remember(personalGeminiStatus.modelName) {
        mutableStateOf(personalGeminiStatus.modelName.ifBlank { PersonalGeminiDefaults.DEFAULT_MODEL })
    }
    var endpointInput by remember(personalGeminiStatus.endpoint) {
        mutableStateOf(personalGeminiStatus.endpoint.ifBlank { PersonalGeminiDefaults.DEFAULT_ENDPOINT })
    }
    var personalEnabledInput by remember(personalGeminiStatus.enabled) {
        mutableStateOf(personalGeminiStatus.enabled)
    }

    val timeFmt = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AssistCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.app_icon_assist_auto),
                        contentDescription = "Assist Auto icon",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(20.dp))
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Assist Auto",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Your Smart AI Assistant",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("about_version_badge")
                    )
                }
            }
        }

        // Admin Control Center — visible ONLY when Firestore users/{uid}.admin == true
        if (verifiedRole == UserRole.ADMIN) {
            item {
                ActionTileRow(
                    title = "Admin Control Center",
                    subtitle = "Protected global configuration, App Check diagnostics, Gemini ON/OFF toggle & audit logs",
                    icon = Icons.Rounded.AdminPanelSettings,
                    tint = MaterialTheme.colorScheme.secondary,
                    trailingBadge = "ADMIN",
                    testTag = "about_open_admin_panel",
                    onClick = onOpenAdminPanel
                )
            }
        }

        // Admin Gemini ON -> Hide personal fields & display Admin Managed Gemini Active
        // Admin Gemini OFF -> Show PERSONAL GEMINI AI CONFIGURATION (encrypted locally)
        item {
            if (globalConfig.geminiEnabled) {
                SectionHeader(title = "Gemini AI Configuration")
                Spacer(modifier = Modifier.height(8.dp))
                AssistCard(
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Admin Managed Gemini Active",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            StatusPill(text = "ACTIVE", color = MaterialTheme.colorScheme.primary)
                        }
                        Text(
                            text = "Gemini AI is managed centrally for your account (Model: ${globalConfig.activeModel}). Personal API configuration is hidden while Admin Gemini is active.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                SectionHeader(
                    title = "PERSONAL GEMINI AI CONFIGURATION",
                    subtitle = "Stored strictly on-device with Android Keystore AES-256-GCM encryption"
                )
                Spacer(modifier = Modifier.height(8.dp))
                AssistCard(
                    borderColor = if (personalGeminiStatus.isReadyForUse) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                    } else {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                    }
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Personal Gemini API",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            StatusPill(
                                text = when {
                                    personalGeminiStatus.isReadyForUse -> "Active"
                                    personalGeminiStatus.hasApiKey -> "Disabled"
                                    else -> "Required"
                                },
                                color = when {
                                    personalGeminiStatus.isReadyForUse -> MaterialTheme.colorScheme.primary
                                    personalGeminiStatus.hasApiKey -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.error
                                }
                            )
                        }

                        if (!personalGeminiStatus.isReadyForUse) {
                            AssistCard(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)) {
                                Text(
                                    text = "Configure Your Gemini API to Continue AI Auto-Reply.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        // Status rows
                        PersonalStatusRow(
                            label = "Personal Gemini Status",
                            value = when {
                                personalGeminiStatus.isReadyForUse -> "Enabled & Ready"
                                personalGeminiStatus.hasApiKey -> "Saved (Switch OFF)"
                                else -> "Not Configured"
                            }
                        )
                        PersonalStatusRow(
                            label = "API Connection Status",
                            value = personalGeminiStatus.lastTestMessage.ifBlank {
                                when (personalGeminiStatus.lastTestSuccess) {
                                    true -> "Connected"
                                    false -> "Connection Failed"
                                    null -> "Not Tested"
                                }
                            }
                        )
                        PersonalStatusRow(
                            label = "Selected Model",
                            value = personalGeminiStatus.modelName
                        )
                        PersonalStatusRow(
                            label = "Last Connection Test",
                            value = if (personalGeminiStatus.lastTestedAtMillis > 0L) {
                                timeFmt.format(Date(personalGeminiStatus.lastTestedAtMillis))
                            } else {
                                "Never tested"
                            }
                        )
                        PersonalStatusRow(
                            label = "Configuration Saved Status",
                            value = if (personalGeminiStatus.hasApiKey) {
                                "Saved (${personalGeminiStatus.maskedKeyPreview})"
                            } else {
                                "Not Saved"
                            }
                        )

                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text("Gemini API Key") },
                            placeholder = {
                                Text(
                                    if (personalGeminiStatus.hasApiKey) {
                                        "Saved (${personalGeminiStatus.maskedKeyPreview}) — enter new key to replace"
                                    } else {
                                        "AIza..."
                                    }
                                )
                            },
                            singleLine = true,
                            visualTransformation = if (apiKeyVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { apiKeyVisible = !apiKeyVisible },
                                    modifier = Modifier.testTag("personal_api_key_visibility_button")
                                ) {
                                    Icon(
                                        imageVector = if (apiKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (apiKeyVisible) "Hide API key" else "Show API key"
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("personal_api_key_input")
                        )

                        Text("Model Name", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PersonalGeminiDefaults.SUGGESTED_MODELS.forEach { preset ->
                                FilterChip(
                                    selected = modelInput == preset,
                                    onClick = { modelInput = preset },
                                    label = { Text(preset) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = modelInput,
                            onValueChange = { modelInput = it },
                            label = { Text("Model Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("personal_model_input")
                        )

                        OutlinedTextField(
                            value = endpointInput,
                            onValueChange = { endpointInput = it },
                            label = { Text("API Endpoint (HTTPS)") },
                            placeholder = { Text(PersonalGeminiDefaults.DEFAULT_ENDPOINT) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("personal_endpoint_input")
                        )

                        ToggleSettingRow(
                            title = "Enable Personal Gemini AI",
                            subtitle = "Use your encrypted personal Gemini key for AI replies",
                            checked = personalEnabledInput,
                            onCheckedChange = { checked ->
                                personalEnabledInput = checked
                                if (personalGeminiStatus.hasApiKey || apiKeyInput.isNotBlank()) {
                                    onSavePersonalGemini(apiKeyInput, modelInput, endpointInput, checked)
                                }
                            },
                            accentColor = MaterialTheme.colorScheme.secondary,
                            testTag = "personal_gemini_enable_switch"
                        )

                        OutlinedButton(
                            onClick = {
                                onTestPersonalGemini(apiKeyInput, modelInput, endpointInput)
                            },
                            enabled = !personalTestLoading && (apiKeyInput.isNotBlank() || personalGeminiStatus.hasApiKey),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("personal_test_connection_button")
                        ) {
                            if (personalTestLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Testing Live Connection...")
                            } else {
                                Icon(Icons.Rounded.NetworkCheck, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Test API Connection")
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onSavePersonalGemini(
                                        apiKeyInput,
                                        modelInput,
                                        endpointInput,
                                        personalEnabledInput
                                    )
                                    apiKeyInput = ""
                                },
                                enabled = apiKeyInput.isNotBlank() || personalGeminiStatus.hasApiKey,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("personal_save_config_button")
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (personalGeminiStatus.hasApiKey) "Update" else "Save",
                                    maxLines = 1
                                )
                            }

                            if (personalGeminiStatus.hasApiKey) {
                                OutlinedButton(
                                    onClick = { showDeletePersonalConfirm = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("personal_delete_config_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Developer")
            Spacer(modifier = Modifier.height(8.dp))
            AssistCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Mr vishwajeet chauhan",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Email, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("jaichauhan6397@gmail.com", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("+919759284634", style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_SENDTO).apply {
                                    data = Uri.parse("mailto:jaichauhan6397@gmail.com")
                                    putExtra(Intent.EXTRA_SUBJECT, "Assist Auto Support")
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.weight(1f).testTag("about_contact_email_button")
                        ) {
                            Text("Contact Developer")
                        }
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_DIAL).apply {
                                    data = Uri.parse("tel:+919759284634")
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.weight(1f).testTag("about_call_developer_button")
                        ) {
                            Text("Call Support")
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(title = "App & Legal")
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionTileRow(
                    title = "Privacy Policy",
                    subtitle = "Notification data handling & zero-leakage guarantees",
                    icon = Icons.Rounded.Policy,
                    tint = MaterialTheme.colorScheme.primary,
                    testTag = "about_privacy_button",
                    onClick = { legalDialog = LegalDialogType.PRIVACY }
                )
                ActionTileRow(
                    title = "Terms of Service",
                    subtitle = "User consent & responsible automation terms",
                    icon = Icons.Rounded.Description,
                    tint = MaterialTheme.colorScheme.secondary,
                    testTag = "about_terms_button",
                    onClick = { legalDialog = LegalDialogType.TERMS }
                )
                ActionTileRow(
                    title = "Check Updates",
                    subtitle = "Current v${BuildConfig.VERSION_NAME} • Latest v${globalConfig.latestVersionName}",
                    icon = Icons.Rounded.SystemUpdate,
                    tint = MaterialTheme.colorScheme.primary,
                    testTag = "about_check_updates_button",
                    onClick = { showUpdateDialog = true }
                )
                ActionTileRow(
                    title = "Share Assist Auto",
                    subtitle = "Share app details with friends or colleagues",
                    icon = Icons.Rounded.Share,
                    tint = MaterialTheme.colorScheme.secondary,
                    testTag = "about_share_button",
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(
                                Intent.EXTRA_TEXT,
                                "Check out Assist Auto - Your Smart AI Assistant for WhatsApp Messenger & WhatsApp Business!"
                            )
                        }
                        runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share Assist Auto")) }
                    }
                )
                ActionTileRow(
                    title = "Rate App",
                    subtitle = "Open store listing to leave feedback",
                    icon = Icons.Rounded.Star,
                    tint = MaterialTheme.colorScheme.tertiary,
                    testTag = "about_rate_button",
                    onClick = {
                        val marketIntent = Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("market://details?id=${context.packageName}")
                        )
                        runCatching { context.startActivity(marketIntent) }
                    }
                )
            }
        }

        item {
            SectionHeader(title = "Account & Data")
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier.fillMaxWidth().testTag("about_sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Sign Out")
                }
                Button(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.fillMaxWidth().testTag("about_delete_account_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Delete Account & All Data")
                }
            }
        }
    }

    legalDialog?.let { type ->
        PrivacyTermsDialog(type = type, onDismiss = { legalDialog = null })
    }

    if (showUpdateDialog) {
        val updateAvailable = globalConfig.latestVersionCode > BuildConfig.VERSION_CODE
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            title = { Text(if (updateAvailable) "Update Available" else "Up to Date") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Installed: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    Text("Latest Release: v${globalConfig.latestVersionName} (${globalConfig.latestVersionCode})")
                    if (globalConfig.mandatoryUpdate && updateAvailable) {
                        Text(
                            text = "This update is mandatory.",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (globalConfig.changelog.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Changelog:\n${globalConfig.changelog}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showUpdateDialog = false }) { Text("OK") }
            }
        )
    }

    if (showDeletePersonalConfirm) {
        AlertDialog(
            onDismissRequest = { showDeletePersonalConfirm = false },
            title = { Text("Delete Personal Gemini Config?") },
            text = {
                Text("This removes your encrypted Personal Gemini API key, model, and endpoint from this device.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeletePersonalConfirm = false
                        apiKeyInput = ""
                        onDeletePersonalGemini()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_personal_gemini_button")
                ) {
                    Text("Delete Key")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeletePersonalConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Account & Data?") },
            text = {
                Text("This permanently clears all local reply history, encrypted API settings, WhatsApp configurations, and your cloud profile.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteAccountAndData()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_account_button")
                ) {
                    Text("Delete Everything")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PersonalStatusRow(
    label: String,
    value: String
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
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
