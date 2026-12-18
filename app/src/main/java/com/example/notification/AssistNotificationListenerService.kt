package com.example.notification

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.Log
import com.example.AssistAutoApplication
import com.example.whatsapp.WhatsAppPackageRegistry

class AssistNotificationListenerService : NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
        // Do not mark listenerConnected = true before Android invokes onListenerConnected().
        // Also avoid eager AppCheckManager init here so MainActivity.onCreate(intent) runs first.
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        val coordinator = (application as? AssistAutoApplication)?.container?.automationCoordinator
        coordinator?.setListenerConnected(true)
        Log.i(TAG, "NotificationListenerService connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        val coordinator = (application as? AssistAutoApplication)?.container?.automationCoordinator
        coordinator?.setListenerConnected(false)
        coordinator?.clearAllActiveTargets()
        Log.w(TAG, "NotificationListenerService disconnected")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isNotificationAccessEnabled(this)) {
            runCatching {
                requestRebind(ComponentName(this, AssistNotificationListenerService::class.java))
                Log.i(TAG, "Requested NotificationListenerService rebind after disconnect")
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        // Strictly process only WhatsApp Messenger & WhatsApp Business
        if (!WhatsAppPackageRegistry.isSupportedPackage(pkg)) return

        val coordinator = (application as? AssistAutoApplication)?.container?.automationCoordinator ?: return
        coordinator.setListenerConnected(true)
        coordinator.handleIncomingNotification(
            sbn = sbn,
            isNotificationAccessGranted = isNotificationAccessEnabled(this)
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (!WhatsAppPackageRegistry.isSupportedPackage(pkg)) return

        (application as? AssistAutoApplication)?.container?.automationCoordinator
            ?.onNotificationRemoved(sbn.key)
    }

    companion object {
        private const val TAG = "AssistNotifListener"

        fun requestServiceRebind(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isNotificationAccessEnabled(context)) {
                runCatching {
                    requestRebind(ComponentName(context, AssistNotificationListenerService::class.java))
                }
            }
        }

        fun isNotificationAccessEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            )
            if (TextUtils.isEmpty(flat)) return false
            val target = ComponentName(context, AssistNotificationListenerService::class.java)
            return flat.split(":").any { ComponentName.unflattenFromString(it) == target }
        }
    }
}
