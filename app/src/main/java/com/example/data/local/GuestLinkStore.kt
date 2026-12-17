package com.example.data.local

import android.content.Context
import com.example.data.model.ShortLink
import com.example.data.repository.SpLinkRepository
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class GuestLinkStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _links = MutableStateFlow(loadLinks())
    val links: StateFlow<List<ShortLink>> = _links.asStateFlow()

    fun createGuestLink(
        title: String,
        targetUrl: String,
        customCode: String?
    ): Result<ShortLink> {
        val normalizedUrl = SpLinkRepository.normalizeUrl(targetUrl)
        val resolvedTitle = title.trim().ifEmpty { SpLinkRepository.deriveDefaultTitle(normalizedUrl) }.take(80)
        val rawCode = customCode?.trim().orEmpty()
        var code = if (rawCode.isNotEmpty()) rawCode else SpLinkRepository.generateShortCode()

        if (!SpLinkRepository.isValidHttpUrl(normalizedUrl)) {
            return Result.failure(IllegalArgumentException("Enter a valid http:// or https:// URL."))
        }
        if (!SpLinkRepository.isValidShortCode(code)) {
            return Result.failure(
                IllegalArgumentException("Short code must be 4-24 characters using letters, numbers, '-' or '_'.")
            )
        }

        val current = _links.value.toMutableList()
        if (current.any { it.shortCode.equals(code, ignoreCase = true) }) {
            if (rawCode.isNotEmpty()) {
                return Result.failure(IllegalStateException("Short code '$code' already exists locally. Try another."))
            }
            repeat(5) {
                if (current.any { it.shortCode.equals(code, ignoreCase = true) }) {
                    code = SpLinkRepository.generateShortCode()
                }
            }
        }

        val newLink = ShortLink(
            id = code,
            userId = "guest",
            shortCode = code,
            title = resolvedTitle,
            targetUrl = normalizedUrl,
            verifySteps = SpLinkRepository.DEFAULT_VERIFY_STEPS,
            unlockCount = 0L,
            active = true,
            createdAt = Timestamp.now(),
            updatedAt = Timestamp.now()
        )
        current.add(0, newLink)
        saveLinks(current)
        _links.value = current
        return Result.success(newLink)
    }

    fun findByCode(code: String): ShortLink? {
        return _links.value.firstOrNull { it.shortCode.equals(code, ignoreCase = true) }
    }

    fun incrementUnlockCount(shortCode: String) {
        val updated = _links.value.map { link ->
            if (link.shortCode.equals(shortCode, ignoreCase = true)) {
                link.copy(unlockCount = link.unlockCount + 1L, updatedAt = Timestamp.now())
            } else {
                link
            }
        }
        saveLinks(updated)
        _links.value = updated
    }

    fun deleteGuestLink(shortCode: String) {
        val updated = _links.value.filterNot { it.shortCode.equals(shortCode, ignoreCase = true) }
        saveLinks(updated)
        _links.value = updated
    }

    private fun loadLinks(): List<ShortLink> {
        val raw = prefs.getString(KEY_GUEST_LINKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val code = obj.optString("shortCode", "")
                    val title = obj.optString("title", "")
                    val url = obj.optString("targetUrl", "")
                    if (code.isNotBlank() && url.isNotBlank()) {
                        add(
                            ShortLink(
                                id = code,
                                userId = "guest",
                                shortCode = code,
                                title = title,
                                targetUrl = url,
                                verifySteps = obj.optLong("verifySteps", 4L),
                                unlockCount = obj.optLong("unlockCount", 0L),
                                active = true,
                                createdAt = Timestamp(obj.optLong("createdSec", 0L), 0)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveLinks(list: List<ShortLink>) {
        val arr = JSONArray()
        list.forEach { link ->
            arr.put(
                JSONObject().apply {
                    put("shortCode", link.shortCode)
                    put("title", link.title)
                    put("targetUrl", link.targetUrl)
                    put("verifySteps", link.verifySteps)
                    put("unlockCount", link.unlockCount)
                    put("createdSec", link.createdAt?.seconds ?: (System.currentTimeMillis() / 1000L))
                }
            )
        }
        prefs.edit().putString(KEY_GUEST_LINKS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "splink_guest_prefs"
        private const val KEY_GUEST_LINKS = "guest_links_json"
    }
}
