package com.example.licensing

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Manages Supabase Auth + central `user_app_licenses` table sync,
 * 7-day trial activation, cross-reinstall recovery by email, auto-expiry,
 * and admin-block enforcement.
 */
class LicenseRepository(context: Context) {

    companion object {
        private const val TAG = "LicenseRepository"
        private const val PREFS_NAME = "ds_license_store"
        private const val KEY_EMAIL = "email"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_TOKEN = "access_token"
        private const val KEY_PLAN = "plan"
        private const val KEY_PAYMENT = "payment_status"
        private const val KEY_EXPIRES_AT = "expires_at_ms"
        private const val KEY_BLOCKED = "is_blocked"
        private const val KEY_TRIAL_USED = "trial_used"
        private const val KEY_LAST_SYNC = "last_sync_ms"
        private const val KEY_REWARD_UNTIL = "reward_unlock_until_ms"
        private const val DAY_MS = 24L * 60L * 60L * 1000L
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(loadCachedState())
    val state: StateFlow<LicenseAccountState> = _state.asStateFlow()

    private fun loadCachedState(): LicenseAccountState {
        val exp = prefs.getLong(KEY_EXPIRES_AT, -1L).takeIf { it > 0L }
        val sync = prefs.getLong(KEY_LAST_SYNC, -1L).takeIf { it > 0L }
        return LicenseAccountState(
            email = prefs.getString(KEY_EMAIL, "") ?: "",
            userId = prefs.getString(KEY_USER_ID, "") ?: "",
            accessToken = prefs.getString(KEY_TOKEN, "") ?: "",
            rawPlan = LicensePlan.fromCode(prefs.getString(KEY_PLAN, "free")),
            rawPaymentStatus = PaymentStatus.fromCode(prefs.getString(KEY_PAYMENT, "none")),
            expiresAtEpochMs = exp,
            isBlockedByAdmin = prefs.getBoolean(KEY_BLOCKED, false),
            trialAlreadyUsed = prefs.getBoolean(KEY_TRIAL_USED, false),
            lastSyncedAtMs = sync,
            tempRewardUnlockUntilMs = prefs.getLong(KEY_REWARD_UNTIL, 0L)
        )
    }

    private fun persistState(s: LicenseAccountState) {
        prefs.edit()
            .putString(KEY_EMAIL, s.email)
            .putString(KEY_USER_ID, s.userId)
            .putString(KEY_TOKEN, s.accessToken)
            .putString(KEY_PLAN, s.rawPlan.code)
            .putString(KEY_PAYMENT, s.rawPaymentStatus.code)
            .putLong(KEY_EXPIRES_AT, s.expiresAtEpochMs ?: -1L)
            .putBoolean(KEY_BLOCKED, s.isBlockedByAdmin)
            .putBoolean(KEY_TRIAL_USED, s.trialAlreadyUsed)
            .putLong(KEY_LAST_SYNC, s.lastSyncedAtMs ?: -1L)
            .putLong(KEY_REWARD_UNTIL, s.tempRewardUnlockUntilMs)
            .apply()
    }

    fun clearMessages() {
        _state.value = _state.value.copy(infoMessage = null, errorMessage = null)
    }

    fun grantTemporaryRewardUnlock(durationMs: Long = 30L * 60L * 1000L) {
        val until = System.currentTimeMillis() + durationMs
        val updated = _state.value.copy(
            tempRewardUnlockUntilMs = until,
            infoMessage = "Pro filters & clean GPS stamp unlocked for 30 min!"
        )
        _state.value = updated
        persistState(updated)
    }

    fun signOut() {
        val keepReward = _state.value.tempRewardUnlockUntilMs
        val cleared = LicenseAccountState(
            tempRewardUnlockUntilMs = keepReward,
            infoMessage = "Signed out."
        )
        _state.value = cleared
        persistState(cleared)
    }

    suspend fun signInWithEmailPassword(emailRaw: String, password: String): Boolean {
        val email = emailRaw.trim().lowercase(Locale.US)
        if (!email.contains("@") || password.length < 6) {
            _state.value = _state.value.copy(errorMessage = "Enter a valid email and password (min 6 chars).")
            return false
        }
        if (!LicenseConfig.isSupabaseConfigured()) {
            _state.value = _state.value.copy(
                errorMessage = "Supabase anon key is not configured yet. Add SUPABASE_ANON_KEY in AI Studio Secrets or .env."
            )
            return false
        }

        _state.value = _state.value.copy(isBusy = true, errorMessage = null, infoMessage = null)
        return withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject()
                    .put("email", email)
                    .put("password", password)
                val (code, body) = executeRequest(
                    urlStr = "${LicenseConfig.SUPABASE_URL}/auth/v1/token?grant_type=password",
                    method = "POST",
                    jsonBody = payload.toString(),
                    bearerToken = null
                )
                if (code !in 200..299) {
                    val msg = parseSupabaseError(body) ?: "Sign-in failed (HTTP $code)."
                    _state.value = _state.value.copy(isBusy = false, errorMessage = msg)
                    return@withContext false
                }
                val json = JSONObject(body)
                val token = json.optString("access_token", "")
                val userObj = json.optJSONObject("user")
                val userId = userObj?.optString("id", "") ?: ""
                val signedIn = _state.value.copy(
                    email = email,
                    userId = userId,
                    accessToken = token,
                    isBusy = false,
                    infoMessage = "Signed in. Syncing license…"
                )
                _state.value = signedIn
                persistState(signedIn)
                syncLicenseFromServer(email, token)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Sign-in error", e)
                _state.value = _state.value.copy(
                    isBusy = false,
                    errorMessage = "Network error during sign-in: ${e.localizedMessage ?: "Check connection"}"
                )
                false
            }
        }
    }

    suspend fun registerWithEmailPassword(emailRaw: String, password: String): Boolean {
        val email = emailRaw.trim().lowercase(Locale.US)
        if (!email.contains("@") || password.length < 6) {
            _state.value = _state.value.copy(errorMessage = "Enter a valid email and password (min 6 chars).")
            return false
        }
        if (!LicenseConfig.isSupabaseConfigured()) {
            _state.value = _state.value.copy(
                errorMessage = "Supabase anon key is not configured yet. Add SUPABASE_ANON_KEY in AI Studio Secrets or .env."
            )
            return false
        }

        _state.value = _state.value.copy(isBusy = true, errorMessage = null, infoMessage = null)
        return withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject()
                    .put("email", email)
                    .put("password", password)
                val (code, body) = executeRequest(
                    urlStr = "${LicenseConfig.SUPABASE_URL}/auth/v1/signup",
                    method = "POST",
                    jsonBody = payload.toString(),
                    bearerToken = null
                )
                if (code !in 200..299) {
                    val msg = parseSupabaseError(body) ?: "Registration failed (HTTP $code)."
                    _state.value = _state.value.copy(isBusy = false, errorMessage = msg)
                    return@withContext false
                }
                val json = JSONObject(body)
                val token = json.optString("access_token", "")
                val userObj = json.optJSONObject("user") ?: json
                val userId = userObj.optString("id", "")
                val registered = _state.value.copy(
                    email = email,
                    userId = userId,
                    accessToken = token,
                    isBusy = false,
                    infoMessage = if (token.isNotBlank()) "Account created! Check your license or start 7-day trial."
                    else "Account created! Please verify your email, then sign in."
                )
                _state.value = registered
                persistState(registered)
                if (token.isNotBlank()) {
                    syncLicenseFromServer(email, token)
                }
                true
            } catch (e: Exception) {
                Log.w(TAG, "Register error", e)
                _state.value = _state.value.copy(
                    isBusy = false,
                    errorMessage = "Network error during sign-up: ${e.localizedMessage ?: "Check connection"}"
                )
                false
            }
        }
    }

    suspend fun refreshLicense() {
        val current = _state.value
        if (current.email.isBlank()) {
            _state.value = current.copy(errorMessage = "Sign in with your email first to recover your license.")
            return
        }
        if (!LicenseConfig.isSupabaseConfigured()) {
            _state.value = current.copy(
                errorMessage = "Supabase anon key not configured yet. Update SUPABASE_ANON_KEY in .env or AI Studio Secrets."
            )
            return
        }
        _state.value = current.copy(isBusy = true, errorMessage = null, infoMessage = null)
        withContext(Dispatchers.IO) {
            syncLicenseFromServer(current.email, current.accessToken.takeIf { it.isNotBlank() })
        }
    }

    private fun syncLicenseFromServer(email: String, bearerToken: String?) {
        try {
            val encEmail = URLEncoder.encode(email, StandardCharsets.UTF_8.name())
            val encApp = URLEncoder.encode(LicenseConfig.APP_ID, StandardCharsets.UTF_8.name())
            val urlStr = "${LicenseConfig.SUPABASE_URL}/rest/v1/${LicenseConfig.LICENSES_TABLE}" +
                "?email=eq.$encEmail&app_id=eq.$encApp&select=*&limit=1"
            val (code, body) = executeRequest(urlStr, "GET", null, bearerToken)
            if (code !in 200..299) {
                val msg = parseSupabaseError(body) ?: "License sync failed (HTTP $code)."
                _state.value = _state.value.copy(isBusy = false, errorMessage = msg)
                return
            }
            val arr = JSONArray(body)
            if (arr.length() == 0) {
                val updated = _state.value.copy(
                    rawPlan = LicensePlan.FREE,
                    rawPaymentStatus = PaymentStatus.NONE,
                    expiresAtEpochMs = null,
                    isBlockedByAdmin = false,
                    lastSyncedAtMs = System.currentTimeMillis(),
                    isBusy = false,
                    infoMessage = "Connected. Free Plan active — start a 7-Day Trial or upgrade anytime."
                )
                _state.value = updated
                persistState(updated)
                return
            }
            val row = arr.getJSONObject(0)
            val planRaw = row.optString("plan", row.optString("license_type", "free"))
            val payRaw = row.optString("payment_status", "none")
            val blocked = row.optBoolean("is_blocked", false) ||
                row.optString("status", "").equals("blocked", ignoreCase = true)
            val expMs = parseIsoToEpochMs(
                row.optString("expires_at", row.optString("expiry_date", ""))
            )
            val trialUsed = row.optBoolean("trial_used", false) ||
                LicensePlan.fromCode(planRaw) != LicensePlan.FREE

            val updated = _state.value.copy(
                rawPlan = LicensePlan.fromCode(planRaw),
                rawPaymentStatus = PaymentStatus.fromCode(payRaw),
                expiresAtEpochMs = expMs,
                isBlockedByAdmin = blocked,
                trialAlreadyUsed = trialUsed,
                lastSyncedAtMs = System.currentTimeMillis(),
                isBusy = false,
                infoMessage = when {
                    blocked -> "Your license is currently paused by the administrator."
                    LicensePlan.fromCode(planRaw) != LicensePlan.FREE &&
                        expMs != null && expMs < System.currentTimeMillis() -> "Your plan has expired. Renew to unlock Pro."
                    LicensePlan.fromCode(planRaw) != LicensePlan.FREE -> "License verified & synced!"
                    else -> "License synced."
                }
            )
            _state.value = updated
            persistState(updated)
        } catch (e: Exception) {
            Log.w(TAG, "License sync exception", e)
            _state.value = _state.value.copy(
                isBusy = false,
                errorMessage = "Could not reach Supabase: ${e.localizedMessage ?: "Offline"}"
            )
        }
    }

    suspend fun startSevenDayTrial() {
        val current = _state.value
        if (current.trialAlreadyUsed) {
            _state.value = current.copy(errorMessage = "7-Day Free Trial was already used on this account.")
            return
        }
        val now = System.currentTimeMillis()
        val expiresAt = now + LicenseConfig.TRIAL_DURATION_DAYS * DAY_MS

        if (current.email.isNotBlank() && LicenseConfig.isSupabaseConfigured()) {
            _state.value = current.copy(isBusy = true, errorMessage = null)
            withContext(Dispatchers.IO) {
                try {
                    val row = JSONObject()
                        .put("email", current.email)
                        .put("app_id", LicenseConfig.APP_ID)
                        .put("plan", LicensePlan.TRIAL_7_DAY.code)
                        .put("payment_status", PaymentStatus.TRIAL.code)
                        .put("expires_at", formatEpochToIsoUtc(expiresAt))
                        .put("trial_used", true)
                        .put("is_blocked", false)
                    val (code, body) = executeRequest(
                        urlStr = "${LicenseConfig.SUPABASE_URL}/rest/v1/${LicenseConfig.LICENSES_TABLE}",
                        method = "POST",
                        jsonBody = row.toString(),
                        bearerToken = current.accessToken.takeIf { it.isNotBlank() },
                        extraHeaders = mapOf("Prefer" to "resolution=merge-duplicates,return=representation")
                    )
                    if (code !in 200..299) {
                        val msg = parseSupabaseError(body) ?: "Could not start server trial (HTTP $code)."
                        _state.value = current.copy(isBusy = false, errorMessage = msg)
                        return@withContext
                    }
                    val updated = current.copy(
                        rawPlan = LicensePlan.TRIAL_7_DAY,
                        rawPaymentStatus = PaymentStatus.TRIAL,
                        expiresAtEpochMs = expiresAt,
                        trialAlreadyUsed = true,
                        lastSyncedAtMs = now,
                        isBusy = false,
                        infoMessage = "7-Day Free Trial activated! All Pro features & Ad-Free unlocked."
                    )
                    _state.value = updated
                    persistState(updated)
                } catch (e: Exception) {
                    _state.value = current.copy(
                        isBusy = false,
                        errorMessage = "Network error starting trial: ${e.localizedMessage}"
                    )
                }
            }
        } else {
            // Allow local 7-day trial preview when user hasn't configured Supabase keys yet
            val updated = current.copy(
                rawPlan = LicensePlan.TRIAL_7_DAY,
                rawPaymentStatus = PaymentStatus.TRIAL,
                expiresAtEpochMs = expiresAt,
                trialAlreadyUsed = true,
                lastSyncedAtMs = now,
                infoMessage = "7-Day Trial started locally. Sign in with Supabase to sync across reinstalls."
            )
            _state.value = updated
            persistState(updated)
        }
    }

    private fun executeRequest(
        urlStr: String,
        method: String,
        jsonBody: String?,
        bearerToken: String?,
        extraHeaders: Map<String, String> = emptyMap()
    ): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("apikey", LicenseConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                val auth = if (!bearerToken.isNullOrBlank()) bearerToken else LicenseConfig.SUPABASE_ANON_KEY
                setRequestProperty("Authorization", "Bearer $auth")
                extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                if (jsonBody != null) {
                    doOutput = true
                    outputStream.use { it.write(jsonBody.toByteArray(StandardCharsets.UTF_8)) }
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            code to body
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseSupabaseError(body: String): String? {
        return runCatching {
            val obj = JSONObject(body)
            obj.optString("error_description")
                .ifBlank { obj.optString("msg") }
                .ifBlank { obj.optString("message") }
                .ifBlank { null }
        }.getOrNull()
    }

    private fun parseIsoToEpochMs(raw: String): Long? {
        if (raw.isBlank() || raw == "null") return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSX",
            "yyyy-MM-dd'T'HH:mm:ssX",
            "yyyy-MM-dd"
        )
        for (p in patterns) {
            runCatching {
                val fmt = SimpleDateFormat(p, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                return fmt.parse(raw)?.time
            }
        }
        return null
    }

    private fun formatEpochToIsoUtc(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(epochMs))
    }
}
