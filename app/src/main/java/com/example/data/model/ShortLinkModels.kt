package com.example.data.model

import android.net.Uri
import android.util.Base64
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import org.json.JSONObject
import java.net.URLDecoder

@Keep
@IgnoreExtraProperties
data class ShortLink(
    @DocumentId val id: String = "",
    val userId: String = "",
    val shortCode: String = "",
    val title: String = "",
    val targetUrl: String = "",
    val verifySteps: Long = 4L,
    val clickCount: Long = 0L,
    val unlockCount: Long = 0L,
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val inAppUri: String
        get() = "splink://verify/$shortCode"

    @get:Exclude
    val shareableUri: String
        get() = SpLinkCodec.encodeShareableUri(shortCode, title, targetUrl, verifySteps)
}

@Keep
@IgnoreExtraProperties
data class VerificationRecord(
    @DocumentId val id: String = "",
    val linkId: String = "",
    val title: String = "",
    val targetUrl: String = "",
    val stepsCompleted: Long = 4L,
    val adsWatched: Long = 0L,
    @ServerTimestamp val unlockedAt: Timestamp? = null
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

object SpLinkCodec {
    private val CODE_REGEX = Regex("^[a-zA-Z0-9_\\-]{4,24}$")
    private val URL_REGEX = Regex("^https?://.+")
    private val SPLINK_IN_TEXT_REGEX = Regex("""splink://verify/[a-zA-Z0-9_\-]{4,24}(?:\?[^\s]+)?""", RegexOption.IGNORE_CASE)
    private val HTTP_IN_TEXT_REGEX = Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE)

    fun encodePayload(
        title: String,
        targetUrl: String,
        verifySteps: Long = 4L
    ): String? {
        return try {
            val json = JSONObject().apply {
                put("t", title.take(80))
                put("u", targetUrl)
                put("s", verifySteps.coerceIn(1L, 10L))
            }.toString()
            Base64.encodeToString(
                json.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
        } catch (_: Exception) {
            null
        }
    }

    fun encodeShareableUri(
        shortCode: String,
        title: String,
        targetUrl: String,
        verifySteps: Long = 4L
    ): String {
        val encoded = encodePayload(title, targetUrl, verifySteps)
        return if (!encoded.isNullOrBlank()) {
            "splink://verify/$shortCode?d=$encoded"
        } else {
            "splink://verify/$shortCode"
        }
    }

    fun buildShareUrl(
        link: ShortLink,
        webPortalUrl: String,
        appDownloadUrl: String
    ): String {
        val cleanPortal = webPortalUrl.trim()
        if (cleanPortal.startsWith("https://", ignoreCase = true) ||
            cleanPortal.startsWith("http://", ignoreCase = true)
        ) {
            val encodedPayload = encodePayload(link.title, link.targetUrl, link.verifySteps).orEmpty()
            val builder = Uri.parse(cleanPortal).buildUpon()
                .appendQueryParameter("c", link.shortCode)
            if (encodedPayload.isNotEmpty()) {
                builder.appendQueryParameter("d", encodedPayload)
            }
            val cleanApk = appDownloadUrl.trim()
            val portalPrefix = cleanPortal.trimEnd('/') + "/"
            val isSameOriginApk = cleanApk.startsWith(portalPrefix, ignoreCase = true)
            if (!isSameOriginApk && (
                    cleanApk.startsWith("https://", ignoreCase = true) ||
                    cleanApk.startsWith("http://", ignoreCase = true)
                )
            ) {
                builder.appendQueryParameter("apk", cleanApk)
            }
            return builder.build().toString()
        }
        return link.shareableUri
    }

    fun buildShareMessage(
        link: ShortLink,
        webPortalUrl: String,
        appDownloadUrl: String
    ): String {
        val cleanPortal = webPortalUrl.trim()
        val cleanApk = appDownloadUrl.trim()
        return when {
            cleanPortal.startsWith("http://", ignoreCase = true) ||
                cleanPortal.startsWith("https://", ignoreCase = true) -> {
                val gateUrl = buildShareUrl(link, cleanPortal, cleanApk)
                "Open '${link.title}' safely via SP Link (4-step verify):\n$gateUrl"
            }
            cleanApk.startsWith("http://", ignoreCase = true) ||
                cleanApk.startsWith("https://", ignoreCase = true) -> {
                "Open '${link.title}' safely inside SP Link:\n" +
                    "Link: ${link.shareableUri}\n" +
                    "Code: ${link.shortCode}\n\n" +
                    "No SP Link app? Copy this message, download the app below & open it to verify automatically:\n" +
                    cleanApk
            }
            else -> {
                "Open '${link.title}' safely inside SP Link:\n" +
                    "Link: ${link.shareableUri}\n" +
                    "Code: ${link.shortCode}"
            }
        }
    }

    fun extractEmbeddedLinkToken(rawText: String?): String? {
        val text = rawText?.trim().orEmpty()
        if (text.isEmpty()) return null

        SPLINK_IN_TEXT_REGEX.find(text)?.value?.let { match ->
            return match.trimEnd('.', ',', ';', ')', ']')
        }

        // Check if text is a URL (or contains a URL) with ?c=<code>&d=<payload> or /verify/<code>
        for (match in HTTP_IN_TEXT_REGEX.findAll(text)) {
            val candidateUrl = match.value.trimEnd('.', ',', ';', ')', ']')
            val parsed = try {
                Uri.parse(candidateUrl)
            } catch (_: Exception) {
                null
            } ?: continue

            val queryLink = parsed.getQueryParameter("link")
            if (!queryLink.isNullOrBlank()) {
                extractEmbeddedLinkToken(queryLink)?.let { return it }
            }

            val codeFromQuery = parsed.getQueryParameter("c")?.trim()
                ?: parsed.getQueryParameter("code")?.trim()
            val codeFromPath = parsed.path?.substringAfter("/verify/", "")
                ?.substringBefore("/")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val code = codeFromQuery ?: codeFromPath
            val payload = parsed.getQueryParameter("d")?.trim()

            if (!code.isNullOrBlank() && CODE_REGEX.matches(code)) {
                return if (!payload.isNullOrBlank()) {
                    "splink://verify/$code?d=$payload"
                } else {
                    "splink://verify/$code"
                }
            }
        }

        // Check Play Install Referrer style key-value e.g. splink=splink%3A%2F%2Fverify%2F...
        if (text.contains("splink=", ignoreCase = true)) {
            val rawVal = text.substringAfter("splink=").substringBefore("&").trim()
            val decoded = try {
                URLDecoder.decode(rawVal, "UTF-8")
            } catch (_: Exception) {
                rawVal
            }
            if (decoded.isNotEmpty() && decoded != text) {
                return extractEmbeddedLinkToken(decoded)
            }
        }

        return null
    }

    fun decodeShareableUri(rawInput: String): ShortLink? {
        val candidate = extractEmbeddedLinkToken(rawInput) ?: rawInput.trim()
        if (!candidate.contains("?d=", ignoreCase = true)) return null
        return try {
            val afterPrefix = if (candidate.startsWith("splink://verify/", ignoreCase = true)) {
                candidate.substringAfter("splink://verify/")
            } else {
                candidate
            }
            val code = afterPrefix.substringBefore("?").trim('/')
            val payloadPart = afterPrefix.substringAfter("?d=").substringBefore("&").trim()
            if (!CODE_REGEX.matches(code) || payloadPart.isEmpty()) return null

            val jsonBytes = Base64.decode(
                payloadPart,
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            val obj = JSONObject(String(jsonBytes, Charsets.UTF_8))
            val title = obj.optString("t", "Protected Link").trim().ifEmpty { "Protected Link" }
            val url = obj.optString("u", "").trim()
            val steps = obj.optLong("s", 4L).coerceIn(1L, 10L)

            if (url.length !in 10..2048 || !URL_REGEX.matches(url)) return null

            ShortLink(
                id = code,
                userId = "guest",
                shortCode = code,
                title = title.take(80),
                targetUrl = url,
                verifySteps = steps,
                unlockCount = 0L,
                active = true
            )
        } catch (_: Exception) {
            null
        }
    }
}
