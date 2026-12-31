package com.example.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import java.util.concurrent.atomic.AtomicBoolean

object AdsManager {
    private const val TAG = "AdsManager"
    private val initialized = AtomicBoolean(false)

    @Volatile
    private var interstitialAd: InterstitialAd? = null
    @Volatile
    private var rewardedAd: RewardedAd? = null
    @Volatile
    private var saveCounter = 0
    @Volatile
    private var lastInterstitialShownMs = 0L

    fun initializeIfAllowed(context: Context, hideAds: Boolean) {
        if (hideAds) return
        if (initialized.compareAndSet(false, true)) {
            runCatching {
                MobileAds.initialize(context.applicationContext) {
                    preloadInterstitial(context.applicationContext)
                    preloadRewarded(context.applicationContext)
                }
            }.onFailure {
                Log.w(TAG, "MobileAds init skipped: ${it.message}")
            }
        }
    }

    fun preloadInterstitial(context: Context) {
        if (interstitialAd != null) return
        runCatching {
            InterstitialAd.load(
                context.applicationContext,
                AdsConfig.INTERSTITIAL_AD_UNIT_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        interstitialAd = ad
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        interstitialAd = null
                        Log.d(TAG, "Interstitial failed to load: ${error.message}")
                    }
                }
            )
        }
    }

    fun preloadRewarded(context: Context) {
        if (rewardedAd != null) return
        runCatching {
            RewardedAd.load(
                context.applicationContext,
                AdsConfig.REWARDED_AD_UNIT_ID,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        rewardedAd = ad
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        rewardedAd = null
                        Log.d(TAG, "Rewarded ad failed to load: ${error.message}")
                    }
                }
            )
        }
    }

    /**
     * Shows a frequency-capped interstitial after saving/exporting media for free users only.
     */
    fun onMediaSavedOrExported(context: Context, hideAds: Boolean) {
        if (hideAds) return
        initializeIfAllowed(context, hideAds = false)
        saveCounter++
        val now = System.currentTimeMillis()
        if (saveCounter < AdsConfig.INTERSTITIAL_EVERY_N_SAVES) return
        if (now - lastInterstitialShownMs < AdsConfig.INTERSTITIAL_MIN_INTERVAL_MS) return

        val activity = context.findActivity() ?: return
        val ad = interstitialAd
        if (ad == null) {
            preloadInterstitial(context)
            return
        }
        saveCounter = 0
        lastInterstitialShownMs = now
        interstitialAd = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadInterstitial(context)
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                preloadInterstitial(context)
            }
        }
        ad.show(activity)
    }

    /**
     * Shows a rewarded ad to temporarily unlock Pro filters & watermark-free GPS stamp templates.
     */
    fun showRewardedUnlock(
        context: Context,
        hideAds: Boolean,
        onUnlocked: () -> Unit,
        onUnavailable: (String) -> Unit
    ) {
        if (hideAds) {
            onUnlocked()
            return
        }
        initializeIfAllowed(context, hideAds = false)
        val activity = context.findActivity()
        val ad = rewardedAd
        if (activity == null || ad == null) {
            preloadRewarded(context)
            onUnavailable("Rewarded ad is loading — please try again in a moment.")
            return
        }
        rewardedAd = null
        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadRewarded(context)
                if (earned) onUnlocked()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                preloadRewarded(context)
                onUnavailable("Could not show ad right now. Try again shortly.")
            }
        }
        ad.show(activity) {
            earned = true
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

@Composable
fun AdBannerView(
    hideAds: Boolean,
    modifier: Modifier = Modifier
) {
    if (hideAds) return
    val context = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(Unit) {
        AdsManager.initializeIfAllowed(context, hideAds = false)
        onDispose {}
    }
    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            AdView(ctx).apply {
                setAdSize(AdSize.BANNER)
                adUnitId = AdsConfig.BANNER_AD_UNIT_ID
                runCatching { loadAd(AdRequest.Builder().build()) }
            }
        }
    )
}
