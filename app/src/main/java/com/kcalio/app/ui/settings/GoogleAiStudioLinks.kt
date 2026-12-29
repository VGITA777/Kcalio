package com.kcalio.app.ui.settings

import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler

object GoogleAiStudioLinks {
    const val API_KEYS_URL: String = "https://aistudio.google.com/apikey"
    const val API_KEYS_DISPLAY_HOST: String = "aistudio.google.com/apikey"

    const val MODEL_IDS_URL: String = "https://ai.google.dev/gemini-api/docs/models"
    const val MODEL_IDS_DISPLAY_HOST: String = "ai.google.dev/gemini-api/docs/models"

    /**
     * Opens an external HTTPS link through [uriHandler] without throwing when no browser
     * application is installed or able to handle the intent.
     *
     * @return `true` if the URI was dispatched cleanly, `false` if no handler could open it.
     */
    fun openExternalUriSafely(uriHandler: UriHandler, uri: String): Boolean {
        return try {
            uriHandler.openUri(uri)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}
