package com.example.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.RequestConfiguration
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAd
import com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAdLoadCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

sealed interface AdLoadStatus {
    data object Idle : AdLoadStatus
    data object Loading : AdLoadStatus
    data object Ready : AdLoadStatus
    data class Unavailable(val reason: String) : AdLoadStatus
}

tailrec fun Context?.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

class AdMobManager(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hostActivityRef: WeakReference<Activity?> = WeakReference(context.findHostActivity())

    private var rewardedAd: RewardedAd? = null
    private var rewardedInterstitialAd: RewardedInterstitialAd? = null
    private var interstitialAd: InterstitialAd? = null

    private var isInitializing = false
    private var isInitComplete = false
    private var preloadRetryCount = 0
    private val pendingAfterInit = mutableListOf<() -> Unit>()

    private val _isSdkReady = MutableStateFlow(false)
    val isSdkReady: StateFlow<Boolean> = _isSdkReady.asStateFlow()

    private val _rewardedStatus = MutableStateFlow<AdLoadStatus>(AdLoadStatus.Idle)
    val rewardedStatus: StateFlow<AdLoadStatus> = _rewardedStatus.asStateFlow()

    private val _interstitialStatus = MutableStateFlow<AdLoadStatus>(AdLoadStatus.Idle)
    val interstitialStatus: StateFlow<AdLoadStatus> = _interstitialStatus.asStateFlow()

    private fun resolveBestContext(candidate: Context? = null): Context {
        val fromCandidate = candidate?.findHostActivity()
        if (fromCandidate != null && !fromCandidate.isFinishing && !fromCandidate.isDestroyed) {
            hostActivityRef = WeakReference(fromCandidate)
            return fromCandidate
        }
        val cached = hostActivityRef.get()
        if (cached != null && !cached.isFinishing && !cached.isDestroyed) {
            return cached
        }
        return appContext
    }

    private fun resolveActivity(candidate: Context? = null): Activity? {
        val fromCandidate = candidate?.findHostActivity()
        if (fromCandidate != null && !fromCandidate.isFinishing && !fromCandidate.isDestroyed) {
            hostActivityRef = WeakReference(fromCandidate)
            return fromCandidate
        }
        val cached = hostActivityRef.get()
        return if (cached != null && !cached.isFinishing && !cached.isDestroyed) cached else null
    }

    fun initializeAndPreload(loadContext: Context = appContext) {
        mainHandler.post {
            resolveBestContext(loadContext)
            if (isInitComplete) {
                if (rewardedAd == null) preloadRewardedVideo(loadContext)
                if (rewardedInterstitialAd == null) preloadRewardedInterstitial(loadContext)
                if (interstitialAd == null) preloadInterstitialVideo(loadContext)
                return@post
            }
            if (isInitializing) return@post

            isInitializing = true
            try {
                val requestConfigBuilder = RequestConfiguration.Builder()
                if (AdConfig.IS_TEST_MODE) {
                    requestConfigBuilder.setTestDeviceIds(listOf(AdRequest.DEVICE_ID_EMULATOR))
                }
                MobileAds.setRequestConfiguration(requestConfigBuilder.build())

                val initContext = resolveBestContext(loadContext)
                val initSafetyTimeout = Runnable {
                    if (!isInitComplete) {
                        Log.w(TAG, "MobileAds init timeout reached; proceeding with ad preload")
                        onInitCompleted(initContext)
                    }
                }
                mainHandler.postDelayed(initSafetyTimeout, INIT_TIMEOUT_MS)

                MobileAds.initialize(initContext) { status ->
                    Log.d(TAG, "MobileAds initialized: ${status.adapterStatusMap.keys}")
                    mainHandler.post {
                        mainHandler.removeCallbacks(initSafetyTimeout)
                        onInitCompleted(initContext)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "MobileAds initialization failed: ${e.message}")
                isInitializing = false
                _rewardedStatus.value = AdLoadStatus.Unavailable(e.localizedMessage ?: "AdMob init error")
                _interstitialStatus.value = AdLoadStatus.Unavailable(e.localizedMessage ?: "AdMob init error")
                drainPendingAfterInit()
            }
        }
    }

    private fun onInitCompleted(context: Context) {
        if (isInitComplete) return
        isInitComplete = true
        isInitializing = false
        _isSdkReady.value = true
        drainPendingAfterInit()
        preloadRewardedVideo(context)
        preloadRewardedInterstitial(context)
        preloadInterstitialVideo(context)
    }

    private fun drainPendingAfterInit() {
        val actions = pendingAfterInit.toList()
        pendingAfterInit.clear()
        actions.forEach { it() }
    }

    private fun runWhenSdkReady(context: Context, action: () -> Unit) {
        mainHandler.post {
            resolveBestContext(context)
            if (isInitComplete) {
                action()
            } else {
                pendingAfterInit.add(action)
                initializeAndPreload(context)
            }
        }
    }

    fun preloadRewardedVideo(loadContext: Context = appContext) {
        runWhenSdkReady(loadContext) {
            if (rewardedAd != null || _rewardedStatus.value is AdLoadStatus.Loading) return@runWhenSdkReady
            _rewardedStatus.value = AdLoadStatus.Loading
            val ctx = resolveBestContext(loadContext)
            RewardedAd.load(
                ctx,
                AdConfig.REWARDED_VIDEO_AD_UNIT_ID,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        Log.d(TAG, "Test Rewarded Video Ad loaded (${AdConfig.REWARDED_VIDEO_AD_UNIT_ID})")
                        rewardedAd = ad
                        preloadRetryCount = 0
                        _rewardedStatus.value = AdLoadStatus.Ready
                    }

                    override fun onAdFailedToLoad(loadError: LoadAdError) {
                        val detail = formatLoadError(loadError)
                        Log.w(TAG, "Rewarded Video failed to load ($detail)")
                        rewardedAd = null
                        _rewardedStatus.value = AdLoadStatus.Unavailable(detail)
                        if (preloadRetryCount < MAX_PRELOAD_RETRIES) {
                            preloadRetryCount++
                            mainHandler.postDelayed({ preloadRewardedVideo(ctx) }, PRELOAD_RETRY_DELAY_MS)
                        }
                    }
                }
            )
        }
    }

    private fun preloadRewardedInterstitial(loadContext: Context = appContext) {
        runWhenSdkReady(loadContext) {
            if (rewardedInterstitialAd != null) return@runWhenSdkReady
            val ctx = resolveBestContext(loadContext)
            RewardedInterstitialAd.load(
                ctx,
                AdConfig.REWARDED_INTERSTITIAL_AD_UNIT_ID,
                AdRequest.Builder().build(),
                object : RewardedInterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedInterstitialAd) {
                        Log.d(TAG, "Test Rewarded Interstitial Ad loaded")
                        rewardedInterstitialAd = ad
                    }

                    override fun onAdFailedToLoad(loadError: LoadAdError) {
                        Log.w(TAG, "Rewarded Interstitial failed (${formatLoadError(loadError)})")
                        rewardedInterstitialAd = null
                    }
                }
            )
        }
    }

    fun preloadInterstitialVideo(loadContext: Context = appContext) {
        runWhenSdkReady(loadContext) {
            if (interstitialAd != null || _interstitialStatus.value is AdLoadStatus.Loading) return@runWhenSdkReady
            _interstitialStatus.value = AdLoadStatus.Loading
            val ctx = resolveBestContext(loadContext)
            InterstitialAd.load(
                ctx,
                AdConfig.INTERSTITIAL_VIDEO_AD_UNIT_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        Log.d(TAG, "Test Interstitial Video Ad loaded")
                        interstitialAd = ad
                        _interstitialStatus.value = AdLoadStatus.Ready
                    }

                    override fun onAdFailedToLoad(loadError: LoadAdError) {
                        val videoDetail = formatLoadError(loadError)
                        Log.w(TAG, "Interstitial failed ($videoDetail)")
                        if (AdConfig.INTERSTITIAL_AD_UNIT_ID == AdConfig.INTERSTITIAL_VIDEO_AD_UNIT_ID) {
                            interstitialAd = null
                            _interstitialStatus.value = AdLoadStatus.Unavailable(videoDetail)
                            return
                        }
                        InterstitialAd.load(
                            ctx,
                            AdConfig.INTERSTITIAL_AD_UNIT_ID,
                            AdRequest.Builder().build(),
                            object : InterstitialAdLoadCallback() {
                                override fun onAdLoaded(stdAd: InterstitialAd) {
                                    Log.d(TAG, "Fallback Interstitial Ad loaded")
                                    interstitialAd = stdAd
                                    _interstitialStatus.value = AdLoadStatus.Ready
                                }

                                override fun onAdFailedToLoad(stdError: LoadAdError) {
                                    interstitialAd = null
                                    _interstitialStatus.value = AdLoadStatus.Unavailable(formatLoadError(stdError))
                                }
                            }
                        )
                    }
                }
            )
        }
    }

    fun forceReloadAllAds(loadContext: Context = appContext) {
        preloadRetryCount = 0
        if (_rewardedStatus.value !is AdLoadStatus.Loading) {
            preloadRewardedVideo(loadContext)
        }
        preloadRewardedInterstitial(loadContext)
        if (_interstitialStatus.value !is AdLoadStatus.Loading) {
            preloadInterstitialVideo(loadContext)
        }
    }

    fun showVerificationVideoAd(
        context: Context,
        onStepVerifiedByAd: () -> Unit,
        onAdDismissedBeforeReward: () -> Unit,
        onAdUnavailable: (String) -> Unit
    ) {
        runWhenSdkReady(context) {
            val activity = resolveActivity(context)
            if (activity == null) {
                onAdUnavailable("No active screen available to display video ad.")
                return@runWhenSdkReady
            }

            rewardedAd?.let { cachedRewarded ->
                showRewarded(
                    activity = activity,
                    ad = cachedRewarded,
                    onVerified = onStepVerifiedByAd,
                    onDismissedEarly = onAdDismissedBeforeReward,
                    onError = onAdUnavailable
                )
                return@runWhenSdkReady
            }

            rewardedInterstitialAd?.let { cachedRewardedInterstitial ->
                showRewardedInterstitial(
                    activity = activity,
                    ad = cachedRewardedInterstitial,
                    onVerified = onStepVerifiedByAd,
                    onDismissedEarly = onAdDismissedBeforeReward,
                    onError = onAdUnavailable
                )
                return@runWhenSdkReady
            }

            interstitialAd?.let { cachedInterstitial ->
                showInterstitial(
                    activity = activity,
                    ad = cachedInterstitial,
                    onVerified = onStepVerifiedByAd,
                    onError = onAdUnavailable
                )
                return@runWhenSdkReady
            }

            // Tier 1: Primary Rewarded Video Test Ad (ca-app-pub-3940256099942544/5224354917)
            _rewardedStatus.value = AdLoadStatus.Loading
            RewardedAd.load(
                activity,
                AdConfig.REWARDED_VIDEO_AD_UNIT_ID,
                AdRequest.Builder().build(),
                object : RewardedAdLoadCallback() {
                    override fun onAdLoaded(ad: RewardedAd) {
                        rewardedAd = ad
                        _rewardedStatus.value = AdLoadStatus.Ready
                        showRewarded(
                            activity = activity,
                            ad = ad,
                            onVerified = onStepVerifiedByAd,
                            onDismissedEarly = onAdDismissedBeforeReward,
                            onError = onAdUnavailable
                        )
                    }

                    override fun onAdFailedToLoad(loadError: LoadAdError) {
                        val rewardedDetail = formatLoadError(loadError)
                        Log.w(TAG, "On-demand RewardedAd failed ($rewardedDetail)")
                        rewardedAd = null
                        _rewardedStatus.value = AdLoadStatus.Unavailable(rewardedDetail)

                        // Tier 2: Rewarded Interstitial Test Ad (ca-app-pub-3940256099942544/5354046379)
                        RewardedInterstitialAd.load(
                            activity,
                            AdConfig.REWARDED_INTERSTITIAL_AD_UNIT_ID,
                            AdRequest.Builder().build(),
                            object : RewardedInterstitialAdLoadCallback() {
                                override fun onAdLoaded(riAd: RewardedInterstitialAd) {
                                    rewardedInterstitialAd = riAd
                                    showRewardedInterstitial(
                                        activity = activity,
                                        ad = riAd,
                                        onVerified = onStepVerifiedByAd,
                                        onDismissedEarly = onAdDismissedBeforeReward,
                                        onError = onAdUnavailable
                                    )
                                }

                                override fun onAdFailedToLoad(riError: LoadAdError) {
                                    Log.w(TAG, "On-demand RewardedInterstitial failed (${formatLoadError(riError)})")
                                    // Tier 3: Interstitial Video Test Ad (ca-app-pub-3940256099942544/8691691433)
                                    _interstitialStatus.value = AdLoadStatus.Loading
                                    InterstitialAd.load(
                                        activity,
                                        AdConfig.INTERSTITIAL_VIDEO_AD_UNIT_ID,
                                        AdRequest.Builder().build(),
                                        object : InterstitialAdLoadCallback() {
                                            override fun onAdLoaded(interAd: InterstitialAd) {
                                                interstitialAd = interAd
                                                _interstitialStatus.value = AdLoadStatus.Ready
                                                showInterstitial(
                                                    activity = activity,
                                                    ad = interAd,
                                                    onVerified = onStepVerifiedByAd,
                                                    onError = onAdUnavailable
                                                )
                                            }

                                            override fun onAdFailedToLoad(interError: LoadAdError) {
                                                val interDetail = formatLoadError(interError)
                                                Log.w(TAG, "On-demand Interstitial failed ($interDetail)")
                                                if (AdConfig.INTERSTITIAL_AD_UNIT_ID == AdConfig.INTERSTITIAL_VIDEO_AD_UNIT_ID) {
                                                    interstitialAd = null
                                                    _interstitialStatus.value = AdLoadStatus.Unavailable(interDetail)
                                                    onAdUnavailable(rewardedDetail)
                                                    return
                                                }
                                                InterstitialAd.load(
                                                    activity,
                                                    AdConfig.INTERSTITIAL_AD_UNIT_ID,
                                                    AdRequest.Builder().build(),
                                                    object : InterstitialAdLoadCallback() {
                                                        override fun onAdLoaded(stdAd: InterstitialAd) {
                                                            interstitialAd = stdAd
                                                            _interstitialStatus.value = AdLoadStatus.Ready
                                                            showInterstitial(
                                                                activity = activity,
                                                                ad = stdAd,
                                                                onVerified = onStepVerifiedByAd,
                                                                onError = onAdUnavailable
                                                            )
                                                        }

                                                        override fun onAdFailedToLoad(stdError: LoadAdError) {
                                                            val stdDetail = formatLoadError(stdError)
                                                            interstitialAd = null
                                                            _interstitialStatus.value = AdLoadStatus.Unavailable(stdDetail)
                                                            onAdUnavailable(rewardedDetail)
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        )
                    }
                }
            )
        }
    }

    private fun showRewarded(
        activity: Activity,
        ad: RewardedAd,
        onVerified: () -> Unit,
        onDismissedEarly: () -> Unit,
        onError: (String) -> Unit
    ) {
        rewardedAd = null
        _rewardedStatus.value = AdLoadStatus.Idle
        var rewardEarned = false

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadRewardedVideo(activity)
                if (rewardEarned) {
                    onVerified()
                } else {
                    onDismissedEarly()
                }
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                preloadRewardedVideo(activity)
                onError("Show error ${adError.code}: ${adError.message}")
            }
        }

        ad.show(activity) {
            rewardEarned = true
        }
    }

    private fun showRewardedInterstitial(
        activity: Activity,
        ad: RewardedInterstitialAd,
        onVerified: () -> Unit,
        onDismissedEarly: () -> Unit,
        onError: (String) -> Unit
    ) {
        rewardedInterstitialAd = null
        var rewardEarned = false

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadRewardedVideo(activity)
                preloadRewardedInterstitial(activity)
                if (rewardEarned) {
                    onVerified()
                } else {
                    onDismissedEarly()
                }
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                preloadRewardedInterstitial(activity)
                onError("Show error ${adError.code}: ${adError.message}")
            }
        }

        ad.show(activity) {
            rewardEarned = true
        }
    }

    private fun showInterstitial(
        activity: Activity,
        ad: InterstitialAd,
        onVerified: () -> Unit,
        onError: (String) -> Unit
    ) {
        interstitialAd = null
        _interstitialStatus.value = AdLoadStatus.Idle

        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                preloadInterstitialVideo(activity)
                preloadRewardedVideo(activity)
                onVerified()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                preloadInterstitialVideo(activity)
                onError("Show error ${adError.code}: ${adError.message}")
            }
        }

        ad.show(activity)
    }

    private fun formatLoadError(error: LoadAdError): String {
        val hint = when (error.code) {
            AdRequest.ERROR_CODE_NETWORK_ERROR -> "Network/DNS error"
            AdRequest.ERROR_CODE_NO_FILL -> "No test ad fill"
            AdRequest.ERROR_CODE_INTERNAL_ERROR -> "Internal SDK error"
            else -> error.message
        }
        return "Code ${error.code}: $hint"
    }

    companion object {
        private const val TAG = "SpLinkAdMob"
        private const val INIT_TIMEOUT_MS = 4500L
        private const val PRELOAD_RETRY_DELAY_MS = 2500L
        private const val MAX_PRELOAD_RETRIES = 2
    }
}

@Composable
fun AdMobBannerBar(
    adMobManager: AdMobManager? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sdkReady by if (adMobManager != null) {
        adMobManager.isSdkReady.collectAsStateWithLifecycle()
    } else {
        remember { mutableStateOf(true) }
    }

    val adView = remember(context) {
        AdView(context).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = AdConfig.BANNER_AD_UNIT_ID
            adListener = object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    Log.w("SpLinkAdMob", "Test Banner failed to load (Code ${error.code}): ${error.message}")
                }
            }
        }
    }

    var hasRequestedLoad by remember(adView) { mutableStateOf(false) }
    LaunchedEffect(sdkReady, adView) {
        if (sdkReady && !hasRequestedLoad) {
            hasRequestedLoad = true
            adView.loadAd(AdRequest.Builder().build())
        }
    }

    DisposableEffect(lifecycleOwner, adView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> adView.resume()
                Lifecycle.Event.ON_PAUSE -> adView.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            adView.destroy()
        }
    }

    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { adView }
    )
}
