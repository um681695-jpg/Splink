package com.example.data.repository

import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.AdminAccess
import com.example.data.model.EarnConfig
import com.example.data.model.PayoutMethod
import com.example.data.model.ShortLink
import com.example.data.model.UserWallet
import com.example.data.model.WithdrawalRequest
import com.example.data.model.WithdrawalStatus
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

class EarnRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google.")
    }

    private fun requireAdminEmail(): String {
        val user = auth.currentUser
            ?: throw IllegalStateException("Admin must be signed in.")
        val email = user.email?.trim().orEmpty()
        if (!AdminAccess.isAdminEmail(email)) {
            throw SecurityException("Access restricted to Admin (${AdminAccess.ADMIN_EMAIL}).")
        }
        return email
    }

    suspend fun ensureUserWalletExists(
        userId: String,
        email: String,
        displayName: String
    ): Result<Unit> {
        val path = "$COLLECTION_USERS/$userId"
        return try {
            val uid = requireUserId()
            require(uid == userId) { "Signed-in user mismatch." }
            val docRef = db.collection(COLLECTION_USERS).document(uid)
            val snap = docRef.get().await()
            val cleanEmail = email.trim().take(160)
            val cleanName = displayName.trim().take(100)
            if (!snap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "email" to cleanEmail,
                    "displayName" to cleanName,
                    "balanceMicros" to 0L,
                    "totalEarnedMicros" to 0L,
                    "totalWithdrawnMicros" to 0L,
                    "claimedPaidViews" to 0L,
                    "totalClicksCached" to 0L,
                    "blocked" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val isBlocked = snap.getBoolean("blocked") == true
                if (!isBlocked) {
                    val existingEmail = snap.getString("email").orEmpty()
                    val existingName = snap.getString("displayName").orEmpty()
                    if (existingEmail != cleanEmail || existingName != cleanName) {
                        docRef.update(
                            mapOf(
                                "email" to cleanEmail,
                                "displayName" to cleanName,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeMyWallet(userId: String): Flow<UserWallet> = flow {
        val uid = requireUserId()
        require(uid == userId) { "Signed-in user mismatch." }
        val path = "$COLLECTION_USERS/$uid"
        emitAll(
            db.collection(COLLECTION_USERS).document(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        UserWallet(id = uid, userId = uid)
                    } else {
                        snapshot.toObject(
                            UserWallet::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: UserWallet(id = uid, userId = uid)
                    }
                }
                .catch { error ->
                    unwrapAndThrowFirestore(error, OperationType.GET, path)
                }
        )
    }

    fun observeEarnConfig(): Flow<EarnConfig> = flow {
        requireUserId()
        val path = "$COLLECTION_APP_CONFIG/$DOC_CPM_SETTINGS"
        emitAll(
            db.collection(COLLECTION_APP_CONFIG).document(DOC_CPM_SETTINGS)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        EarnConfig()
                    } else {
                        snapshot.toObject(
                            EarnConfig::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: EarnConfig()
                    }
                }
                .catch { error ->
                    unwrapAndThrowFirestore(error, OperationType.GET, path)
                }
        )
    }

    fun observeMyWithdrawals(userId: String): Flow<List<WithdrawalRequest>> = flow {
        val uid = requireUserId()
        require(uid == userId) { "Signed-in user mismatch." }
        val path = COLLECTION_WITHDRAWALS
        emitAll(
            db.collection(COLLECTION_WITHDRAWALS)
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WithdrawalRequest::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    unwrapAndThrowFirestore(error, OperationType.LIST, path)
                }
        )
    }

    suspend fun syncCpmEarningsIfNeeded(
        userId: String,
        totalPaidViews: Long,
        totalClicks: Long,
        wallet: UserWallet,
        config: EarnConfig
    ): Result<Long> {
        if (wallet.createdAt == null || wallet.blocked) return Result.success(0L)
        val hasNewPaidViews = config.earnEnabled && totalPaidViews > wallet.claimedPaidViews
        val clicksChanged = totalClicks > wallet.totalClicksCached
        if (!hasNewPaidViews && !clicksChanged) {
            return Result.success(0L)
        }
        val path = "$COLLECTION_USERS/$userId"
        return try {
            val uid = requireUserId()
            require(uid == userId) { "Signed-in user mismatch." }
            val safeClicks = maxOf(totalClicks, totalPaidViews)
            if (hasNewPaidViews) {
                val deltaViews = totalPaidViews - wallet.claimedPaidViews
                val perView = config.effectivePerViewMicros(wallet)
                val earnedMicros = deltaViews * perView
                db.collection(COLLECTION_USERS).document(uid).update(
                    mapOf(
                        "balanceMicros" to wallet.balanceMicros + earnedMicros,
                        "totalEarnedMicros" to wallet.totalEarnedMicros + earnedMicros,
                        "claimedPaidViews" to totalPaidViews,
                        "totalClicksCached" to safeClicks,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(earnedMicros)
            } else {
                db.collection(COLLECTION_USERS).document(uid).update(
                    mapOf(
                        "totalClicksCached" to safeClicks,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success(0L)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun submitWithdrawalRequest(
        userId: String,
        userEmail: String,
        userName: String,
        amountMicros: Long,
        method: PayoutMethod,
        payoutAccount: String,
        wallet: UserWallet,
        config: EarnConfig
    ): Result<Unit> {
        val cleanAccount = payoutAccount.trim()
        val cleanEmail = userEmail.trim().ifEmpty { "user@splink.app" }.take(160)
        val cleanName = userName.trim().take(100)
        val withdrawalId = generateWithdrawalId()
        val path = "$COLLECTION_WITHDRAWALS/$withdrawalId"

        return try {
            val uid = requireUserId()
            require(uid == userId) { "Signed-in user mismatch." }
            require(!wallet.blocked) { "Your account has been suspended by Admin." }
            require(config.earnEnabled) { "Withdrawals are temporarily paused by admin." }
            require(amountMicros >= config.minWithdrawMicros && amountMicros >= 50_000L) {
                "Minimum withdrawal is ${config.minWithdrawDisplay}."
            }
            require(wallet.balanceMicros >= amountMicros) {
                "Insufficient balance. Available: ${config.formatMicros(wallet.balanceMicros)}."
            }
            require(cleanAccount.length in 3..160) {
                "Enter a valid ${method.label} account or ID (3-160 characters)."
            }

            val userRef = db.collection(COLLECTION_USERS).document(uid)
            val withdrawalRef = db.collection(COLLECTION_WITHDRAWALS).document(withdrawalId)

            val batch = db.batch()
            batch.update(
                userRef,
                mapOf(
                    "balanceMicros" to (wallet.balanceMicros - amountMicros),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                withdrawalRef,
                mapOf(
                    "userId" to uid,
                    "userEmail" to cleanEmail,
                    "userName" to cleanName,
                    "amountMicros" to amountMicros,
                    "amountDisplay" to config.formatMicros(amountMicros).take(40),
                    "payoutMethod" to method.name,
                    "payoutAccount" to cleanAccount,
                    "status" to WithdrawalStatus.PENDING.name,
                    "adminNote" to "",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    // ---- ADMIN OPERATIONS (pm8549013@gmail.com only) ----

    fun observeAllWithdrawals(): Flow<List<WithdrawalRequest>> = flow {
        requireAdminEmail()
        val path = COLLECTION_WITHDRAWALS
        emitAll(
            db.collection(COLLECTION_WITHDRAWALS)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WithdrawalRequest::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    unwrapAndThrowFirestore(error, OperationType.LIST, path)
                }
        )
    }

    fun observeAllUsers(): Flow<List<UserWallet>> = flow {
        requireAdminEmail()
        val path = COLLECTION_USERS
        emitAll(
            db.collection(COLLECTION_USERS)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        UserWallet::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.totalEarnedMicros }
                }
                .catch { error ->
                    unwrapAndThrowFirestore(error, OperationType.LIST, path)
                }
        )
    }

    fun observeAllLinks(): Flow<List<ShortLink>> = flow {
        requireAdminEmail()
        val path = SpLinkRepository.COLLECTION_SHORT_LINKS
        emitAll(
            db.collection(SpLinkRepository.COLLECTION_SHORT_LINKS)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ShortLink::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    unwrapAndThrowFirestore(error, OperationType.LIST, path)
                }
        )
    }

    suspend fun updateEarnConfig(config: EarnConfig): Result<Unit> {
        val path = "$COLLECTION_APP_CONFIG/$DOC_CPM_SETTINGS"
        return try {
            val adminEmail = requireAdminEmail()
            require(config.cpmCents in 50L..500000L) {
                "CPM rate must be between 0.50 and 5000.00 per 1,000 views."
            }
            require(config.minWithdrawCents in 50L..10000000L) {
                "Minimum withdrawal must be between 0.50 and 100,000.00."
            }
            val inrRate = config.inrPerUsd.coerceIn(1L, 1000L)
            val symbol = config.currencySymbol.trim().ifEmpty { "$" }.take(5)

            db.collection(COLLECTION_APP_CONFIG).document(DOC_CPM_SETTINGS).set(
                mapOf(
                    "cpmCents" to config.cpmCents,
                    "minWithdrawCents" to config.minWithdrawCents,
                    "inrPerUsd" to inrRate,
                    "currencySymbol" to symbol,
                    "earnEnabled" to config.earnEnabled,
                    "updatedBy" to adminEmail,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun adminSetUserBlocked(targetUserId: String, blocked: Boolean): Result<Unit> {
        val path = "$COLLECTION_USERS/$targetUserId"
        return try {
            requireAdminEmail()
            require(!AdminAccess.isAdminEmail(auth.currentUser?.email) || targetUserId != auth.currentUser?.uid || !blocked) {
                "Admin cannot block their own admin account."
            }
            db.collection(COLLECTION_USERS).document(targetUserId).update(
                mapOf(
                    "blocked" to blocked,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminSetUserCustomCpm(targetUserId: String, customCpmCents: Long?): Result<Unit> {
        val path = "$COLLECTION_USERS/$targetUserId"
        return try {
            requireAdminEmail()
            if (customCpmCents != null) {
                require(customCpmCents in 50L..500000L) {
                    "Custom CPM must be between $0.50 and $5000.00."
                }
            }
            db.collection(COLLECTION_USERS).document(targetUserId).update(
                mapOf(
                    "customCpmCents" to customCpmCents,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun processWithdrawal(
        withdrawal: WithdrawalRequest,
        newStatus: WithdrawalStatus,
        adminNote: String
    ): Result<Unit> {
        val path = "$COLLECTION_WITHDRAWALS/${withdrawal.id}"
        return try {
            requireAdminEmail()
            val cleanNote = adminNote.trim().take(200)
            val withdrawalRef = db.collection(COLLECTION_WITHDRAWALS).document(withdrawal.id)
            val userRef = db.collection(COLLECTION_USERS).document(withdrawal.userId)

            val batch = db.batch()
            batch.update(
                withdrawalRef,
                mapOf(
                    "status" to newStatus.name,
                    "adminNote" to cleanNote,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            if (newStatus == WithdrawalStatus.PAID || newStatus == WithdrawalStatus.REJECTED) {
                val userSnap = userRef.get().await()
                if (userSnap.exists()) {
                    val currentBalance = (userSnap.get("balanceMicros") as? Number)?.toLong() ?: 0L
                    val currentWithdrawn = (userSnap.get("totalWithdrawnMicros") as? Number)?.toLong() ?: 0L
                    when (newStatus) {
                        WithdrawalStatus.PAID -> {
                            batch.update(
                                userRef,
                                mapOf(
                                    "totalWithdrawnMicros" to (currentWithdrawn + withdrawal.amountMicros),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        WithdrawalStatus.REJECTED -> {
                            batch.update(
                                userRef,
                                mapOf(
                                    "balanceMicros" to (currentBalance + withdrawal.amountMicros),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        else -> Unit
                    }
                }
            }

            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminToggleLinkActive(shortCode: String, nextActive: Boolean): Result<Unit> {
        val path = "${SpLinkRepository.COLLECTION_SHORT_LINKS}/$shortCode"
        return try {
            requireAdminEmail()
            db.collection(SpLinkRepository.COLLECTION_SHORT_LINKS).document(shortCode).update(
                mapOf(
                    "active" to nextActive,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun adminDeleteLink(shortCode: String): Result<Unit> {
        val path = "${SpLinkRepository.COLLECTION_SHORT_LINKS}/$shortCode"
        return try {
            requireAdminEmail()
            db.collection(SpLinkRepository.COLLECTION_SHORT_LINKS).document(shortCode).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun unwrapAndThrowFirestore(
        error: Throwable,
        op: OperationType,
        path: String
    ): Nothing {
        val firestoreError = generateSequence<Throwable>(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val ex = firestoreError ?: (error as? Exception)
        if (ex != null && auth.currentUser != null) {
            handleFirestoreError(ex, op, path)
        }
        throw error
    }

    companion object {
        const val COLLECTION_USERS = "users"
        const val COLLECTION_WITHDRAWALS = "withdrawals"
        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_CPM_SETTINGS = "cpm_settings"

        private val RANDOM_CHARS = "abcdefghjkmnpqrstuvwxyz23456789"
        private val random = SecureRandom()

        private fun generateWithdrawalId(): String {
            val suffix = buildString {
                repeat(6) { append(RANDOM_CHARS[random.nextInt(RANDOM_CHARS.length)]) }
            }
            return "wd_${System.currentTimeMillis()}_$suffix"
        }
    }
}
