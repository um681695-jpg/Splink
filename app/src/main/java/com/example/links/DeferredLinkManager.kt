package com.example.links

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Log
import com.android.installreferrer.api.InstallReferrerClient
import com.android.installreferrer.api.InstallReferrerStateListener
import com.example.data.local.PortalConfigStore
import com.example.data.model.SpLinkCodec

class DeferredLinkManager(
    context: Context,
    private val portalConfigStore: PortalConfigStore
) {
    private val appContext = context.applicationContext

    fun checkPlayInstallReferrerOnce(onDeferredLinkFound: (String) -> Unit) {
        if (portalConfigStore.isReferrerChecked()) return
        try {
            val client = InstallReferrerClient.newBuilder(appContext).build()
            client.startConnection(object : InstallReferrerStateListener {
                override fun onInstallReferrerSetupFinished(responseCode: Int) {
                    portalConfigStore.markReferrerChecked()
                    try {
                        if (responseCode == InstallReferrerClient.InstallReferrerResponse.OK) {
                            val rawReferrer = client.installReferrer?.installReferrer.orEmpty()
                            val token = SpLinkCodec.extractEmbeddedLinkToken(rawReferrer)
                            if (!token.isNullOrBlank()) {
                                val consumable = portalConfigStore.shouldAutoOpenDeferredToken(token)
                                if (!consumable.isNullOrBlank()) {
                                    portalConfigStore.markDeferredLinkConsumed(consumable)
                                    onDeferredLinkFound(consumable)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Error reading install referrer: ${e.message}")
                    } finally {
                        try {
                            client.endConnection()
                        } catch (_: Exception) {
                        }
                    }
                }

                override fun onInstallReferrerServiceDisconnected() = Unit
            })
        } catch (e: Exception) {
            portalConfigStore.markReferrerChecked()
            Log.w(TAG, "InstallReferrer unavailable: ${e.message}")
        }
    }

    fun checkClipboardForPendingLink(onDeferredLinkFound: (String) -> Unit) {
        try {
            val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return
            if (!clipboard.hasPrimaryClip()) return

            val desc = clipboard.primaryClipDescription ?: return
            val hasText = desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
            if (!hasText) return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val clipTs = desc.timestamp
                if (clipTs > 0L && clipTs == portalConfigStore.getLastCheckedClipTimestamp()) {
                    return
                }
                if (clipTs > 0L) {
                    portalConfigStore.setLastCheckedClipTimestamp(clipTs)
                }
            }

            val clipText = clipboard.primaryClip
                ?.getItemAt(0)
                ?.coerceToText(appContext)
                ?.toString()
                ?.trim()
                .orEmpty()
            if (clipText.isEmpty()) return

            val token = portalConfigStore.shouldAutoOpenDeferredToken(clipText) ?: return
            portalConfigStore.markDeferredLinkConsumed(token)
            onDeferredLinkFound(token)
        } catch (e: Exception) {
            Log.w(TAG, "Clipboard deferred check skipped: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "DeferredLinkMgr"
    }
}
