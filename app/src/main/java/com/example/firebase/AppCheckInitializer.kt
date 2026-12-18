package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlin.math.min

private const val TAG = "AppCheckInit"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

data class AppCheckDiagnosticSnapshot(
    val initialized: Boolean = false,
    val providerType: String = "Unconfigured",
    val projectId: String = "",
    val projectNumber: String = "",
    val applicationId: String = BuildConfig.APPLICATION_ID,
    val mobilesdkAppId: String = "",
    val debugIntentTokenProvided: Boolean = false,
    val hasPersistedDebugSecret: Boolean = false,
    val recaptchaSiteKeyConfigured: Boolean = false,
    val tokenValid: Boolean? = null,
    val tokenExpiresAtMillis: Long? = null,
    val lastCheckedAtMillis: Long? = null,
    val tokenRefreshStatus: String = "Not refreshed yet",
    val lastTokenRefreshAtMillis: Long? = null,
    val isRateLimited: Boolean = false,
    val cooldownUntilMillis: Long = 0L,
    val consecutiveFailures: Int = 0,
    val lastError: String? = null
)

/**
 * Pure Kotlin backoff and throttling helper so cooldown rules are deterministic and unit-testable.
 */
internal object AppCheckBackoffPolicy {
    private const val RATE_LIMIT_BASE_COOLDOWN_MS = 30_000L
    private const val AUTH_REJECT_COOLDOWN_MS = 15_000L
    private const val MAX_COOLDOWN_MS = 300_000L

    fun isTooManyAttemptsError(rawMessage: String?): Boolean {
        val lower = rawMessage.orEmpty().lowercase()
        return lower.contains("too many attempts") ||
            lower.contains("429") ||
            lower.contains("rate limit") ||
            lower.contains("quota") ||
            lower.contains("throttl")
    }

    fun isAttestationRejectedError(rawMessage: String?): Boolean {
        val lower = rawMessage.orEmpty().lowercase()
        return lower.contains("403") ||
            lower.contains("app attestation failed") ||
            lower.contains("token is invalid") ||
            lower.contains("invalid appcheck") ||
            lower.contains("invalid app check")
    }

    fun isNetworkError(rawMessage: String?): Boolean {
        val lower = rawMessage.orEmpty().lowercase()
        return lower.contains("network") ||
            lower.contains("unable to resolve host") ||
            lower.contains("failed to connect") ||
            lower.contains("timeout")
    }

    fun computeCooldownMillis(
        rawMessage: String?,
        consecutiveFailures: Int,
        nowMillis: Long
    ): Long {
        if (isTooManyAttemptsError(rawMessage)) {
            val shift = (consecutiveFailures - 1).coerceIn(0, 3)
            val delay = min(RATE_LIMIT_BASE_COOLDOWN_MS shl shift, MAX_COOLDOWN_MS)
            return nowMillis + delay
        }
        if (isAttestationRejectedError(rawMessage)) {
            val shift = (consecutiveFailures - 1).coerceIn(0, 3)
            val delay = min(AUTH_REJECT_COOLDOWN_MS shl shift, 120_000L)
            return nowMillis + delay
        }
        return 0L
    }

    fun sanitizeErrorMessage(
        rawMessage: String?,
        isDebugBuild: Boolean,
        cooldownUntilMillis: Long,
        nowMillis: Long
    ): String {
        val raw = rawMessage.orEmpty()
        val remainingSec = ((cooldownUntilMillis - nowMillis) / 1000L).coerceAtLeast(1L)
        return when {
            isTooManyAttemptsError(raw) ->
                "Firebase returned 'Too many attempts'. Token refresh paused for ${remainingSec}s to let quota recover. " +
                    if (isDebugBuild) {
                        "Verify this device's debug token from Logcat is registered under Firebase Console > App Check > Apps."
                    } else {
                        "Wait briefly before retrying Play Integrity verification."
                    }
            isAttestationRejectedError(raw) ->
                if (isDebugBuild) {
                    "App Check attestation rejected (HTTP 403). Ensure this device's debug token is added in Firebase Console > App Check (never delete existing tokens)."
                } else {
                    "Play Integrity attestation rejected (HTTP 403). Ensure app is installed from Google Play or SHA-256 certificate is linked in Firebase & Google Play Console."
                }
            isNetworkError(raw) ->
                "Network unavailable while verifying Firebase App Check token."
            else -> raw.take(220).ifBlank { "App Check token verification failed." }
        }
    }
}

object AppCheckManager {
    private val initLock = Any()
    private val tokenMutex = Mutex()

    private val _diagnostics = MutableStateFlow(AppCheckDiagnosticSnapshot())
    val diagnostics: StateFlow<AppCheckDiagnosticSnapshot> = _diagnostics.asStateFlow()

    @Volatile
    private var configuredOnce: Boolean = false

    fun configure(context: Context, intent: Intent?) {
        val appContext = context.applicationContext ?: context
        synchronized(initLock) {
            try {
                if (FirebaseApp.getApps(appContext).isEmpty()) {
                    FirebaseApp.initializeApp(appContext)
                }
                val app = FirebaseApp.getInstance()
                val options = app.options
                val projectId = options.projectId.orEmpty()
                val projectNumber = options.gcmSenderId.orEmpty()
                val mobilesdkAppId = options.applicationId

                val resId = appContext.resources.getIdentifier(
                    RECAPTCHA_SITE_KEY_RES,
                    "string",
                    appContext.packageName
                )
                val siteKeyConfigured = if (resId != 0) {
                    appContext.getString(resId).isNotBlank()
                } else {
                    false
                }

                val appCheck = FirebaseAppCheck.getInstance(app)
                appCheck.setTokenAutoRefreshEnabled(true)

                val installResult = VariantAppCheckInstaller.install(
                    appContext = appContext,
                    firebaseApp = app,
                    appCheck = appCheck,
                    intent = intent,
                    recaptchaSiteKeyConfigured = siteKeyConfigured
                )

                configuredOnce = installResult.initialized
                val current = _diagnostics.value
                _diagnostics.value = current.copy(
                    initialized = installResult.initialized,
                    providerType = installResult.providerType,
                    projectId = projectId,
                    projectNumber = projectNumber,
                    applicationId = BuildConfig.APPLICATION_ID,
                    mobilesdkAppId = mobilesdkAppId,
                    debugIntentTokenProvided = current.debugIntentTokenProvided || installResult.debugIntentTokenProvided,
                    hasPersistedDebugSecret = current.hasPersistedDebugSecret || installResult.hasPersistedDebugSecret,
                    recaptchaSiteKeyConfigured = installResult.recaptchaSiteKeyConfigured,
                    lastError = installResult.errorMessage ?: current.lastError
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize Firebase App Check", e)
                _diagnostics.value = _diagnostics.value.copy(
                    initialized = false,
                    lastError = e.localizedMessage ?: "App Check initialization failed."
                )
            }
        }
    }

    /**
     * Initializes App Check lazily ONLY when a Firebase AI Logic call runs from a background context
     * before MainActivity has opened. Never called in Application.onCreate or Service.onCreate so it
     * cannot race ahead of MainActivity launch Intent debug token extras.
     */
    fun ensureInitialized(context: Context) {
        if (!configuredOnce) {
            configure(context.applicationContext ?: context, null)
        }
    }

    /**
     * Clears transient offline errors once network connectivity returns while strictly respecting
     * any active App Check rate-limit cooldown.
     */
    fun onNetworkRestored() {
        val current = _diagnostics.value
        val now = System.currentTimeMillis()
        if (!current.isRateLimited && current.cooldownUntilMillis <= now &&
            current.lastError?.contains("Network", ignoreCase = true) == true
        ) {
            _diagnostics.value = current.copy(
                lastError = null,
                tokenRefreshStatus = "Ready after reconnect"
            )
        }
    }

    /**
     * Pre-flight verification before issuing a Firebase AI Logic (Gemini) request.
     * Enforces cooldown backoff so repeated AI requests never trigger 'Too many attempts'.
     */
    suspend fun verifyTokenForAiRequest(context: Context?): AppCheckDiagnosticSnapshot {
        if (context != null) {
            ensureInitialized(context)
        }
        val current = _diagnostics.value
        val now = System.currentTimeMillis()
        if (current.cooldownUntilMillis > now) {
            val remainingSec = ((current.cooldownUntilMillis - now) / 1000L).coerceAtLeast(1L)
            val msg = current.lastError ?: "App Check backoff active (${remainingSec}s remaining)."
            return current.copy(
                tokenValid = false,
                lastCheckedAtMillis = now,
                lastError = msg
            ).also { _diagnostics.value = it }
        }

        // Reuse valid unexpired token when available (> 60s remaining) without extra exchange calls.
        val exp = current.tokenExpiresAtMillis
        if (current.tokenValid == true && exp != null && exp - now > 60_000L) {
            return current
        }

        return verifyOrRefreshToken(context = context, forceRefresh = false)
    }

    /**
     * Verifies or refreshes the App Check token under a Mutex with strict rate-limit protection.
     * Never automatically spams forceRefresh=true when Firebase returned 'Too many attempts' or 403.
     */
    suspend fun verifyOrRefreshToken(
        context: Context? = null,
        forceRefresh: Boolean = false
    ): AppCheckDiagnosticSnapshot = tokenMutex.withLock {
        if (context != null) {
            ensureInitialized(context)
        }
        val now = System.currentTimeMillis()
        val current = _diagnostics.value

        if (!current.initialized) {
            val err = current.lastError ?: "Firebase App Check is not initialized."
            return current.copy(
                tokenValid = false,
                lastCheckedAtMillis = now,
                tokenRefreshStatus = "Failed: Not initialized",
                lastError = err
            ).also { _diagnostics.value = it }
        }

        if (current.cooldownUntilMillis > now) {
            val remainingSec = ((current.cooldownUntilMillis - now) / 1000L).coerceAtLeast(1L)
            val waitMsg = if (current.isRateLimited) {
                "Firebase returned 'Too many attempts'. Cooldown active (${remainingSec}s remaining)."
            } else {
                "App Check retry paused for ${remainingSec}s to prevent 'Too many attempts'."
            }
            return current.copy(
                tokenValid = false,
                lastCheckedAtMillis = now,
                tokenRefreshStatus = "Paused (${remainingSec}s backoff)",
                lastError = current.lastError ?: waitMsg
            ).also { _diagnostics.value = it }
        }

        val firstAttempt = fetchTokenInternal(forceRefresh = forceRefresh)
        if (firstAttempt.tokenValid == true || forceRefresh || firstAttempt.cooldownUntilMillis > System.currentTimeMillis()) {
            return firstAttempt
        }

        // Only perform a single force-refresh fallback if cached token was locally expired/empty (not rejected/rate-limited).
        Log.w(TAG, "Cached App Check token expired or empty; performing single controlled refresh.")
        return fetchTokenInternal(forceRefresh = true)
    }

    private suspend fun fetchTokenInternal(forceRefresh: Boolean): AppCheckDiagnosticSnapshot {
        val now = System.currentTimeMillis()
        val app = runCatching { FirebaseApp.getInstance() }.getOrNull()
        val appCheck = if (app != null) FirebaseAppCheck.getInstance(app) else FirebaseAppCheck.getInstance()

        return try {
            val tokenResult = appCheck.getAppCheckToken(forceRefresh).await()
            val hasNonEmptyToken = tokenResult.token.isNotBlank()
            val exp = tokenResult.expireTimeMillis
            val valid = hasNonEmptyToken && exp > now
            val refreshStatus = when {
                !valid -> "Token empty or expired"
                forceRefresh -> "Force refresh succeeded"
                else -> "Valid cached/active token"
            }
            _diagnostics.value.copy(
                tokenValid = valid,
                tokenExpiresAtMillis = if (exp > 0L) exp else null,
                lastCheckedAtMillis = now,
                tokenRefreshStatus = refreshStatus,
                lastTokenRefreshAtMillis = if (valid && forceRefresh) now else _diagnostics.value.lastTokenRefreshAtMillis ?: if (valid) now else null,
                isRateLimited = false,
                cooldownUntilMillis = 0L,
                consecutiveFailures = if (valid) 0 else _diagnostics.value.consecutiveFailures + 1,
                lastError = if (valid) null else "App Check token is empty or expired."
            ).also { _diagnostics.value = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val rawMsg = e.localizedMessage ?: e.javaClass.simpleName
            val prev = _diagnostics.value
            val failures = prev.consecutiveFailures + 1
            val rateLimited = AppCheckBackoffPolicy.isTooManyAttemptsError(rawMsg)
            val cooldownUntil = AppCheckBackoffPolicy.computeCooldownMillis(rawMsg, failures, now)
            val sanitized = AppCheckBackoffPolicy.sanitizeErrorMessage(
                rawMessage = rawMsg,
                isDebugBuild = BuildConfig.DEBUG,
                cooldownUntilMillis = cooldownUntil,
                nowMillis = now
            )
            Log.w(TAG, "App Check token check failed (forceRefresh=$forceRefresh, rateLimited=$rateLimited): $sanitized")
            prev.copy(
                tokenValid = false,
                lastCheckedAtMillis = now,
                tokenRefreshStatus = when {
                    rateLimited -> "Throttled: Too many attempts"
                    AppCheckBackoffPolicy.isAttestationRejectedError(rawMsg) -> "Rejected (HTTP 403)"
                    AppCheckBackoffPolicy.isNetworkError(rawMsg) -> "Network unavailable"
                    else -> "Refresh failed"
                },
                isRateLimited = rateLimited,
                cooldownUntilMillis = cooldownUntil,
                consecutiveFailures = failures,
                lastError = sanitized
            ).also { _diagnostics.value = it }
        }
    }

    internal fun sanitizeAppCheckError(e: Exception): String {
        val now = System.currentTimeMillis()
        val raw = e.localizedMessage ?: e.javaClass.simpleName
        val cooldown = AppCheckBackoffPolicy.computeCooldownMillis(raw, 1, now)
        return AppCheckBackoffPolicy.sanitizeErrorMessage(
            rawMessage = raw,
            isDebugBuild = BuildConfig.DEBUG,
            cooldownUntilMillis = cooldown,
            nowMillis = now
        )
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    AppCheckManager.configure(context, intent)
}
