package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ads.AdBannerView
import com.example.ads.AdsManager
import com.example.licensing.LicenseConfig
import com.example.licensing.LicensePlan
import com.example.licensing.PaymentStatus
import com.example.ui.theme.EmeraldActive
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.ProAmber
import com.example.ui.theme.RecordCrimson
import com.example.viewmodel.CameraViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AccountAndPricingScreen(
    viewModel: CameraViewModel,
    onBack: () -> Unit
) {
    val license by viewModel.licenseState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var emailInput by remember(license.email) { mutableStateOf(license.email) }
    var passwordInput by remember { mutableStateOf("") }
    var isRegisterMode by remember { mutableStateOf(false) }
    var selectedPlanIsLifetime by remember { mutableStateOf(true) }
    var adStatusMsg by remember { mutableStateOf<String?>(null) }

    val now = System.currentTimeMillis()
    val effectivePlan = license.effectivePlan(now)
    val effectivePayment = license.effectivePaymentStatus(now)
    val isProActive = license.isProActive(now)
    val isBlocked = license.isBlocked(now)
    val isExpired = license.isExpired(now)
    val daysLeft = license.daysRemaining(now)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("account_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text("Account & Pro Pricing", style = MaterialTheme.typography.headlineSmall)
                }
                if (license.isSignedIn) {
                    IconButton(
                        onClick = { scope.launch { viewModel.licenseRepository.refreshLicense() } },
                        modifier = Modifier.testTag("account_sync_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Sync license", tint = ProAmber)
                    }
                }
            }
        },
        bottomBar = {
            if (!license.shouldHideAds(now)) {
                AdBannerView(
                    hideAds = false,
                    modifier = Modifier.navigationBarsPadding()
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Current License Status Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(
                    1.dp,
                    when {
                        isBlocked -> RecordCrimson
                        isProActive -> EmeraldActive
                        isExpired -> ProAmber
                        else -> MaterialTheme.colorScheme.outline
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isBlocked) Icons.Rounded.Block else Icons.Rounded.WorkspacePremium,
                                contentDescription = null,
                                tint = when {
                                    isBlocked -> RecordCrimson
                                    isProActive -> EmeraldActive
                                    else -> ProAmber
                                },
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = effectivePlan.displayName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                isBlocked -> RecordCrimson.copy(alpha = 0.2f)
                                isProActive -> EmeraldActive.copy(alpha = 0.2f)
                                else -> ProAmber.copy(alpha = 0.2f)
                            }
                        ) {
                            Text(
                                text = effectivePlan.badgeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = when {
                                    isBlocked -> RecordCrimson
                                    isProActive -> EmeraldActive
                                    else -> ProAmber
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Payment status + Expiry row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Status: ${effectivePayment.displayName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = when (effectivePayment) {
                                PaymentStatus.PAID, PaymentStatus.TRIAL -> EmeraldActive
                                PaymentStatus.BLOCKED, PaymentStatus.EXPIRED -> RecordCrimson
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        val expiryText = when {
                            effectivePlan == LicensePlan.PRO_LIFETIME -> "Never expires"
                            license.expiresAtEpochMs != null -> {
                                val fmt = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date(license.expiresAtEpochMs!!))
                                if (daysLeft != null && daysLeft > 0) "Expires $fmt ($daysLeft d left)" else "Expired $fmt"
                            }
                            else -> "Upgrade anytime"
                        }
                        Text(
                            text = expiryText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (isBlocked) {
                        Text(
                            text = "Your account license has been paused by the administrator. Contact DS WebCraft on WhatsApp (${LicenseConfig.PAYMENT_PHONE_DISPLAY}) to resolve.",
                            style = MaterialTheme.typography.bodySmall,
                            color = RecordCrimson
                        )
                    } else if (isExpired) {
                        Text(
                            text = "Your trial or subscription has expired. Pro features are locked until renewed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ProAmber
                        )
                    } else if (license.isSignedIn) {
                        Text(
                            text = "Signed in as ${license.email} • Cross-reinstall recovery active.",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpticalCyan
                        )
                    }

                    if (license.isRewardUnlockActive(now)) {
                        Text(
                            text = "Temp Reward Unlock active — clean GPS stamp & Pro filters unlocked.",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldActive
                        )
                    }
                }
            }

            // Status / Error banners
            (license.errorMessage ?: adStatusMsg)?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = RecordCrimson.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, RecordCrimson.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = RecordCrimson,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
            license.infoMessage?.let { info ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldActive.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, EmeraldActive.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = info,
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldActive,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Sign In / Cross-Reinstall Recovery Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (license.isSignedIn) "Account Profile" else "Sign In / Restore License",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    if (license.isSignedIn) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(license.email, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "App ID: ${LicenseConfig.APP_ID} • Supabase Sync",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { viewModel.licenseRepository.signOut() }) {
                                Icon(Icons.Rounded.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sign Out")
                            }
                        }
                        Button(
                            onClick = { scope.launch { viewModel.licenseRepository.refreshLicense() } },
                            enabled = !license.isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = OpticalCyan, contentColor = ObsidianBlack),
                            modifier = Modifier.fillMaxWidth().testTag("restore_license_button")
                        ) {
                            if (license.isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ObsidianBlack)
                            } else {
                                Icon(Icons.Rounded.Verified, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Verify / Restore License from Cloud")
                            }
                        }
                    } else {
                        Text(
                            text = "Sign in with the same email after reinstalling to automatically recover your Pro Yearly, Pro Lifetime, or Trial plan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = emailInput,
                            onValueChange = { emailInput = it },
                            label = { Text("Email address") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("license_email_input")
                        )
                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            label = { Text("Password (min 6 chars)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth().testTag("license_password_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        if (isRegisterMode) {
                                            viewModel.licenseRepository.registerWithEmailPassword(emailInput, passwordInput)
                                        } else {
                                            viewModel.licenseRepository.signInWithEmailPassword(emailInput, passwordInput)
                                        }
                                    }
                                },
                                enabled = !license.isBusy,
                                colors = ButtonDefaults.buttonColors(containerColor = ProAmber, contentColor = ObsidianBlack),
                                modifier = Modifier.weight(1f).testTag("license_submit_button")
                            ) {
                                if (license.isBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = ObsidianBlack)
                                } else {
                                    Text(if (isRegisterMode) "Create Account" else "Sign In")
                                }
                            }
                            OutlinedButton(
                                onClick = { isRegisterMode = !isRegisterMode },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isRegisterMode) "Have Account?" else "New User?")
                            }
                        }
                    }

                    if (!LicenseConfig.isSupabaseConfigured()) {
                        Text(
                            text = "Tip: Add your live SUPABASE_ANON_KEY in AI Studio Secrets or .env for cloud sync.",
                            style = MaterialTheme.typography.labelSmall,
                            color = ProAmber
                        )
                    }
                }
            }

            // Pricing Plans Selection
            Text(
                text = "CHOOSE YOUR PLAN",
                style = MaterialTheme.typography.labelMedium,
                color = ProAmber
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PricingTierCard(
                    title = "Pro Yearly",
                    price = "₹${LicenseConfig.PLAN_YEARLY_PRICE_INR}/yr",
                    subtitle = "All Pro features • 12 months",
                    selected = !selectedPlanIsLifetime,
                    modifier = Modifier.weight(1f),
                    onClick = { selectedPlanIsLifetime = false }
                )
                PricingTierCard(
                    title = "Pro Lifetime",
                    price = "₹${LicenseConfig.PLAN_LIFETIME_PRICE_INR}",
                    subtitle = "Pay once • Forever",
                    badge = "BEST VALUE",
                    selected = selectedPlanIsLifetime,
                    modifier = Modifier.weight(1f),
                    onClick = { selectedPlanIsLifetime = true }
                )
            }

            // 7-Day Free Trial + WhatsApp Payment Verification
            if (!isProActive && !license.trialAlreadyUsed) {
                OutlinedButton(
                    onClick = { scope.launch { viewModel.licenseRepository.startSevenDayTrial() } },
                    enabled = !license.isBusy,
                    border = BorderStroke(1.dp, EmeraldActive),
                    modifier = Modifier.fillMaxWidth().testTag("start_trial_button")
                ) {
                    Text("Start 7-Day Free Trial (Ad-Free + All Pro)", color = EmeraldActive, fontWeight = FontWeight.Bold)
                }
            }

            // WhatsApp-First Payment Card
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, EmeraldActive.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "How to Upgrade (Instant WhatsApp Verification)",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = EmeraldActive
                    )
                    val chosenLabel = if (selectedPlanIsLifetime) "Pro Lifetime" else "Pro Yearly"
                    val chosenPrice = if (selectedPlanIsLifetime) LicenseConfig.PLAN_LIFETIME_PRICE_INR else LicenseConfig.PLAN_YEARLY_PRICE_INR
                    Text(
                        text = "1. Pay ₹$chosenPrice to ${LicenseConfig.PAYMENT_PHONE_DISPLAY} (PhonePe / GPay / Paytm).\n" +
                            "2. Tap the WhatsApp button below to send your payment screenshot with your email and plan.\n" +
                            "3. Your Pro license unlocks immediately after verification and syncs across reinstalls.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            val waUrl = LicenseConfig.buildWhatsAppVerificationUrl(
                                email = license.email.ifBlank { emailInput },
                                planLabel = chosenLabel,
                                amountInr = chosenPrice
                            )
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(waUrl))
                            runCatching { context.startActivity(intent) }
                                .onFailure {
                                    adStatusMsg = "WhatsApp not found. Message ${LicenseConfig.PAYMENT_PHONE_DISPLAY}."
                                }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldActive, contentColor = ObsidianBlack),
                        modifier = Modifier.fillMaxWidth().testTag("whatsapp_verify_button")
                    ) {
                        Icon(Icons.Rounded.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Verify on WhatsApp (+91 ${LicenseConfig.PAYMENT_PHONE_DISPLAY})", fontWeight = FontWeight.Bold)
                    }

                    // Future-ready UPI intent button (hidden while LicenseConfig.UPI_ID is blank)
                    val upiUrl = LicenseConfig.buildUpiPaymentUrl(chosenLabel, chosenPrice)
                    if (upiUrl != null) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(upiUrl)))
                                }.onFailure { adStatusMsg = "No UPI app installed." }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Pay via UPI App (₹$chosenPrice)")
                        }
                    }
                }
            }

            // Rewarded Ad option for Free users
            if (!isProActive) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, OpticalCyan.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Try Pro Free for 30 Minutes", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "Watch 1 short rewarded video to unlock watermark-free GPS stamps & Pro filters.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                adStatusMsg = null
                                AdsManager.showRewardedUnlock(
                                    context = context,
                                    hideAds = false,
                                    onUnlocked = {
                                        viewModel.licenseRepository.grantTemporaryRewardUnlock()
                                    },
                                    onUnavailable = { msg -> adStatusMsg = msg }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = OpticalCyan, contentColor = ObsidianBlack),
                            modifier = Modifier.testTag("watch_rewarded_ad_button")
                        ) {
                            Icon(Icons.Rounded.PlayCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Unlock")
                        }
                    }
                }
            }

            // Pro Feature Unlock Checklist
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pro Features Included", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                    val checklist = listOf(
                        "Ad-Free experience across Gallery, Settings & Exports",
                        "Custom GPS Map & Weather Stamp without app watermark",
                        "AI Enhance Pro (10 computational enhancement modes)",
                        "HD / 4K Photo & Video Export pipeline",
                        "Document Scan Pro (Auto-edge crop + Magic Color / B&W)"
                    )
                    checklist.forEach { feature ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (isProActive) EmeraldActive else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = feature,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isProActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Text(
                text = "Powered by DS WebCraft • Support: +91 ${LicenseConfig.PAYMENT_PHONE_DISPLAY}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 16.dp)
            )
        }
    }
}

@Composable
private fun PricingTierCard(
    title: String,
    price: String,
    subtitle: String,
    selected: Boolean,
    badge: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) ProAmber.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) ProAmber else MaterialTheme.colorScheme.outline),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (badge != null) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = ProAmber
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = ObsidianBlack,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(price, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), color = ProAmber)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
