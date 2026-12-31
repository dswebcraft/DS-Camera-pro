package com.example.licensing

import kotlin.math.ceil

enum class LicensePlan(val code: String, val displayName: String, val badgeLabel: String) {
    FREE("free", "Free Plan", "FREE"),
    TRIAL_7_DAY("trial_7_day", "7-Day Free Trial", "7-DAY TRIAL"),
    PRO_YEARLY("pro_yearly", "Pro Yearly (₹149/yr)", "PRO YEARLY"),
    PRO_LIFETIME("pro_lifetime", "Pro Lifetime (₹299)", "PRO LIFETIME");

    companion object {
        fun fromCode(raw: String?): LicensePlan {
            val v = raw?.trim()?.lowercase().orEmpty()
            return when {
                v.contains("lifetime") -> PRO_LIFETIME
                v.contains("year") || v == "pro" -> PRO_YEARLY
                v.contains("trial") -> TRIAL_7_DAY
                else -> FREE
            }
        }
    }
}

enum class PaymentStatus(val code: String, val displayName: String) {
    NONE("none", "Free Tier"),
    TRIAL("trial", "Trial Active"),
    PENDING_VERIFICATION("pending_verification", "Pending Verification"),
    PAID("paid", "Verified & Paid"),
    EXPIRED("expired", "Expired"),
    BLOCKED("blocked", "Account Blocked");

    companion object {
        fun fromCode(raw: String?): PaymentStatus {
            val v = raw?.trim()?.lowercase().orEmpty()
            return when {
                v.contains("block") || v.contains("suspend") || v.contains("ban") -> BLOCKED
                v.contains("paid") || v.contains("active") || v.contains("verified") -> PAID
                v.contains("pending") -> PENDING_VERIFICATION
                v.contains("trial") -> TRIAL
                v.contains("expir") -> EXPIRED
                else -> NONE
            }
        }
    }
}

enum class DeviceLockDecision {
    NOT_APPLICABLE,
    BIND_CURRENT_DEVICE,
    ALLOW_CURRENT_DEVICE,
    DENY_OTHER_DEVICE
}

/**
 * Pure policy evaluator for strict Single-Device Lock on paid Pro licenses.
 */
object SingleDeviceLockPolicy {
    fun isPaidPro(plan: LicensePlan, paymentStatus: PaymentStatus): Boolean {
        return (plan == LicensePlan.PRO_YEARLY || plan == LicensePlan.PRO_LIFETIME) &&
            paymentStatus == PaymentStatus.PAID
    }

    fun evaluate(
        plan: LicensePlan,
        paymentStatus: PaymentStatus,
        isBlocked: Boolean,
        activeDeviceId: String?,
        currentDeviceId: String
    ): DeviceLockDecision {
        if (isBlocked) return DeviceLockDecision.NOT_APPLICABLE
        if (!isPaidPro(plan, paymentStatus)) return DeviceLockDecision.NOT_APPLICABLE
        val bound = activeDeviceId?.trim().orEmpty()
        val current = currentDeviceId.trim()
        return when {
            bound.isEmpty() -> DeviceLockDecision.BIND_CURRENT_DEVICE
            current.isNotEmpty() && bound == current -> DeviceLockDecision.ALLOW_CURRENT_DEVICE
            else -> DeviceLockDecision.DENY_OTHER_DEVICE
        }
    }
}

data class LicenseAccountState(
    val email: String = "",
    val userId: String = "",
    val accessToken: String = "",
    val rawPlan: LicensePlan = LicensePlan.FREE,
    val rawPaymentStatus: PaymentStatus = PaymentStatus.NONE,
    val expiresAtEpochMs: Long? = null,
    val isBlockedByAdmin: Boolean = false,
    val trialAlreadyUsed: Boolean = false,
    val currentDeviceId: String = "",
    val currentDeviceName: String = "",
    val activeDeviceId: String = "",
    val activeDeviceName: String = "",
    val isDeviceLockedMismatch: Boolean = false,
    val lastSyncedAtMs: Long? = null,
    val tempRewardUnlockUntilMs: Long = 0L,
    val isBusy: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null
) {
    val isSignedIn: Boolean
        get() = email.isNotBlank() && (accessToken.isNotBlank() || userId.isNotBlank())

    fun isBlocked(nowMs: Long = System.currentTimeMillis()): Boolean {
        return isBlockedByAdmin || rawPaymentStatus == PaymentStatus.BLOCKED
    }

    fun isDeviceLocked(): Boolean {
        if (isDeviceLockedMismatch) return true
        return SingleDeviceLockPolicy.isPaidPro(rawPlan, rawPaymentStatus) &&
            activeDeviceId.isNotBlank() &&
            currentDeviceId.isNotBlank() &&
            activeDeviceId.trim() != currentDeviceId.trim()
    }

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (rawPlan == LicensePlan.PRO_LIFETIME) return false
        if (rawPlan == LicensePlan.FREE) return false
        val expiry = expiresAtEpochMs ?: return false
        return nowMs >= expiry
    }

    fun effectivePlan(nowMs: Long = System.currentTimeMillis()): LicensePlan {
        if (isBlocked(nowMs)) return LicensePlan.FREE
        if (isExpired(nowMs)) return LicensePlan.FREE
        if (isDeviceLocked()) return LicensePlan.FREE
        if ((rawPlan == LicensePlan.PRO_YEARLY || rawPlan == LicensePlan.PRO_LIFETIME) &&
            rawPaymentStatus != PaymentStatus.PAID
        ) {
            return LicensePlan.FREE
        }
        return rawPlan
    }

    fun effectivePaymentStatus(nowMs: Long = System.currentTimeMillis()): PaymentStatus {
        if (isBlocked(nowMs)) return PaymentStatus.BLOCKED
        if (isExpired(nowMs)) return PaymentStatus.EXPIRED
        return rawPaymentStatus
    }

    fun isProActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        return effectivePlan(nowMs) != LicensePlan.FREE
    }

    /**
     * Rewarded ad unlocks watermark-free GPS templates & Pro filters temporarily.
     */
    fun isRewardUnlockActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        return tempRewardUnlockUntilMs > nowMs
    }

    /**
     * Automatically hide ALL ads for active Pro Yearly, Pro Lifetime, or 7-Day Free Trial users.
     */
    fun shouldHideAds(nowMs: Long = System.currentTimeMillis()): Boolean {
        return isProActive(nowMs)
    }

    fun shouldShowGpsWatermarkBadge(nowMs: Long = System.currentTimeMillis()): Boolean {
        return !isProActive(nowMs) && !isRewardUnlockActive(nowMs)
    }

    fun daysRemaining(nowMs: Long = System.currentTimeMillis()): Int? {
        if (rawPlan == LicensePlan.PRO_LIFETIME) return null
        val expiry = expiresAtEpochMs ?: return null
        val diff = expiry - nowMs
        if (diff <= 0L) return 0
        return ceil(diff / (24.0 * 60.0 * 60.0 * 1000.0)).toInt()
    }
}
