package com.example.ads

/**
 * Central Google AdMob configuration using OFFICIAL Google test Ad Unit IDs.
 * Replace these IDs with your live AdMob units before publishing to Google Play.
 */
object AdsConfig {
    const val TEST_APP_ID = "ca-app-pub-3940256099942544~3347511713"
    const val BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"
    const val INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"
    const val REWARDED_AD_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"

    // Frequency capping so interstitials stay non-intrusive
    const val INTERSTITIAL_MIN_INTERVAL_MS = 2 * 60 * 1000L // 2 minutes
    const val INTERSTITIAL_EVERY_N_SAVES = 3
    const val REWARD_UNLOCK_DURATION_MS = 30 * 60 * 1000L // 30 minutes
}
