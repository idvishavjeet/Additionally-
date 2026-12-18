package com.example.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ai.AiPersonality
import com.example.ai.ReplyLength
import com.example.automation.SimulationResult
import com.example.firebase.WhatsAppAppConfigDoc
import com.example.ui.components.AssistCard
import com.example.ui.components.SectionHeader
import com.example.whatsapp.ApplicationType

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PersonalitySettingsScreen(
    appConfigs: List<WhatsAppAppConfigDoc>,
    savedSmartCondition: String = "",
    simulationLoading: Boolean,
    simulationResult: SimulationResult?,
    onBack: () -> Unit,
    onSavePersonality: (
        appType: ApplicationType,
        personality: AiPersonality,
        language: String,
        replyLength: ReplyLength,
        customInstructions: String
    ) -> Unit,
    onRunSimulation: (
        appType: ApplicationType,
        senderName: String,
        incomingMessage: String,
        isGroup: Boolean
    ) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val activeType = if (selectedTab == 0) ApplicationType.WHATSAPP_MESSENGER else ApplicationType.WHATSAPP_BUSINESS
    val activeConfig = appConfigs.firstOrNull { it.applicationType == activeType.name }

    var personality by remember(activeType, activeConfig) {
        mutableStateOf(AiPersonality.fromRaw(activeConfig?.defaultPersonality))
    }
    var language by remember(activeType, activeConfig) {
        mutableStateOf(activeConfig?.defaultLanguage?.ifBlank { "English" } ?: "English")
    }
    var replyLength by remember(activeType, activeConfig) {
        mutableStateOf(ReplyLength.fromRaw(activeConfig?.defaultReplyLength))
    }
    var customInstructions by remember(activeType, activeConfig) {
        mutableStateOf(activeConfig?.customInstructions.orEmpty())
    }

    var simSender by remember { mutableStateOf("Aarav") }
    var simMessage by remember { mutableStateOf("Hey, are you free for a quick call today?") }
    var simGroup by remember { mutableStateOf(false) }
    val effectiveCondition = activeConfig?.smartCondition?.takeIf { it.isNotBlank() }
        ?: savedSmartCondition

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("AI Personality & Test Studio") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("personality_back_button")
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
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("WhatsApp Messenger") },
                        modifier = Modifier.testTag("personality_tab_messenger")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("WhatsApp Business") },
                        modifier = Modifier.testTag("personality_tab_business")
                    )
                }
            }

            item {
                AssistCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "${activeType.displayName} Personality",
                            style = MaterialTheme.typography.titleMedium
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AiPersonality.entries.forEach { p ->
                                FilterChip(
                                    selected = personality == p,
                                    onClick = { personality = p },
                                    label = { Text(p.displayName) },
                                    modifier = Modifier.testTag("personality_chip_${p.name.lowercase()}")
                                )
                            }
                        }

                        Text("Preferred Language", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("English", "Hindi", "Hinglish", "Spanish").forEach { lang ->
                                FilterChip(
                                    selected = language.equals(lang, ignoreCase = true),
                                    onClick = { language = lang },
                                    label = { Text(lang) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = language,
                            onValueChange = { language = it },
                            label = { Text("Custom Language") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("Reply Length", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ReplyLength.entries.forEach { len ->
                                FilterChip(
                                    selected = replyLength == len,
                                    onClick = { replyLength = len },
                                    label = { Text(len.displayName) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = customInstructions,
                            onValueChange = { customInstructions = it },
                            label = { Text("Custom AI Instructions") },
                            placeholder = { Text("e.g., Politely mention I am in a meeting until 5 PM") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                onSavePersonality(
                                    activeType,
                                    personality,
                                    language,
                                    replyLength,
                                    customInstructions
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("save_personality_button")
                        ) {
                            Text("Save ${activeType.displayName} AI Profile")
                        }
                    }
                }
            }

            // Live Gemini Test Bench (dry run)
            item {
                SectionHeader(
                    title = "Gemini AI Reply Preview (Dry Run)",
                    subtitle = "Generates 1 or max 2 reply bubbles for ${activeType.displayName} without sending any WhatsApp message"
                )
                Spacer(modifier = Modifier.height(8.dp))
                AssistCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = if (effectiveCondition.isNotBlank()) {
                                "Active Smart Condition: \"$effectiveCondition\""
                            } else {
                                "Active Smart Condition: None saved (natural reply mode)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedTextField(
                            value = simSender,
                            onValueChange = { simSender = it },
                            label = { Text("Simulated Sender Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("sim_sender_input")
                        )
                        OutlinedTextField(
                            value = simMessage,
                            onValueChange = { simMessage = it },
                            label = { Text("Sample Incoming Message") },
                            modifier = Modifier.fillMaxWidth().testTag("sim_message_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Simulate Group Conversation", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = simGroup, onCheckedChange = { simGroup = it })
                        }
                        Button(
                            onClick = {
                                onRunSimulation(activeType, simSender, simMessage, simGroup)
                            },
                            enabled = !simulationLoading && simMessage.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("run_ai_simulation_button")
                        ) {
                            if (simulationLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Generating Reply...")
                            } else {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Generate Preview Reply")
                            }
                        }

                        simulationResult?.let { res ->
                            AssistCard(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = res.statusLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (res.isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = res.conditionSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    val displayBubbles = if (res.generatedReplies.isNotEmpty()) {
                                        res.generatedReplies
                                    } else {
                                        listOfNotNull(res.generatedReply?.takeIf { it.isNotBlank() })
                                    }
                                    displayBubbles.forEachIndexed { idx, bubble ->
                                        AssistCard(
                                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                Text(
                                                    text = "Reply Bubble ${idx + 1}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    text = bubble,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                    if (!res.isSuccess && res.isRetryable) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        OutlinedButton(
                                            onClick = {
                                                onRunSimulation(activeType, simSender, simMessage, simGroup)
                                            },
                                            enabled = !simulationLoading && simMessage.isNotBlank(),
                                            modifier = Modifier.testTag("retry_ai_simulation_button")
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null)
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Retry with Refreshed Token")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
