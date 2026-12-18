package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

internal data class VariantAppCheckInstallResult(
    val initialized: Boolean,
    val providerType: String,
    val debugIntentTokenProvided: Boolean,
    val hasPersistedDebugSecret: Boolean,
    val recaptchaSiteKeyConfigured: Boolean,
    val errorMessage: String? = null
)

internal object VariantAppCheckInstaller {
    private const val TAG = "AppCheckInit"
    private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
    private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
    private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

    @Volatile
    private var installedForPersistenceKey: String? = null

    fun install(
        appContext: Context,
        firebaseApp: FirebaseApp,
        appCheck: FirebaseAppCheck,
        intent: Intent?,
        recaptchaSiteKeyConfigured: Boolean
    ): VariantAppCheckInstallResult {
        val persistenceKey = firebaseApp.persistenceKey
        val prefs = appContext.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )

        val intentToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()
        var secretUpdated = false
        val hasIntentToken = !intentToken.isNullOrBlank()
        if (hasIntentToken) {
            val existing = prefs.getString(DEBUG_SECRET_KEY, null)
            if (existing != intentToken) {
                // Synchronous commit() ensures DebugAppCheckProviderFactory reads this secret immediately.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, intentToken)
                    .commit()
                secretUpdated = true
            }
            Log.d(TAG, "Debug App Check intent token applied for project=${firebaseApp.options.projectId}.")
        }

        val hasPersistedSecret = !prefs.getString(DEBUG_SECRET_KEY, null).isNullOrBlank()
        if (!hasIntentToken && !hasPersistedSecret) {
            Log.w(
                TAG,
                "No launch Intent debug token or stored debug secret yet; DebugAppCheckProvider will generate a local device debug secret."
            )
        }

        // Install provider once per FirebaseApp persistenceKey unless a fresh launch Intent token updated prefs.
        if (installedForPersistenceKey != persistenceKey || secretUpdated) {
            appCheck.installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            installedForPersistenceKey = persistenceKey
            Log.d(TAG, "Installed DebugAppCheckProviderFactory (debug build only).")
        }

        return VariantAppCheckInstallResult(
            initialized = true,
            providerType = "DebugAppCheckProvider",
            debugIntentTokenProvided = hasIntentToken,
            hasPersistedDebugSecret = hasIntentToken || hasPersistedSecret,
            recaptchaSiteKeyConfigured = recaptchaSiteKeyConfigured
        )
    }
}
