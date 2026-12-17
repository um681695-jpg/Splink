package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.R
import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.ShortLink
import com.example.data.model.SpLinkCodec
import com.example.data.model.VerificationRecord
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

class SpLinkRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeMyLinks(userId: String): Flow<List<ShortLink>> = flow {
        val uid = requireUserId()
        require(uid == userId) { "Signed-in user mismatch." }
        val path = COLLECTION_SHORT_LINKS
        emitAll(
            db.collection(COLLECTION_SHORT_LINKS)
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ShortLink::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeVerificationHistory(userId: String): Flow<List<VerificationRecord>> = flow {
        val uid = requireUserId()
        require(uid == userId) { "Signed-in user mismatch." }
        val path = "users/$uid/$SUBCOLLECTION_VERIFICATIONS"
        emitAll(
            db.collection("users").document(uid).collection(SUBCOLLECTION_VERIFICATIONS)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        VerificationRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.unlockedAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createShortLink(
        title: String,
        targetUrl: String,
        customCode: String? = null
    ): Result<ShortLink> {
        val normalizedUrl = normalizeUrl(targetUrl)
        val resolvedTitle = title.trim().ifEmpty { deriveDefaultTitle(normalizedUrl) }.take(80)
        val rawCode = customCode?.trim().orEmpty()
        var code = if (rawCode.isNotEmpty()) rawCode else generateShortCode()
        var docPath = "$COLLECTION_SHORT_LINKS/$code"

        return try {
            val uid = requireUserId()
            require(resolvedTitle.length in 1..80) { "Title must be between 1 and 80 characters." }
            require(isValidHttpUrl(normalizedUrl)) { "Enter a valid http:// or https:// URL." }
            require(isValidShortCode(code)) {
                "Short code must be 4-24 characters using letters, numbers, '-' or '_'."
            }

            var docRef = db.collection(COLLECTION_SHORT_LINKS).document(code)
            var existing = docRef.get().await()
            if (existing.exists()) {
                if (rawCode.isNotEmpty()) {
                    return Result.failure(IllegalStateException("Short code '$code' is already taken. Try another code."))
                }
                repeat(3) {
                    if (existing.exists()) {
                        code = generateShortCode()
                        docPath = "$COLLECTION_SHORT_LINKS/$code"
                        docRef = db.collection(COLLECTION_SHORT_LINKS).document(code)
                        existing = docRef.get().await()
                    }
                }
                if (existing.exists()) {
                    return Result.failure(IllegalStateException("Could not allocate a unique code. Please try again."))
                }
            }

            val payload = mapOf(
                "userId" to uid,
                "shortCode" to code,
                "title" to resolvedTitle,
                "targetUrl" to normalizedUrl,
                "verifySteps" to DEFAULT_VERIFY_STEPS,
                "clickCount" to 0L,
                "unlockCount" to 0L,
                "active" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()

            Result.success(
                ShortLink(
                    id = code,
                    userId = uid,
                    shortCode = code,
                    title = resolvedTitle,
                    targetUrl = normalizedUrl,
                    verifySteps = DEFAULT_VERIFY_STEPS,
                    clickCount = 0L,
                    unlockCount = 0L,
                    active = true,
                    createdAt = Timestamp.now(),
                    updatedAt = Timestamp.now()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateShortLink(
        linkId: String,
        title: String,
        targetUrl: String,
        active: Boolean
    ): Result<Unit> {
        val trimmedTitle = title.trim()
        val normalizedUrl = normalizeUrl(targetUrl)
        val docPath = "$COLLECTION_SHORT_LINKS/$linkId"

        return try {
            requireUserId()
            require(isValidShortCode(linkId)) { "Invalid link code." }
            require(trimmedTitle.length in 1..80) { "Title must be between 1 and 80 characters." }
            require(isValidHttpUrl(normalizedUrl)) { "Enter a valid http:// or https:// URL." }

            db.collection(COLLECTION_SHORT_LINKS).document(linkId).update(
                mapOf(
                    "title" to trimmedTitle,
                    "targetUrl" to normalizedUrl,
                    "active" to active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleLinkActive(linkId: String, active: Boolean): Result<Unit> {
        val docPath = "$COLLECTION_SHORT_LINKS/$linkId"
        return try {
            requireUserId()
            require(isValidShortCode(linkId)) { "Invalid link code." }
            db.collection(COLLECTION_SHORT_LINKS).document(linkId).update(
                mapOf(
                    "active" to active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteShortLink(linkId: String): Result<Unit> {
        val docPath = "$COLLECTION_SHORT_LINKS/$linkId"
        return try {
            requireUserId()
            require(isValidShortCode(linkId)) { "Invalid link code." }
            db.collection(COLLECTION_SHORT_LINKS).document(linkId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun resolveLinkByCode(rawInput: String): Result<ShortLink> {
        val code = extractShortCode(rawInput)
        val docPath = "$COLLECTION_SHORT_LINKS/$code"
        return try {
            requireUserId()
            require(isValidShortCode(code)) {
                "Enter a valid SP Link (e.g. splink://verify/sp7k9m) or 4-24 character code."
            }
            val snap = db.collection(COLLECTION_SHORT_LINKS).document(code).get().await()
            val link = snap.toObject(
                ShortLink::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            if (!snap.exists() || link == null) {
                val decoded = SpLinkCodec.decodeShareableUri(rawInput)
                if (decoded != null) {
                    Result.success(decoded)
                } else {
                    Result.failure(IllegalStateException("No SP Link found for code '$code'."))
                }
            } else if (!link.active) {
                Result.failure(IllegalStateException("This SP Link is currently paused by its creator."))
            } else {
                // Record a click/view on the link when a visitor opens it
                runCatching {
                    db.collection(COLLECTION_SHORT_LINKS).document(code).update(
                        mapOf(
                            "clickCount" to FieldValue.increment(1L),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                Result.success(link.copy(clickCount = link.clickCount + 1L))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val decoded = SpLinkCodec.decodeShareableUri(rawInput)
            if (decoded != null) {
                Result.success(decoded)
            } else {
                handleFirestoreError(e, OperationType.GET, docPath)
                Result.failure(e)
            }
        }
    }

    suspend fun recordUnlockCompletion(link: ShortLink, adsWatched: Int): Result<Unit> {
        val linkPath = "$COLLECTION_SHORT_LINKS/${link.shortCode}"
        return try {
            val uid = requireUserId()
            val clampedAds = adsWatched.coerceIn(0, 10).toLong()

            if (link.userId != "guest") {
                db.collection(COLLECTION_SHORT_LINKS).document(link.shortCode).update(
                    mapOf(
                        "unlockCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            val historyRef = db.collection("users").document(uid)
                .collection(SUBCOLLECTION_VERIFICATIONS).document()
            val historyPayload = mapOf(
                "linkId" to link.shortCode,
                "title" to link.title,
                "targetUrl" to link.targetUrl,
                "stepsCompleted" to link.verifySteps.coerceIn(1L, 10L),
                "adsWatched" to clampedAds,
                "unlockedAt" to FieldValue.serverTimestamp()
            )
            historyRef.set(historyPayload).await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, linkPath)
            Result.failure(e)
        }
    }

    companion object {
        const val COLLECTION_SHORT_LINKS = "short_links"
        const val SUBCOLLECTION_VERIFICATIONS = "verifications"
        const val DEFAULT_VERIFY_STEPS = 4L

        private val CODE_REGEX = Regex("^[a-zA-Z0-9_\\-]{4,24}$")
        private val URL_REGEX = Regex("^https?://.+")
        private val RANDOM_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789"
        private val secureRandom = SecureRandom()

        fun generateShortCode(): String {
            val suffix = buildString {
                repeat(6) {
                    append(RANDOM_ALPHABET[secureRandom.nextInt(RANDOM_ALPHABET.length)])
                }
            }
            return "sp$suffix"
        }

        fun extractShortCode(rawInput: String): String {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return ""
            val embedded = SpLinkCodec.extractEmbeddedLinkToken(trimmed)
            val target = embedded ?: trimmed
            return when {
                target.startsWith("splink://verify/", ignoreCase = true) ->
                    target.substringAfter("splink://verify/").substringBefore("?").trim('/')
                target.contains("/verify/", ignoreCase = true) ->
                    target.substringAfter("/verify/").substringBefore("?").trim('/')
                else -> target
            }
        }

        fun normalizeUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim().replace("\\s+".toRegex(), "")
            return if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else if (trimmed.isNotEmpty()) {
                "https://$trimmed"
            } else {
                ""
            }
        }

        fun deriveDefaultTitle(normalizedUrl: String): String {
            val host = try {
                Uri.parse(normalizedUrl).host?.removePrefix("www.")?.trim().orEmpty()
            } catch (_: Exception) {
                ""
            }
            return if (host.isNotEmpty()) {
                "SP Link • $host".take(80)
            } else {
                "Protected Link"
            }
        }

        fun isValidShortCode(code: String): Boolean = CODE_REGEX.matches(code)

        fun isValidHttpUrl(url: String): Boolean {
            if (url.length !in 10..2048 || !URL_REGEX.matches(url)) return false
            val host = try {
                Uri.parse(url).host?.trim().orEmpty()
            } catch (_: Exception) {
                ""
            }
            return host.isNotEmpty()
        }
    }
}
