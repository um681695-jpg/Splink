package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AdminAccess
import com.example.data.model.EarnConfig
import com.example.data.model.PayoutMethod
import com.example.data.model.ShortLink
import com.example.data.model.UiState
import com.example.data.model.UserWallet
import com.example.data.model.WithdrawalRequest
import com.example.data.model.WithdrawalStatus
import com.example.data.repository.EarnRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class EarnAndAdminViewModel(
    private val repository: EarnRepository,
    private val currentUserId: String,
    private val currentUserEmail: String,
    private val currentUserName: String
) : ViewModel() {

    val isAdmin: Boolean = AdminAccess.isAdminEmail(currentUserEmail)

    val walletState: StateFlow<UiState<UserWallet>> =
        repository.observeMyWallet(currentUserId)
            .map<UserWallet, UiState<UserWallet>> { UiState.Success(it) }
            .catch { error ->
                emitFirestoreError(error, "Failed to load publisher wallet")
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val earnConfigState: StateFlow<EarnConfig> =
        repository.observeEarnConfig()
            .catch { error ->
                if (error is CancellationException &&
                    generateSequence<Throwable>(error) { it.cause }.filterIsInstance<FirebaseFirestoreException>().firstOrNull() == null
                ) {
                    throw error
                }
                emit(EarnConfig())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = EarnConfig()
            )

    val myWithdrawalsState: StateFlow<UiState<List<WithdrawalRequest>>> =
        repository.observeMyWithdrawals(currentUserId)
            .map<List<WithdrawalRequest>, UiState<List<WithdrawalRequest>>> { UiState.Success(it) }
            .catch { error ->
                emitFirestoreError(error, "Failed to load withdrawal history")
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    // Admin-only streams: only active when pm8549013@gmail.com is signed in
    val adminWithdrawalsState: StateFlow<UiState<List<WithdrawalRequest>>> =
        if (isAdmin) {
            repository.observeAllWithdrawals()
                .map<List<WithdrawalRequest>, UiState<List<WithdrawalRequest>>> { UiState.Success(it) }
                .catch { error -> emitFirestoreError(error, "Failed to load all withdrawals") }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = UiState.Loading
                )
        } else {
            flowOf<UiState<List<WithdrawalRequest>>>(UiState.Success(emptyList())).stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Success(emptyList())
            )
        }

    val adminUsersState: StateFlow<UiState<List<UserWallet>>> =
        if (isAdmin) {
            repository.observeAllUsers()
                .map<List<UserWallet>, UiState<List<UserWallet>>> { UiState.Success(it) }
                .catch { error -> emitFirestoreError(error, "Failed to load users") }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = UiState.Loading
                )
        } else {
            flowOf<UiState<List<UserWallet>>>(UiState.Success(emptyList())).stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Success(emptyList())
            )
        }

    val adminLinksState: StateFlow<UiState<List<ShortLink>>> =
        if (isAdmin) {
            repository.observeAllLinks()
                .map<List<ShortLink>, UiState<List<ShortLink>>> { UiState.Success(it) }
                .catch { error -> emitFirestoreError(error, "Failed to load all links") }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = UiState.Loading
                )
        } else {
            flowOf<UiState<List<ShortLink>>>(UiState.Success(emptyList())).stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Success(emptyList())
            )
        }

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private var lastSyncedKey: Triple<Long, Long, Long>? = null

    init {
        viewModelScope.launch {
            repository.ensureUserWalletExists(
                userId = currentUserId,
                email = currentUserEmail,
                displayName = currentUserName
            )
        }
    }

    fun syncCpmEarnings(totalPaidViews: Long, totalClicks: Long) {
        val wallet = (walletState.value as? UiState.Success)?.data ?: return
        if (wallet.blocked) return
        val config = earnConfigState.value
        val effectiveCpm = config.effectiveCpmCents(wallet)
        val key = Triple(totalPaidViews, totalClicks, effectiveCpm)
        val needsViewsSync = config.earnEnabled && totalPaidViews > wallet.claimedPaidViews
        val needsClicksSync = totalClicks > wallet.totalClicksCached
        if (!needsViewsSync && !needsClicksSync) return
        if (key == lastSyncedKey) return
        lastSyncedKey = key

        viewModelScope.launch {
            val res = repository.syncCpmEarningsIfNeeded(
                userId = currentUserId,
                totalPaidViews = totalPaidViews,
                totalClicks = totalClicks,
                wallet = wallet,
                config = config
            )
            if (res.isFailure) {
                lastSyncedKey = null
            }
        }
    }

    fun submitWithdrawal(
        amountMicros: Long,
        method: PayoutMethod,
        payoutAccount: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val wallet = (walletState.value as? UiState.Success)?.data
        if (wallet == null) {
            onError("Wallet is still loading.")
            return
        }
        if (wallet.blocked) {
            onError("Account suspended by Admin.")
            return
        }
        val config = earnConfigState.value
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.submitWithdrawalRequest(
                userId = currentUserId,
                userEmail = currentUserEmail,
                userName = currentUserName,
                amountMicros = amountMicros,
                method = method,
                payoutAccount = payoutAccount,
                wallet = wallet,
                config = config
            )
            _isBusy.value = false
            res.fold(
                onSuccess = { onSuccess() },
                onFailure = { err -> onError(err.message ?: "Withdrawal request failed") }
            )
        }
    }

    // ---- ADMIN ACTIONS ----

    fun saveAdminEarnConfig(newConfig: EarnConfig, onMessage: (String) -> Unit) {
        if (!isAdmin) return
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.updateEarnConfig(newConfig)
            _isBusy.value = false
            res.fold(
                onSuccess = { onMessage("Live CPM rates saved") },
                onFailure = { err -> onMessage(err.message ?: "Failed to save CPM settings") }
            )
        }
    }

    fun adminSetUserBlocked(targetUserId: String, blocked: Boolean, onMessage: (String) -> Unit) {
        if (!isAdmin) return
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.adminSetUserBlocked(targetUserId, blocked)
            _isBusy.value = false
            res.fold(
                onSuccess = { onMessage(if (blocked) "User blocked" else "User unblocked") },
                onFailure = { err -> onMessage(err.message ?: "Failed to update user status") }
            )
        }
    }

    fun adminSetUserCustomCpm(targetUserId: String, customCpmCents: Long?, onMessage: (String) -> Unit) {
        if (!isAdmin) return
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.adminSetUserCustomCpm(targetUserId, customCpmCents)
            _isBusy.value = false
            res.fold(
                onSuccess = {
                    onMessage(
                        if (customCpmCents == null) "User reset to Global CPM"
                        else "User CPM updated"
                    )
                },
                onFailure = { err -> onMessage(err.message ?: "Failed to update user CPM") }
            )
        }
    }

    fun adminProcessWithdrawal(
        withdrawal: WithdrawalRequest,
        newStatus: WithdrawalStatus,
        adminNote: String,
        onMessage: (String) -> Unit
    ) {
        if (!isAdmin) return
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.processWithdrawal(withdrawal, newStatus, adminNote)
            _isBusy.value = false
            res.fold(
                onSuccess = {
                    onMessage("Withdrawal marked as ${newStatus.label}")
                },
                onFailure = { err ->
                    onMessage(err.message ?: "Failed to process withdrawal")
                }
            )
        }
    }

    fun adminToggleLink(link: ShortLink, onMessage: (String) -> Unit) {
        if (!isAdmin) return
        viewModelScope.launch {
            val res = repository.adminToggleLinkActive(link.shortCode, !link.active)
            res.fold(
                onSuccess = { onMessage(if (!link.active) "Link activated" else "Link paused") },
                onFailure = { err -> onMessage(err.message ?: "Failed to update link") }
            )
        }
    }

    fun adminDeleteLink(shortCode: String, onMessage: (String) -> Unit) {
        if (!isAdmin) return
        viewModelScope.launch {
            val res = repository.adminDeleteLink(shortCode)
            res.fold(
                onSuccess = { onMessage("Link deleted by Admin") },
                onFailure = { err -> onMessage(err.message ?: "Failed to delete link") }
            )
        }
    }

    private suspend fun <T> kotlinx.coroutines.flow.FlowCollector<UiState<T>>.emitFirestoreError(
        error: Throwable,
        fallback: String
    ) {
        val firestoreError = generateSequence<Throwable>(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.w(TAG, fallback, root)
        emit(UiState.Error(root.message ?: fallback))
    }

    companion object {
        private const val TAG = "EarnAdminVM"
        private const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
