package com.example.ai

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class PersonalGeminiConfig(
    val enabled: Boolean = false,
    val apiKey: String = "",
    val modelName: String = PersonalGeminiDefaults.DEFAULT_MODEL,
    val endpoint: String = PersonalGeminiDefaults.DEFAULT_ENDPOINT,
    val lastTestSuccess: Boolean? = null,
    val lastTestMessage: String = "",
    val lastTestedAtMillis: Long = 0L,
    val configSaved: Boolean = false
)

data class PersonalGeminiPublicStatus(
    val enabled: Boolean = false,
    val hasApiKey: Boolean = false,
    val maskedKeyPreview: String = "",
    val modelName: String = PersonalGeminiDefaults.DEFAULT_MODEL,
    val endpoint: String = PersonalGeminiDefaults.DEFAULT_ENDPOINT,
    val lastTestSuccess: Boolean? = null,
    val lastTestMessage: String = "",
    val lastTestedAtMillis: Long = 0L,
    val configSaved: Boolean = false
) {
    val isReadyForUse: Boolean
        get() = enabled && hasApiKey && modelName.isNotBlank() && endpoint.startsWith("https://", ignoreCase = true)
}

object PersonalGeminiDefaults {
    const val DEFAULT_MODEL = "gemini-2.5-flash"
    const val DEFAULT_ENDPOINT = "https://generativelanguage.googleapis.com"
    val SUGGESTED_MODELS = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash",
        "gemini-4-hydrogen"
    )

    fun maskApiKey(rawKey: String): String {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length <= 8) return "••••••••"
        return "${trimmed.take(4)}••••${trimmed.takeLast(4)}"
    }

    fun validateEndpoint(rawEndpoint: String): Result<String> {
        val clean = rawEndpoint.trim().ifEmpty { DEFAULT_ENDPOINT }.trimEnd('/')
        val uri = runCatching { java.net.URI(clean) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid Gemini endpoint URL."))
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Endpoint must use HTTPS for credential security."))
        }
        val host = uri.host?.lowercase().orEmpty()
        if (host.isBlank() ||
            host == "localhost" ||
            host.startsWith("127.") ||
            host.startsWith("10.") ||
            host.startsWith("192.168.") ||
            host == "169.254.169.254"
        ) {
            return Result.failure(IllegalArgumentException("Unsupported or private endpoint host: $host"))
        }
        return Result.success(clean)
    }
}

/**
 * Isolated per-user Android Keystore AES-256-GCM credential store.
 * Raw API keys remain encrypted on-device in MODE_PRIVATE prefs (excluded from cloud backup)
 * and are never written to Firestore, Room, logs, or analytics.
 */
class PersonalGeminiCredentialStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _statusByUser = MutableStateFlow<Map<String, PersonalGeminiPublicStatus>>(emptyMap())
    val statusByUser: StateFlow<Map<String, PersonalGeminiPublicStatus>> = _statusByUser.asStateFlow()

    fun loadConfig(userId: String): PersonalGeminiConfig {
        if (userId.isBlank()) return PersonalGeminiConfig()
        val prefix = keyPrefix(userId)
        val encryptedKey = prefs.getString("${prefix}enc_api_key", "").orEmpty()
        val decryptedKey = if (encryptedKey.isNotBlank()) {
            decryptSecret(encryptedKey).orEmpty()
        } else {
            ""
        }
        val cfg = PersonalGeminiConfig(
            enabled = prefs.getBoolean("${prefix}enabled", false),
            apiKey = decryptedKey,
            modelName = prefs.getString("${prefix}model", PersonalGeminiDefaults.DEFAULT_MODEL)
                ?.ifBlank { PersonalGeminiDefaults.DEFAULT_MODEL }
                ?: PersonalGeminiDefaults.DEFAULT_MODEL,
            endpoint = prefs.getString("${prefix}endpoint", PersonalGeminiDefaults.DEFAULT_ENDPOINT)
                ?.ifBlank { PersonalGeminiDefaults.DEFAULT_ENDPOINT }
                ?: PersonalGeminiDefaults.DEFAULT_ENDPOINT,
            lastTestSuccess = if (prefs.contains("${prefix}test_ok")) {
                prefs.getBoolean("${prefix}test_ok", false)
            } else null,
            lastTestMessage = prefs.getString("${prefix}test_msg", "").orEmpty(),
            lastTestedAtMillis = prefs.getLong("${prefix}test_time", 0L),
            configSaved = prefs.getBoolean("${prefix}saved", false)
        )
        publishStatus(userId, cfg)
        return cfg
    }

    fun getPublicStatus(userId: String): PersonalGeminiPublicStatus {
        return _statusByUser.value[userId] ?: loadConfig(userId).toPublicStatus()
    }

    fun saveConfig(
        userId: String,
        enabled: Boolean,
        apiKey: String,
        modelName: String,
        endpoint: String
    ): Result<PersonalGeminiPublicStatus> {
        if (userId.isBlank()) {
            return Result.failure(IllegalStateException("Authenticated user required."))
        }
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return Result.failure(IllegalArgumentException("Please enter your Gemini API key."))
        }
        val cleanModel = modelName.trim().ifEmpty { PersonalGeminiDefaults.DEFAULT_MODEL }
        val validEndpoint = PersonalGeminiDefaults.validateEndpoint(endpoint).getOrElse {
            return Result.failure(it)
        }
        val encrypted = encryptSecret(cleanKey)
            ?: return Result.failure(IllegalStateException("Android Keystore encryption failed."))

        val prefix = keyPrefix(userId)
        prefs.edit()
            .putBoolean("${prefix}enabled", enabled)
            .putString("${prefix}enc_api_key", encrypted)
            .putString("${prefix}model", cleanModel)
            .putString("${prefix}endpoint", validEndpoint)
            .putBoolean("${prefix}saved", true)
            .apply()

        val updated = loadConfig(userId).toPublicStatus()
        publishStatus(userId, updated)
        return Result.success(updated)
    }

    fun updateTestResult(
        userId: String,
        success: Boolean,
        message: String,
        testedAtMillis: Long = System.currentTimeMillis()
    ) {
        if (userId.isBlank()) return
        val prefix = keyPrefix(userId)
        prefs.edit()
            .putBoolean("${prefix}test_ok", success)
            .putString("${prefix}test_msg", message.take(240))
            .putLong("${prefix}test_time", testedAtMillis)
            .apply()
        val updated = loadConfig(userId).toPublicStatus()
        publishStatus(userId, updated)
    }

    fun deleteConfig(userId: String) {
        if (userId.isBlank()) return
        val prefix = keyPrefix(userId)
        prefs.edit()
            .remove("${prefix}enabled")
            .remove("${prefix}enc_api_key")
            .remove("${prefix}model")
            .remove("${prefix}endpoint")
            .remove("${prefix}test_ok")
            .remove("${prefix}test_msg")
            .remove("${prefix}test_time")
            .remove("${prefix}saved")
            .apply()
        publishStatus(userId, PersonalGeminiPublicStatus())
    }

    private fun publishStatus(userId: String, config: PersonalGeminiConfig) {
        publishStatus(userId, config.toPublicStatus())
    }

    private fun publishStatus(userId: String, status: PersonalGeminiPublicStatus) {
        _statusByUser.value = _statusByUser.value.toMutableMap().apply { put(userId, status) }
    }

    private fun PersonalGeminiConfig.toPublicStatus(): PersonalGeminiPublicStatus =
        PersonalGeminiPublicStatus(
            enabled = enabled,
            hasApiKey = apiKey.isNotBlank(),
            maskedKeyPreview = PersonalGeminiDefaults.maskApiKey(apiKey),
            modelName = modelName,
            endpoint = endpoint,
            lastTestSuccess = lastTestSuccess,
            lastTestMessage = lastTestMessage,
            lastTestedAtMillis = lastTestedAtMillis,
            configSaved = configSaved && apiKey.isNotBlank()
        )

    private fun keyPrefix(userId: String): String {
        val safeUid = userId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
        return "u_${safeUid}_"
    }

    private fun getOrCreateAesKey(): SecretKey? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            if (existing != null) return existing

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey()
        }.getOrNull()
    }

    private fun encryptSecret(plainText: String): String? {
        val secretKey = getOrCreateAesKey() ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherText.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherText, 0, combined, 1 + iv.size, cipherText.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun decryptSecret(encoded: String): String? {
        val secretKey = getOrCreateAesKey() ?: return null
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val ivLen = combined[0].toInt() and 0xFF
            if (ivLen !in 12..16 || combined.size <= 1 + ivLen) return null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val cipherText = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "assist_auto_personal_ai_keystore_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "assist_auto_personal_gemini_aes_key_v1"
        private const val AES_GCM_TRANSFORM = "AES/GCM/NoPadding"
    }
}

sealed interface PersonalConnectionTestResult {
    data class Success(val modelName: String, val responsePreview: String) : PersonalConnectionTestResult
    data class Failure(val errorMessage: String) : PersonalConnectionTestResult
}

/**
 * Direct HTTPS client for a user's own personal Gemini API configuration (used ONLY when
 * Admin Gemini is turned OFF and the user has provided their own API credentials).
 * Sends the API key strictly in the `x-goog-api-key` HTTP header, never in URLs or logs.
 */
object PersonalGeminiRestClient {

    suspend fun testConnection(
        apiKey: String,
        modelName: String,
        endpoint: String
    ): PersonalConnectionTestResult {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return PersonalConnectionTestResult.Failure("API key is empty.")
        }
        val cleanModel = modelName.trim().ifEmpty { PersonalGeminiDefaults.DEFAULT_MODEL }
        val baseUrl = PersonalGeminiDefaults.validateEndpoint(endpoint).getOrElse {
            return PersonalConnectionTestResult.Failure(it.message ?: "Invalid endpoint URL.")
        }

        return when (
            val call = executeGenerateContent(
                apiKey = cleanKey,
                modelName = cleanModel,
                endpoint = baseUrl,
                systemInstruction = "Respond with plain text only.",
                prompt = "Reply strictly with OK.",
                jsonResponse = false
            )
        ) {
            is RestCallResult.Success -> PersonalConnectionTestResult.Success(
                modelName = cleanModel,
                responsePreview = call.text.take(60)
            )
            is RestCallResult.Failure -> PersonalConnectionTestResult.Failure(call.message)
        }
    }

    suspend fun generateSmartContent(
        apiKey: String,
        modelName: String,
        endpoint: String,
        systemInstruction: String,
        prompt: String
    ): RestCallResult = executeGenerateContent(
        apiKey = apiKey,
        modelName = modelName,
        endpoint = endpoint,
        systemInstruction = systemInstruction,
        prompt = prompt,
        jsonResponse = true
    )

    sealed interface RestCallResult {
        data class Success(val text: String) : RestCallResult
        data class Failure(
            val message: String,
            val httpCode: Int = 0,
            val isOffline: Boolean = false,
            val isTimeout: Boolean = false,
            val isQuota: Boolean = false,
            val isAuthError: Boolean = false
        ) : RestCallResult
    }

    private suspend fun executeGenerateContent(
        apiKey: String,
        modelName: String,
        endpoint: String,
        systemInstruction: String,
        prompt: String,
        jsonResponse: Boolean
    ): RestCallResult = withContext(Dispatchers.IO) {
        val validEndpoint = PersonalGeminiDefaults.validateEndpoint(endpoint).getOrElse {
            return@withContext RestCallResult.Failure(it.message ?: "Invalid HTTPS endpoint")
        }
        val encodedModel = Uri.encode(modelName.trim().removePrefix("models/"))
        val requestUrl = "$validEndpoint/v1beta/models/$encodedModel:generateContent"

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(requestUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 25_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }

            val bodyJson = JSONObject().apply {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("maxOutputTokens", 400)
                        put("temperature", 0.4)
                        if (jsonResponse) {
                            put("responseMimeType", "application/json")
                        }
                    }
                )
            }.toString()

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(bodyJson)
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val rawResponse = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }

            if (code in 200..299) {
                val parsedText = extractCandidateText(rawResponse)
                if (parsedText.isBlank()) {
                    RestCallResult.Failure("Personal Gemini API returned an empty response.", httpCode = code)
                } else {
                    RestCallResult.Success(parsedText)
                }
            } else {
                val apiError = extractApiErrorMessage(rawResponse)
                val lower = apiError.lowercase()
                when (code) {
                    400 -> RestCallResult.Failure(
                        message = if (lower.contains("api key") || lower.contains("key")) {
                            "Invalid Gemini API key. Check your key in About."
                        } else {
                            "Bad request ($code): ${apiError.ifBlank { "Check model name or request format." }}"
                        },
                        httpCode = code,
                        isAuthError = lower.contains("key")
                    )
                    401, 403 -> RestCallResult.Failure(
                        message = "Authentication failed ($code): API key rejected or lacks Gemini access.",
                        httpCode = code,
                        isAuthError = true
                    )
                    404 -> RestCallResult.Failure(
                        message = "Model '$modelName' not found at endpoint ($code).",
                        httpCode = code
                    )
                    429 -> RestCallResult.Failure(
                        message = "Personal Gemini quota or rate limit exceeded (429).",
                        httpCode = code,
                        isQuota = true
                    )
                    else -> RestCallResult.Failure(
                        message = "Gemini API error ($code): ${apiError.ifBlank { "Unexpected HTTP failure" }}",
                        httpCode = code
                    )
                }
            }
        } catch (e: java.net.SocketTimeoutException) {
            RestCallResult.Failure("Personal Gemini connection timed out.", isTimeout = true)
        } catch (e: java.net.UnknownHostException) {
            RestCallResult.Failure("Network unavailable or unreachable Gemini host.", isOffline = true)
        } catch (e: Exception) {
            val msg = e.localizedMessage ?: e.javaClass.simpleName
            val offline = msg.contains("network", ignoreCase = true) ||
                msg.contains("connect", ignoreCase = true)
            RestCallResult.Failure(
                message = "Personal Gemini error: ${msg.take(180)}",
                isOffline = offline
            )
        } finally {
            conn?.disconnect()
        }
    }

    private fun extractCandidateText(rawJson: String): String {
        return runCatching {
            val root = JSONObject(rawJson)
            val candidates = root.optJSONArray("candidates") ?: return ""
            if (candidates.length() == 0) return ""
            val content = candidates.getJSONObject(0).optJSONObject("content") ?: return ""
            val parts = content.optJSONArray("parts") ?: return ""
            buildString {
                for (i in 0 until parts.length()) {
                    val partText = parts.getJSONObject(i).optString("text")
                    if (partText.isNotEmpty()) append(partText)
                }
            }.trim()
        }.getOrDefault("")
    }

    private fun extractApiErrorMessage(rawJson: String): String {
        return runCatching {
            JSONObject(rawJson).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault(rawJson.take(180)).take(200)
    }
}
