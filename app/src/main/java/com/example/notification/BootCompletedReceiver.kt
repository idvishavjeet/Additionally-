package com.example.notification

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.notification.NotificationListenerService
import android.util.Log

/**
 * Requests Android to rebind [AssistNotificationListenerService] after device reboot
 * or app update whenever notification access permission is enabled.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        if (AssistNotificationListenerService.isNotificationAccessEnabled(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching {
                    NotificationListenerService.requestRebind(
                        ComponentName(context, AssistNotificationListenerService::class.java)
                    )
                    Log.i(TAG, "Requested NotificationListenerService rebind on $action")
                }.onFailure { err ->
                    Log.w(TAG, "Unable to request rebind on $action", err)
                }
            }
        }
    }

    private companion object {
        const val TAG = "BootCompletedReceiver"
    }
}
