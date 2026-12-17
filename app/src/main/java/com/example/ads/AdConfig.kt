package com.example.ads

/**
 * Centralized Google AdMob configuration for SP Link.
 *
 * Currently configured with Google's official AdMob TEST IDs so you can test
 * safely without invalid-traffic policy issues.
 *
 * PRODUCTION SWAP INSTRUCTIONS:
 * 1. Replace `admob_app_id` in `app/src/main/res/values/strings.xml` with your real AdMob App ID.
 * 2. Replace the Ad Unit IDs below with your real Rewarded Video, Interstitial Video,
 *    and Banner Ad Unit IDs from your AdMob dashboard.
 */
object AdConfig {
    // Official Google AdMob Test App ID (also set in strings.xml -> admob_app_id)
    const val TEST_APP_ID = "ca-app-pub-3940256099942544~3347511713"

    // Official Google AdMob Rewarded Video Test Ad Unit ID (Primary for 4-step verification)
    const val REWARDED_VIDEO_AD_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"

    // Official Google AdMob Rewarded Interstitial Test Ad Unit ID (Secondary video fallback)
    const val REWARDED_INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-3940256099942544/5354046379"

    // Official Google AdMob Interstitial Video Test Ad Unit ID (Tertiary video fallback)
    const val INTERSTITIAL_VIDEO_AD_UNIT_ID = "ca-app-pub-3940256099942544/8691691433"

    // Official Google AdMob Standard Interstitial Test Ad Unit ID (Final ad fallback)
    const val INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-3940256099942544/1033173712"

    // Official Google AdMob Banner Test Ad Unit ID
    const val BANNER_AD_UNIT_ID = "ca-app-pub-3940256099942544/6300978111"

    const val IS_TEST_MODE = true
}
