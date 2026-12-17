package com.example.ui.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ads.AdMobManager
import com.example.data.model.ShortLink
import com.example.data.model.UiState
import com.example.data.model.VerificationRecord
import com.example.data.repository.SpLinkRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VerifySessionState(
    val isLoadingLink: Boolean = false,
    val link: ShortLink? = null,
    val loadError: String? = null,
    val completedSteps: Int = 0,
    val totalSteps: Int = 4,
    val stepCountdownSeconds: Int = 0,
    val isShowingAd: Boolean = false,
    val adsWatchedCount: Int = 0,
    val adNotice: String? = null,
    val fallbackTimerSeconds: Int = 0,
    val isRecordingUnlock: Boolean = false,
    val unlockRecorded: Boolean = false
) {
    val isAllVerified: Boolean
        get() = link != null && completedSteps >= totalSteps

    val currentStepNumber: Int
        get() = (completedSteps + 1).coerceAtMost(totalSteps)

    val canTapVerifyNow: Boolean
        get() = link != null &&
            !isAllVerified &&
            !isShowingAd &&
            stepCountdownSeconds == 0 &&
            fallbackTimerSeconds == 0
}

class SpLinkViewModel(
    private val repository: SpLinkRepository,
    private val adMobManager: AdMobManager,
    private val currentUserId: String
) : ViewModel() {

    val myLinksState: StateFlow<UiState<List<ShortLink>>> =
        repository.observeMyLinks(currentUserId)
            .map<List<ShortLink>, UiState<List<ShortLink>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing short links", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load your SP Links"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val historyState: StateFlow<UiState<List<VerificationRecord>>> =
        repository.observeVerificationHistory(currentUserId)
            .map<List<VerificationRecord>, UiState<List<VerificationRecord>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing verification history", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load verification history"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val _verifyState = MutableStateFlow(VerifySessionState())
    val verifyState: StateFlow<VerifySessionState> = _verifyState.asStateFlow()

    private val _isMutatingLink = MutableStateFlow(false)
    val isMutatingLink: StateFlow<Boolean> = _isMutatingLink.asStateFlow()

    private val _mutationError = MutableStateFlow<String?>(null)
    val mutationError: StateFlow<String?> = _mutationError.asStateFlow()

    private var countdownJob: Job? = null
    private var fallbackJob: Job? = null

    val rewardedAdStatus = adMobManager.rewardedStatus
    val interstitialAdStatus = adMobManager.interstitialStatus

    init {
        adMobManager.initializeAndPreload()
    }

    fun reloadTestAds() {
        adMobManager.forceReloadAllAds()
    }

    fun clearMutationError() {
        _mutationError.value = null
    }

    fun createShortLink(
        title: String,
        targetUrl: String,
        customCode: String?,
        onSuccess: (ShortLink) -> Unit
    ) {
        viewModelScope.launch {
            _isMutatingLink.value = true
            _mutationError.value = null
            val result = repository.createShortLink(title, targetUrl, customCode)
            _isMutatingLink.value = false
            result.fold(
                onSuccess = { created -> onSuccess(created) },
                onFailure = { err -> _mutationError.value = err.message ?: "Could not create SP Link" }
            )
        }
    }

    fun updateShortLink(
        linkId: String,
        title: String,
        targetUrl: String,
        active: Boolean,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            _isMutatingLink.value = true
            _mutationError.value = null
            val result = repository.updateShortLink(linkId, title, targetUrl, active)
            _isMutatingLink.value = false
            result.fold(
                onSuccess = { onSuccess() },
                onFailure = { err -> _mutationError.value = err.message ?: "Could not update SP Link" }
            )
        }
    }

    fun toggleLinkActive(link: ShortLink, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            val nextState = !link.active
            val result = repository.toggleLinkActive(link.shortCode, nextState)
            result.fold(
                onSuccess = {
                    onMessage(if (nextState) "Link activated" else "Link paused")
                },
                onFailure = { err ->
                    onMessage(err.message ?: "Failed to update link status")
                }
            )
        }
    }

    fun deleteShortLink(linkId: String, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            val result = repository.deleteShortLink(linkId)
            result.fold(
                onSuccess = { onMessage("SP Link deleted") },
                onFailure = { err -> onMessage(err.message ?: "Failed to delete link") }
            )
        }
    }

    fun startVerificationByLink(link: ShortLink) {
        countdownJob?.cancel()
        fallbackJob?.cancel()
        adMobManager.initializeAndPreload()
        _verifyState.value = VerifySessionState(
            isLoadingLink = false,
            link = link,
            totalSteps = link.verifySteps.toInt().coerceIn(1, 10),
            completedSteps = 0,
            stepCountdownSeconds = STEP_CHECK_SECONDS
        )
        startStepCountdown()
    }

    fun loadAndStartVerification(rawCodeOrUri: String, onLoaded: (ShortLink) -> Unit = {}) {
        countdownJob?.cancel()
        fallbackJob?.cancel()
        adMobManager.initializeAndPreload()
        _verifyState.value = VerifySessionState(isLoadingLink = true)

        viewModelScope.launch {
            val result = repository.resolveLinkByCode(rawCodeOrUri)
            result.fold(
                onSuccess = { link ->
                    _verifyState.value = VerifySessionState(
                        isLoadingLink = false,
                        link = link,
                        totalSteps = link.verifySteps.toInt().coerceIn(1, 10),
                        completedSteps = 0,
                        stepCountdownSeconds = STEP_CHECK_SECONDS
                    )
                    startStepCountdown()
                    onLoaded(link)
                },
                onFailure = { err ->
                    _verifyState.value = VerifySessionState(
                        isLoadingLink = false,
                        loadError = err.message ?: "Unable to resolve SP Link"
                    )
                }
            )
        }
    }

    private fun startStepCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            var remaining = STEP_CHECK_SECONDS
            while (remaining > 0) {
                _verifyState.update { it.copy(stepCountdownSeconds = remaining) }
                delay(1000L)
                remaining--
            }
            _verifyState.update { it.copy(stepCountdownSeconds = 0) }
        }
    }

    fun onVerifyCurrentStepClicked(context: Context) {
        val current = _verifyState.value
        if (!current.canTapVerifyNow) return

        _verifyState.update {
            it.copy(
                isShowingAd = true,
                adNotice = "Loading AdMob video ad for Step ${current.currentStepNumber}/${current.totalSteps}..."
            )
        }

        adMobManager.showVerificationVideoAd(
            context = context,
            onStepVerifiedByAd = {
                advanceStep(watchedRealAd = true)
            },
            onAdDismissedBeforeReward = {
                _verifyState.update {
                    it.copy(
                        isShowingAd = false,
                        adNotice = "Please watch the full video ad to complete Step ${it.currentStepNumber}/${it.totalSteps}."
                    )
                }
            },
            onAdUnavailable = { reason ->
                startFallbackSafetyCountdown(reason)
            }
        )
    }

    private fun startFallbackSafetyCountdown(reason: String) {
        fallbackJob?.cancel()
        fallbackJob = viewModelScope.launch {
            _verifyState.update {
                it.copy(
                    isShowingAd = false,
                    adNotice = "AdMob video ad unavailable ($reason). Completing in-app safety timer..."
                )
            }
            for (sec in FALLBACK_WAIT_SECONDS downTo 1) {
                _verifyState.update { it.copy(fallbackTimerSeconds = sec) }
                delay(1000L)
            }
            _verifyState.update { it.copy(fallbackTimerSeconds = 0) }
            advanceStep(watchedRealAd = false)
        }
    }

    private fun advanceStep(watchedRealAd: Boolean) {
        val prev = _verifyState.value
        val nextCompleted = (prev.completedSteps + 1).coerceAtMost(prev.totalSteps)
        val nextAdsWatched = prev.adsWatchedCount + if (watchedRealAd) 1 else 0
        val allDone = nextCompleted >= prev.totalSteps

        _verifyState.update {
            it.copy(
                completedSteps = nextCompleted,
                adsWatchedCount = nextAdsWatched,
                isShowingAd = false,
                adNotice = if (allDone) {
                    "All ${prev.totalSteps} verification steps completed! Tap Get Link below."
                } else {
                    "Step $nextCompleted/${prev.totalSteps} verified! Preparing next check..."
                }
            )
        }

        if (!allDone) {
            adMobManager.preloadRewardedVideo()
            adMobManager.preloadInterstitialVideo()
            startStepCountdown()
        }
    }

    fun recordGetLinkUnlock(onDestinationReady: (String) -> Unit) {
        val state = _verifyState.value
        val link = state.link ?: return
        if (!state.isAllVerified) return

        if (state.unlockRecorded) {
            onDestinationReady(link.targetUrl)
            return
        }

        viewModelScope.launch {
            _verifyState.update { it.copy(isRecordingUnlock = true) }
            val res = repository.recordUnlockCompletion(link, state.adsWatchedCount)
            _verifyState.update {
                it.copy(
                    isRecordingUnlock = false,
                    unlockRecorded = true
                )
            }
            if (res.isFailure) {
                Log.w(TAG, "Unlock log failed: ${res.exceptionOrNull()?.message}")
            }
            onDestinationReady(link.targetUrl)
        }
    }

    fun resetVerifySession() {
        countdownJob?.cancel()
        fallbackJob?.cancel()
        _verifyState.value = VerifySessionState()
    }

    override fun onCleared() {
        super.onCleared()
        countdownJob?.cancel()
        fallbackJob?.cancel()
    }

    companion object {
        private const val TAG = "SpLinkVM"
        private const val STOP_TIMEOUT_MILLIS = 5000L
        private const val STEP_CHECK_SECONDS = 3
        private const val FALLBACK_WAIT_SECONDS = 5
    }
}
