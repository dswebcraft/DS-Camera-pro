package com.example.licensing

import com.example.BuildConfig
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Central licensing & payment configuration for DS Camera Pro (DS WebCraft).
 */
object LicenseConfig {
    val SUPABASE_URL: String
        get() = BuildConfig.SUPABASE_URL.trim().trimEnd('/')

    val SUPABASE_ANON_KEY: String
        get() = BuildConfig.SUPABASE_ANON_KEY.trim()

    const val LICENSES_TABLE = "user_app_licenses"
    const val APP_ID = "ds_camera_pro"
    const val APP_DISPLAY_NAME = "DS Camera Pro"
    const val BRAND_NAME = "DS WebCraft"

    // Payment & WhatsApp verification details
    const val PAYMENT_PHONE_DISPLAY = "7007043072"
    const val WHATSAPP_DISPLAY = "+91 7007043072"
    const val WHATSAPP_NUMBER_E164 = "917007043072"
    const val UPI_ID = "enggdks@oksbi"

    // Exact enforcement messages
    const val MESSAGE_ACCOUNT_BLOCKED =
        "Account blocked. Contact DS WebCraft on WhatsApp (+91 7007043072)."
    const val MESSAGE_DEVICE_LOCKED =
        "This Pro license is already active on another device. To switch phones, please contact DS WebCraft (+91 7007043072) to reset your device."

    // Pricing tiers (INR)
    const val PLAN_YEARLY_PRICE_INR = 149
    const val PLAN_LIFETIME_PRICE_INR = 299
    const val TRIAL_DURATION_DAYS = 7

    fun isSupabaseConfigured(): Boolean {
        return SUPABASE_URL.startsWith("https://") &&
            SUPABASE_ANON_KEY.isNotBlank() &&
            !SUPABASE_ANON_KEY.equals("YOUR_ANON_PUBLIC_KEY", ignoreCase = true)
    }

    fun buildWhatsAppVerificationUrl(email: String, planLabel: String, amountInr: Int): String {
        val safeEmail = email.trim().ifBlank { "Not signed in yet" }
        val message = buildString {
            append("Hello DS WebCraft, I have completed payment for ")
            append(APP_DISPLAY_NAME)
            append(".\n")
            append("• Plan: ")
            append(planLabel)
            append(" (₹")
            append(amountInr)
            append(")\n")
            append("• Account Email: ")
            append(safeEmail)
            append("\n• UPI ID: ")
            append(UPI_ID)
            append("\n• WhatsApp: ")
            append(WHATSAPP_DISPLAY)
            append("\nPlease verify and activate my Pro license. Thank you!")
        }
        val encoded = URLEncoder.encode(message, StandardCharsets.UTF_8.name())
        return "https://wa.me/$WHATSAPP_NUMBER_E164?text=$encoded"
    }

    fun buildWhatsAppSupportUrl(
        email: String,
        subject: String,
        currentDeviceName: String = "",
        activeDeviceName: String = ""
    ): String {
        val safeEmail = email.trim().ifBlank { "Not signed in" }
        val message = buildString {
            append("Hello DS WebCraft, I need help with ")
            append(APP_DISPLAY_NAME)
            append(".\n• Request: ")
            append(subject)
            append("\n• Account Email: ")
            append(safeEmail)
            if (activeDeviceName.isNotBlank()) {
                append("\n• Bound Device: ")
                append(activeDeviceName)
            }
            if (currentDeviceName.isNotBlank()) {
                append("\n• New Device: ")
                append(currentDeviceName)
            }
            append("\nThank you!")
        }
        val encoded = URLEncoder.encode(message, StandardCharsets.UTF_8.name())
        return "https://wa.me/$WHATSAPP_NUMBER_E164?text=$encoded"
    }

    /**
     * Builds a standard UPI deep link for GPay / PhonePe / Paytm.
     */
    fun buildUpiPaymentUrl(planLabel: String, amountInr: Int): String? {
        if (UPI_ID.isBlank()) return null
        val pa = URLEncoder.encode(UPI_ID, StandardCharsets.UTF_8.name())
        val pn = URLEncoder.encode(BRAND_NAME, StandardCharsets.UTF_8.name())
        val tn = URLEncoder.encode("$APP_DISPLAY_NAME - $planLabel", StandardCharsets.UTF_8.name())
        return "upi://pay?pa=$pa&pn=$pn&tn=$tn&am=$amountInr&cu=INR"
    }
}
