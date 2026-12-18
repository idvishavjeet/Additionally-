package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.reply.ReplyAttemptStatus
import com.example.reply.ReplyHistoryRecord
import com.example.ui.components.AssistCard
import com.example.ui.components.StatusPill
import com.example.whatsapp.ApplicationType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReplyHistoryScreen(
    history: List<ReplyHistoryRecord>,
    isLoading: Boolean = false,
    isOnline: Boolean = true,
    onBack: () -> Unit,
    onLoadMore: () -> Unit = {},
    onDeleteRecord: (ReplyHistoryRecord) -> Unit = {},
    onClearHistory: (ApplicationType?) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val activeType = if (selectedTab == 0) ApplicationType.WHATSAPP_MESSENGER else ApplicationType.WHATSAPP_BUSINESS
    val filtered = history.filter { it.applicationType == activeType }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reply History") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("history_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showClearConfirm = true },
                        enabled = filtered.isNotEmpty(),
                        modifier = Modifier.testTag("clear_app_history_button")
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear App History")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("WhatsApp Messenger") },
                    modifier = Modifier.testTag("history_tab_messenger")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("WhatsApp Business") },
                    modifier = Modifier.testTag("history_tab_business")
                )
            }

            if (!isOnline) {
                AssistCard(
                    containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Offline mode — showing locally cached history until cloud reconnects.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isLoading && filtered.isEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Loading reply history...")
                        }
                    }
                } else if (filtered.isEmpty()) {
                    item {
                        AssistCard {
                            Text(
                                text = "No reply history recorded for ${activeType.displayName}.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(
                        items = filtered,
                        key = { it.eventId.ifBlank { "${it.id}_${it.processedAtMillis}" } }
                    ) { record ->
                        HistoryDetailCard(
                            record = record,
                            onDelete = { onDeleteRecord(record) }
                        )
                    }
                    if (history.size >= 50) {
                        item {
                            OutlinedButton(
                                onClick = onLoadMore,
                                modifier = Modifier.fillMaxWidth().testTag("history_load_more_button")
                            ) {
                                Text("Load Older History")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear ${activeType.displayName} History?") },
            text = { Text("This will delete all recorded ${activeType.displayName} reply events from local cache and cloud history.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearHistory(activeType)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_clear_history_button")
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun HistoryDetailCard(
    record: ReplyHistoryRecord,
    onDelete: (() -> Unit)? = null
) {
    val formatter = remember { SimpleDateFormat("MMM d, yyyy HH:mm:ss", Locale.getDefault()) }
    val statusColor = when (record.attemptStatus) {
        ReplyAttemptStatus.SENT -> MaterialTheme.colorScheme.primary
        ReplyAttemptStatus.PENDING -> MaterialTheme.colorScheme.secondary
        ReplyAttemptStatus.FAILED -> MaterialTheme.colorScheme.error
    }

    AssistCard {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = record.senderDisplayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (record.senderPhoneNumber.isNotBlank()) {
                        Text(
                            text = record.senderPhoneNumber,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = formatter.format(Date(record.processedAtMillis)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(text = record.attemptStatus.label, color = statusColor)
                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("delete_history_item_${record.eventId}")
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete history entry")
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            val bubbleLabel = if (record.bubbleCount > 0) {
                " • ${record.bubbleCount} ${if (record.bubbleCount == 1) "reply" else "replies"}"
            } else {
                ""
            }
            Text(
                text = "App: ${record.applicationType.displayName} • ${record.conditionResult}$bubbleLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (record.incomingPreview.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Incoming: ${record.incomingPreview}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (record.aiResponsePreview.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Reply: ${record.aiResponsePreview}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (!record.failureReason.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Reason: ${record.failureReason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (record.attemptStatus == ReplyAttemptStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    }
                )
            }
        }
    }
}
