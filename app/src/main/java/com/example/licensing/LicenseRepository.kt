package com.example.licensing

import android.content.Context
import android.os.Build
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
import java.util.UUID

/**
 * Manages Supabase Auth + central `user_app_licenses` table sync,
 * persistent per-install device ID, strict Single-Device Lock enforcement
 * on paid Pro plans, 7-day trial activation, auto-expiry, and admin blocks.
 */
class LicenseRepository(context: Context) {

    companion object {
        private const val TAG = "LicenseRepository"
        private const val PREFS_NAME = "ds_license_store"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_EMAIL = "email"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_TOKEN = "access_token"
        private const val KEY_PLAN = "plan"
        private const val KEY_PAYMENT = "payment_status"
        private const val KEY_EXPIRES_AT = "expires_at_ms"
        private const val KEY_BLOCKED = "is_blocked"
        private const val KEY_TRIAL_USED = "trial_used"
        private const val KEY_ACTIVE_DEVICE_ID = "active_device_id"
        private const val KEY_ACTIVE_DEVICE_NAME = "active_device_name"
        private const val KEY_DEVICE_LOCKED_MISMATCH = "device_locked_mismatch"
        private const val KEY_LAST_SYNC = "last_sync_ms"
        private const val KEY_REWARD_UNTIL = "reward_unlock_until_ms"
        private const val DAY_MS = 24L * 60L * 60L * 1000L
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val deviceId: String = getOrCreateDeviceId()
    val deviceName: String = readDeviceModelName()

    private val _state = MutableStateFlow(loadCachedState())
    val state: StateFlow<LicenseAccountState> = _state.asStateFlow()

    private fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, "")?.trim().orEmpty()
        if (existing.isNotBlank()) return existing
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
        return generated
    }

    private fun readDeviceModelName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val prettyManufacturer = manufacturer.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString()
        }
        return when {
            model.isBlank() && prettyManufacturer.isBlank() -> "Android Device"
            model.startsWith(prettyManufacturer, ignoreCase = true) -> model
            prettyManufacturer.isBlank() -> model
            else -> "$prettyManufacturer $model"
        }
    }

    private fun loadCachedState(): LicenseAccountState {
        val exp = prefs.getLong(KEY_EXPIRES_AT, -1L).takeIf { it > 0L }
        val sync = prefs.getLong(KEY_LAST_SYNC, -1L).takeIf { it > 0L }
        val blocked = prefs.getBoolean(KEY_BLOCKED, false)
        val mismatch = prefs.getBoolean(KEY_DEVICE_LOCKED_MISMATCH, false)
        return LicenseAccountState(
            email = prefs.getString(KEY_EMAIL, "") ?: "",
            userId = prefs.getString(KEY_USER_ID, "") ?: "",
            accessToken = prefs.getString(KEY_TOKEN, "") ?: "",
            rawPlan = LicensePlan.fromCode(prefs.getString(KEY_PLAN, "free")),
            rawPaymentStatus = PaymentStatus.fromCode(prefs.getString(KEY_PAYMENT, "none")),
            expiresAtEpochMs = exp,
            isBlockedByAdmin = blocked,
            trialAlreadyUsed = prefs.getBoolean(KEY_TRIAL_USED, false),
            currentDeviceId = deviceId,
            currentDeviceName = deviceName,
            activeDeviceId = prefs.getString(KEY_ACTIVE_DEVICE_ID, "") ?: "",
            activeDeviceName = prefs.getString(KEY_ACTIVE_DEVICE_NAME, "") ?: "",
            isDeviceLockedMismatch = mismatch,
            lastSyncedAtMs = sync,
            tempRewardUnlockUntilMs = prefs.getLong(KEY_REWARD_UNTIL, 0L),
            errorMessage = when {
                blocked -> LicenseConfig.MESSAGE_ACCOUNT_BLOCKED
                mismatch -> LicenseConfig.MESSAGE_DEVICE_LOCKED
                else -> null
            }
        )
    }

    private fun persistState(s: LicenseAccountState) {
        prefs.edit()
            .putString(KEY_DEVICE_ID, deviceId)
            .putString(KEY_EMAIL, s.email)
            .putString(KEY_USER_ID, s.userId)
            .putString(KEY_TOKEN, s.accessToken)
            .putString(KEY_PLAN, s.rawPlan.code)
            .putString(KEY_PAYMENT, s.rawPaymentStatus.code)
            .putLong(KEY_EXPIRES_AT, s.expiresAtEpochMs ?: -1L)
            .putBoolean(KEY_BLOCKED, s.isBlockedByAdmin)
            .putBoolean(KEY_TRIAL_USED, s.trialAlreadyUsed)
            .putString(KEY_ACTIVE_DEVICE_ID, s.activeDeviceId)
            .putString(KEY_ACTIVE_DEVICE_NAME, s.activeDeviceName)
            .putBoolean(KEY_DEVICE_LOCKED_MISMATCH, s.isDeviceLockedMismatch)
            .putLong(KEY_LAST_SYNC, s.lastSyncedAtMs ?: -1L)
            .putLong(KEY_REWARD_UNTIL, s.tempRewardUnlockUntilMs)
            .apply()
    }

    fun clearMessages() {
        val current = _state.value
        val keptError = when {
            current.isBlocked() -> LicenseConfig.MESSAGE_ACCOUNT_BLOCKED
            current.isDeviceLocked() -> LicenseConfig.MESSAGE_DEVICE_LOCKED
            else -> null
        }
        _state.value = current.copy(infoMessage = null, errorMessage = keptError)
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
            currentDeviceId = deviceId,
            currentDeviceName = deviceName,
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
                    currentDeviceId = deviceId,
                    currentDeviceName = deviceName,
                    isBusy = true,
                    infoMessage = "Signed in. Verifying license & device lock…"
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
                    currentDeviceId = deviceId,
                    currentDeviceName = deviceName,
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
            val now = System.currentTimeMillis()
            if (arr.length() == 0) {
                val updated = _state.value.copy(
                    rawPlan = LicensePlan.FREE,
                    rawPaymentStatus = PaymentStatus.NONE,
                    expiresAtEpochMs = null,
                    isBlockedByAdmin = false,
                    currentDeviceId = deviceId,
                    currentDeviceName = deviceName,
                    activeDeviceId = "",
                    activeDeviceName = "",
                    isDeviceLockedMismatch = false,
                    lastSyncedAtMs = now,
                    isBusy = false,
                    errorMessage = null,
                    infoMessage = "Connected. Free Plan active — start a 7-Day Trial or upgrade anytime."
                )
                _state.value = updated
                persistState(updated)
                return
            }

            val row = arr.getJSONObject(0)
            val planRaw = row.optString("plan", row.optString("license_type", "free"))
            val payRaw = row.optString("payment_status", "none")
            val parsedPlan = LicensePlan.fromCode(planRaw)
            val parsedPayment = PaymentStatus.fromCode(payRaw)
            val blocked = row.optBoolean("is_blocked", false) ||
                row.optString("status", "").equals("blocked", ignoreCase = true)
            val expMs = parseIsoToEpochMs(
                row.optString("expires_at", row.optString("expiry_date", ""))
            )
            val trialUsed = row.optBoolean("trial_used", false) || parsedPlan != LicensePlan.FREE
            val serverActiveDeviceId = row.optString("active_device_id", "")
                .takeUnless { it == "null" }
                .orEmpty()
                .trim()
            val serverActiveDeviceName = row.optString("device_name", "")
                .takeUnless { it == "null" }
                .orEmpty()
                .trim()

            // Rule 1: Admin Block always takes precedence
            if (blocked) {
                val blockedState = _state.value.copy(
                    rawPlan = parsedPlan,
                    rawPaymentStatus = PaymentStatus.BLOCKED,
                    expiresAtEpochMs = expMs,
                    isBlockedByAdmin = true,
                    trialAlreadyUsed = trialUsed,
                    currentDeviceId = deviceId,
                    currentDeviceName = deviceName,
                    activeDeviceId = serverActiveDeviceId,
                    activeDeviceName = serverActiveDeviceName,
                    isDeviceLockedMismatch = false,
                    lastSyncedAtMs = now,
                    isBusy = false,
                    infoMessage = null,
                    errorMessage = LicenseConfig.MESSAGE_ACCOUNT_BLOCKED
                )
                _state.value = blockedState
                persistState(blockedState)
                return
            }

            // Rule 2: Strict Single-Device Lock for Paid Pro (pro_yearly / pro_lifetime + paid)
            val decision = SingleDeviceLockPolicy.evaluate(
                plan = parsedPlan,
                paymentStatus = parsedPayment,
                isBlocked = false,
                activeDeviceId = serverActiveDeviceId,
                currentDeviceId = deviceId
            )

            when (decision) {
                DeviceLockDecision.BIND_CURRENT_DEVICE -> {
                    val bindResult = bindCurrentDeviceAtomically(encEmail, encApp, bearerToken)
                    when (bindResult) {
                        is BindResult.Bound -> {
                            val unlocked = _state.value.copy(
                                rawPlan = parsedPlan,
                                rawPaymentStatus = parsedPayment,
                                expiresAtEpochMs = expMs,
                                isBlockedByAdmin = false,
                                trialAlreadyUsed = trialUsed,
                                currentDeviceId = deviceId,
                                currentDeviceName = deviceName,
                                activeDeviceId = deviceId,
                                activeDeviceName = deviceName,
                                isDeviceLockedMismatch = false,
                                lastSyncedAtMs = now,
                                isBusy = false,
                                errorMessage = null,
                                infoMessage = if (expMs != null && expMs < now && parsedPlan != LicensePlan.PRO_LIFETIME) {
                                    "Your plan has expired. Renew to unlock Pro."
                                } else {
                                    "Pro unlocked & securely bound to $deviceName!"
                                }
                            )
                            _state.value = unlocked
                            persistState(unlocked)
                        }
                        is BindResult.AlreadyClaimedByOtherDevice -> {
                            val locked = _state.value.copy(
                                rawPlan = parsedPlan,
                                rawPaymentStatus = parsedPayment,
                                expiresAtEpochMs = expMs,
                                isBlockedByAdmin = false,
                                trialAlreadyUsed = trialUsed,
                                currentDeviceId = deviceId,
                                currentDeviceName = deviceName,
                                activeDeviceId = bindResult.otherDeviceId,
                                activeDeviceName = bindResult.otherDeviceName,
                                isDeviceLockedMismatch = true,
                                lastSyncedAtMs = now,
                                isBusy = false,
                                infoMessage = null,
                                errorMessage = LicenseConfig.MESSAGE_DEVICE_LOCKED
                            )
                            _state.value = locked
                            persistState(locked)
                        }
                        is BindResult.Failed -> {
                            // Fail closed: never unlock Pro until server device binding succeeds
                            val failed = _state.value.copy(
                                rawPlan = LicensePlan.FREE,
                                rawPaymentStatus = parsedPayment,
                                expiresAtEpochMs = expMs,
                                isBlockedByAdmin = false,
                                trialAlreadyUsed = trialUsed,
                                currentDeviceId = deviceId,
                                currentDeviceName = deviceName,
                                isDeviceLockedMismatch = false,
                                lastSyncedAtMs = now,
                                isBusy = false,
                                infoMessage = null,
                                errorMessage = bindResult.message
                            )
                            _state.value = failed
                            persistState(failed)
                        }
                    }
                }

                DeviceLockDecision.ALLOW_CURRENT_DEVICE -> {
                    val unlocked = _state.value.copy(
                        rawPlan = parsedPlan,
                        rawPaymentStatus = parsedPayment,
                        expiresAtEpochMs = expMs,
                        isBlockedByAdmin = false,
                        trialAlreadyUsed = trialUsed,
                        currentDeviceId = deviceId,
                        currentDeviceName = deviceName,
                        activeDeviceId = serverActiveDeviceId,
                        activeDeviceName = serverActiveDeviceName.ifBlank { deviceName },
                        isDeviceLockedMismatch = false,
                        lastSyncedAtMs = now,
                        isBusy = false,
                        errorMessage = null,
                        infoMessage = if (expMs != null && expMs < now && parsedPlan != LicensePlan.PRO_LIFETIME) {
                            "Your plan has expired. Renew to unlock Pro."
                        } else {
                            "License verified on $deviceName!"
                        }
                    )
                    _state.value = unlocked
                    persistState(unlocked)
                }

                DeviceLockDecision.DENY_OTHER_DEVICE -> {
                    val locked = _state.value.copy(
                        rawPlan = parsedPlan,
                        rawPaymentStatus = parsedPayment,
                        expiresAtEpochMs = expMs,
                        isBlockedByAdmin = false,
                        trialAlreadyUsed = trialUsed,
                        currentDeviceId = deviceId,
                        currentDeviceName = deviceName,
                        activeDeviceId = serverActiveDeviceId,
                        activeDeviceName = serverActiveDeviceName,
                        isDeviceLockedMismatch = true,
                        lastSyncedAtMs = now,
                        isBusy = false,
                        infoMessage = null,
                        errorMessage = LicenseConfig.MESSAGE_DEVICE_LOCKED
                    )
                    _state.value = locked
                    persistState(locked)
                }

                DeviceLockDecision.NOT_APPLICABLE -> {
                    val updated = _state.value.copy(
                        rawPlan = parsedPlan,
                        rawPaymentStatus = parsedPayment,
                        expiresAtEpochMs = expMs,
                        isBlockedByAdmin = false,
                        trialAlreadyUsed = trialUsed,
                        currentDeviceId = deviceId,
                        currentDeviceName = deviceName,
                        activeDeviceId = serverActiveDeviceId,
                        activeDeviceName = serverActiveDeviceName,
                        isDeviceLockedMismatch = false,
                        lastSyncedAtMs = now,
                        isBusy = false,
                        errorMessage = null,
                        infoMessage = when {
                            parsedPlan != LicensePlan.FREE && expMs != null && expMs < now ->
                                "Your plan has expired. Renew to unlock Pro."
                            parsedPayment == PaymentStatus.PENDING_VERIFICATION ->
                                "Payment verification pending. We will activate your plan shortly."
                            parsedPlan == LicensePlan.TRIAL_7_DAY -> "7-Day Trial synced!"
                            else -> "License synced."
                        }
                    )
                    _state.value = updated
                    persistState(updated)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "License sync exception", e)
            _state.value = _state.value.copy(
                isBusy = false,
                errorMessage = "Could not reach Supabase: ${e.localizedMessage ?: "Offline"}"
            )
        }
    }

    private sealed class BindResult {
        data object Bound : BindResult()
        data class AlreadyClaimedByOtherDevice(val otherDeviceId: String, val otherDeviceName: String) : BindResult()
        data class Failed(val message: String) : BindResult()
    }

    /**
     * Atomically binds `active_device_id` and `device_name` ONLY if `active_device_id`
     * is currently null or empty on Supabase (prevents simultaneous two-phone claim races).
     */
    private fun bindCurrentDeviceAtomically(
        encEmail: String,
        encApp: String,
        bearerToken: String?
    ): BindResult {
        val patchUrl = "${LicenseConfig.SUPABASE_URL}/rest/v1/${LicenseConfig.LICENSES_TABLE}" +
            "?email=eq.$encEmail&app_id=eq.$encApp&or=(active_device_id.is.null,active_device_id.eq.)"
        val payload = JSONObject()
            .put("active_device_id", deviceId)
            .put("device_name", deviceName)
        val (code, body) = executeRequest(
            urlStr = patchUrl,
            method = "PATCH",
            jsonBody = payload.toString(),
            bearerToken = bearerToken,
            extraHeaders = mapOf("Prefer" to "return=representation")
        )
        if (code !in 200..299) {
            val msg = parseSupabaseError(body) ?: "Could not bind device to license (HTTP $code)."
            Log.w(TAG, "Device bind PATCH failed: HTTP $code $body")
            return BindResult.Failed(msg)
        }
        val rows = runCatching { JSONArray(body) }.getOrNull()
        if (rows != null && rows.length() > 0) {
            val updatedRow = rows.getJSONObject(0)
            val boundId = updatedRow.optString("active_device_id", "")
                .takeUnless { it == "null" }
                .orEmpty()
                .trim()
            val boundName = updatedRow.optString("device_name", "")
                .takeUnless { it == "null" }
                .orEmpty()
                .trim()
            return if (boundId == deviceId) {
                BindResult.Bound
            } else {
                BindResult.AlreadyClaimedByOtherDevice(boundId, boundName)
            }
        }
        // Conditional PATCH matched 0 rows → another device claimed it between GET and PATCH
        return BindResult.AlreadyClaimedByOtherDevice("other", "Another device")
    }

    suspend fun startSevenDayTrial() {
        val current = _state.value
        if (current.isBlocked()) {
            _state.value = current.copy(errorMessage = LicenseConfig.MESSAGE_ACCOUNT_BLOCKED)
            return
        }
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
                        isDeviceLockedMismatch = false,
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
