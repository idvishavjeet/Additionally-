package com.example.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

enum class LegalDialogType {
    PRIVACY,
    TERMS
}

@Composable
fun PrivacyTermsDialog(
    type: LegalDialogType,
    onDismiss: () -> Unit
) {
    val title = if (type == LegalDialogType.PRIVACY) "Privacy Policy" else "Terms of Service"
    val body = if (type == LegalDialogType.PRIVACY) {
        """
        Assist Auto Privacy Commitment

        1. Package-Limited Monitoring: Assist Auto only reads notifications from WhatsApp Messenger (com.whatsapp) and WhatsApp Business (com.whatsapp.w4b) when explicitly selected by you. Unrelated app notifications are ignored immediately.
        2. No Private Message Analytics: Incoming WhatsApp message contents are never uploaded to analytics or shared with administrators.
        3. Reply Target Isolation: Replies are submitted solely via the original notification's RemoteInput action belonging to that exact sender and conversation.
        4. OTP & Sensitive Content Guard: Passwords, verification codes, and sensitive financial prompts are never automatically replied to.
        5. Data Deletion: You can clear local reply history and delete your account and cloud configuration at any time from the About screen.

        Developer Contact: Mr vishwajeet chauhan (jaichauhan6397@gmail.com)
        """.trimIndent()
    } else {
        """
        Assist Auto Terms of Service

        1. User Control: You retain full control over notification access permission, AI processing consent, application selection, and sender rules.
        2. Responsible Automation: Assist Auto uses Google Gemini AI to draft context-aware replies. You are responsible for reviewing sender allowlists, group message rules, and safety settings.
        3. Platform Compliance: Assist Auto operates exclusively via Android NotificationListenerService and RemoteInput without unofficial WhatsApp endpoints.
        4. Service Quotas & Updates: Daily and monthly AI request quotas and service availability may be updated to ensure fair usage and reliability.

        Developer Contact: Mr vishwajeet chauhan (+919759284634)
        """.trimIndent()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("close_legal_dialog_button")
            ) {
                Text("Close")
            }
        }
    )
}
