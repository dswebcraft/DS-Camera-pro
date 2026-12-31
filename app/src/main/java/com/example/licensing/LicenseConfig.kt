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

    // WhatsApp-first payment verification
    const val PAYMENT_PHONE_DISPLAY = "7007043072"
    const val WHATSAPP_NUMBER_E164 = "917007043072"

    // Pricing tiers (INR)
    const val PLAN_YEARLY_PRICE_INR = 149
    const val PLAN_LIFETIME_PRICE_INR = 299
    const val TRIAL_DURATION_DAYS = 7

    // Future direct UPI intent config — keep empty until your live merchant UPI ID is ready.
    // Example when ready: "yourname@okaxis"
    const val UPI_ID = ""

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
            append("\n• Paid to: ")
            append(PAYMENT_PHONE_DISPLAY)
            append("\nPlease verify and activate my Pro license. Thank you!")
        }
        val encoded = URLEncoder.encode(message, StandardCharsets.UTF_8.name())
        return "https://wa.me/$WHATSAPP_NUMBER_E164?text=$encoded"
    }

    /**
     * Returns null while UPI_ID is blank so direct UPI buttons stay hidden until configured.
     */
    fun buildUpiPaymentUrl(planLabel: String, amountInr: Int): String? {
        if (UPI_ID.isBlank()) return null
        val pn = URLEncoder.encode(BRAND_NAME, StandardCharsets.UTF_8.name())
        val tn = URLEncoder.encode("$APP_DISPLAY_NAME - $planLabel", StandardCharsets.UTF_8.name())
        return "upi://pay?pa=$UPI_ID&pn=$pn&tn=$tn&am=$amountInr&cu=INR"
    }
}
