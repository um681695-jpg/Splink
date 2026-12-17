package com.example.ads

/**
 * Centralized Google AdMob configuration for SP Link.
 * Configured with live production AdMob App ID and Ad Unit IDs.
 */
object AdConfig {
    // Live AdMob App ID (also set in strings.xml -> admob_app_id)
    const val APP_ID = "ca-app-pub-8272912039067970~8651911282"

    // Live AdMob Rewarded Video Ad Unit ID (Primary for 4-step verification & bonus earn)
    const val REWARDED_VIDEO_AD_UNIT_ID = "ca-app-pub-8272912039067970/1547446886"

    // Live AdMob Rewarded Interstitial Ad Unit ID (Secondary video fallback)
    const val REWARDED_INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-8272912039067970/6939520154"

    // Live AdMob Interstitial Ad Unit ID (Tertiary/Final video fallback)
    const val INTERSTITIAL_VIDEO_AD_UNIT_ID = "ca-app-pub-8272912039067970/7977269655"

    // Live AdMob Interstitial Ad Unit ID
    const val INTERSTITIAL_AD_UNIT_ID = "ca-app-pub-8272912039067970/7977269655"

    // Live AdMob Banner Ad Unit ID
    const val BANNER_AD_UNIT_ID = "ca-app-pub-8272912039067970/4564638256"

    const val IS_TEST_MODE = false
}
