package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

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
        if (installedForPersistenceKey != persistenceKey) {
            appCheck.installAppCheckProviderFactory(
                PlayIntegrityAppCheckProviderFactory.getInstance()
            )
            installedForPersistenceKey = persistenceKey
            Log.d(TAG, "Installed PlayIntegrityAppCheckProviderFactory (release build).")
        }

        return VariantAppCheckInstallResult(
            initialized = true,
            providerType = "PlayIntegrityAppCheckProvider",
            debugIntentTokenProvided = false,
            hasPersistedDebugSecret = false,
            recaptchaSiteKeyConfigured = recaptchaSiteKeyConfigured
        )
    }
}
