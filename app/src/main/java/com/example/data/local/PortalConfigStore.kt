package com.example.data.local

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.data.model.SpLinkCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class PortalConfig(
    val webPortalUrl: String = "",
    val appDownloadUrl: String = ""
) {
    val hasWebPortal: Boolean
        get() = webPortalUrl.startsWith("http://", ignoreCase = true) ||
            webPortalUrl.startsWith("https://", ignoreCase = true)

    val hasDownloadUrl: Boolean
        get() = appDownloadUrl.startsWith("http://", ignoreCase = true) ||
            appDownloadUrl.startsWith("https://", ignoreCase = true)
}

class PortalConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<PortalConfig> = _config.asStateFlow()

    private fun loadConfig(): PortalConfig {
        val storedWeb = prefs.getString(KEY_WEB_PORTAL_URL, null)?.trim().orEmpty()
        val storedApk = prefs.getString(KEY_APP_DOWNLOAD_URL, null)?.trim().orEmpty()
        return PortalConfig(
            webPortalUrl = storedWeb.ifEmpty { DEFAULT_WEB_PORTAL_URL },
            appDownloadUrl = storedApk.ifEmpty { DEFAULT_APP_DOWNLOAD_URL }
        )
    }

    fun saveConfig(webPortalUrl: String, appDownloadUrl: String): PortalConfig {
        val cleanPortal = normalizeOptionalHttpUrl(webPortalUrl).ifEmpty { DEFAULT_WEB_PORTAL_URL }
        val cleanDownload = normalizeOptionalHttpUrl(appDownloadUrl).ifEmpty { DEFAULT_APP_DOWNLOAD_URL }
        prefs.edit()
            .putString(KEY_WEB_PORTAL_URL, cleanPortal)
            .putString(KEY_APP_DOWNLOAD_URL, cleanDownload)
            .apply()
        val updated = PortalConfig(webPortalUrl = cleanPortal, appDownloadUrl = cleanDownload)
        _config.value = updated
        return updated
    }

    fun markLocallyCopiedOrShared(text: String) {
        val token = SpLinkCodec.extractEmbeddedLinkToken(text) ?: text.trim()
        if (token.isEmpty()) return
        prefs.edit().putString(KEY_LAST_OWN_COPIED, token).apply()
    }

    fun markDeferredLinkConsumed(token: String) {
        val normalized = SpLinkCodec.extractEmbeddedLinkToken(token) ?: token.trim()
        if (normalized.isEmpty()) return
        prefs.edit().putString(KEY_LAST_CONSUMED_DEFERRED, normalized).apply()
    }

    fun shouldAutoOpenDeferredToken(rawText: String): String? {
        val token = SpLinkCodec.extractEmbeddedLinkToken(rawText) ?: return null
        val lastOwn = prefs.getString(KEY_LAST_OWN_COPIED, null)
        val lastConsumed = prefs.getString(KEY_LAST_CONSUMED_DEFERRED, null)
        if (token == lastOwn || token == lastConsumed) {
            return null
        }
        return token
    }

    fun isReferrerChecked(): Boolean = prefs.getBoolean(KEY_REFERRER_CHECKED, false)

    fun markReferrerChecked() {
        prefs.edit().putBoolean(KEY_REFERRER_CHECKED, true).apply()
    }

    fun getLastCheckedClipTimestamp(): Long = prefs.getLong(KEY_LAST_CLIP_TS, -1L)

    fun setLastCheckedClipTimestamp(ts: Long) {
        prefs.edit().putLong(KEY_LAST_CLIP_TS, ts).apply()
    }

    fun shareLandingHtmlPage(context: Context, onError: (String) -> Unit) {
        try {
            val portalDir = File(appContext.cacheDir, "portal").apply { mkdirs() }
            val outFile = File(portalDir, "index.html")
            var html = appContext.assets.open("splink_gate.html").bufferedReader().use { it.readText() }
            val configuredApk = _config.value.appDownloadUrl
            if (configuredApk.isNotBlank()) {
                html = html.replace("__DEFAULT_APK_DOWNLOAD_URL__", configuredApk)
            } else {
                html = html.replace("__DEFAULT_APK_DOWNLOAD_URL__", "")
            }
            outFile.writeText(html, Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                outFile
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/html"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "SP Link Web Download Gate (index.html)")
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Upload this index.html to Netlify Drop, GitHub Pages, or Firebase Hosting, then paste its URL inside SP Link -> Ads & Info -> Web Gate URL."
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Export index.html Web Gate"))
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Could not export landing page HTML")
        }
    }

    companion object {
        const val DEFAULT_WEB_PORTAL_URL = "https://um681695-jpg.github.io/Splink/"
        const val DEFAULT_APP_DOWNLOAD_URL = "https://um681695-jpg.github.io/Splink/src/sp-link-debug.apk"

        private const val PREFS_NAME = "splink_portal_prefs"
        private const val KEY_WEB_PORTAL_URL = "web_portal_url"
        private const val KEY_APP_DOWNLOAD_URL = "app_download_url"
        private const val KEY_LAST_OWN_COPIED = "last_own_copied_token"
        private const val KEY_LAST_CONSUMED_DEFERRED = "last_consumed_deferred_token"
        private const val KEY_REFERRER_CHECKED = "install_referrer_checked"
        private const val KEY_LAST_CLIP_TS = "last_checked_clip_ts"

        private fun normalizeOptionalHttpUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }
    }
}
