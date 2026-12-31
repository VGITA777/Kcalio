package com.kcalio.app.ui.settings

import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler
import com.kcalio.app.domain.model.AiProviderPreset

data class ProviderLinks(
    val apiKeysUrl: String,
    val apiKeysDisplayHost: String,
    val modelIdsUrl: String,
    val modelIdsDisplayHost: String,
)

object AiProviderLinks {
    private val linksByPreset: Map<AiProviderPreset, ProviderLinks> = mapOf(
        AiProviderPreset.GEMINI to ProviderLinks(
            apiKeysUrl = "https://aistudio.google.com/apikey",
            apiKeysDisplayHost = "aistudio.google.com/apikey",
            modelIdsUrl = "https://ai.google.dev/gemini-api/docs/models",
            modelIdsDisplayHost = "ai.google.dev/gemini-api/docs/models",
        ),
        AiProviderPreset.OPENAI to ProviderLinks(
            apiKeysUrl = "https://platform.openai.com/api-keys",
            apiKeysDisplayHost = "platform.openai.com/api-keys",
            modelIdsUrl = "https://platform.openai.com/docs/models",
            modelIdsDisplayHost = "platform.openai.com/docs/models",
        ),
        AiProviderPreset.ANTHROPIC to ProviderLinks(
            apiKeysUrl = "https://console.anthropic.com/settings/keys",
            apiKeysDisplayHost = "console.anthropic.com/settings/keys",
            modelIdsUrl = "https://docs.anthropic.com/en/docs/about-claude/models",
            modelIdsDisplayHost = "docs.anthropic.com/en/docs/about-claude/models",
        ),
        AiProviderPreset.OPENROUTER to ProviderLinks(
            apiKeysUrl = "https://openrouter.ai/settings/keys",
            apiKeysDisplayHost = "openrouter.ai/settings/keys",
            modelIdsUrl = "https://openrouter.ai/models",
            modelIdsDisplayHost = "openrouter.ai/models",
        ),
        AiProviderPreset.GROQ to ProviderLinks(
            apiKeysUrl = "https://console.groq.com/keys",
            apiKeysDisplayHost = "console.groq.com/keys",
            modelIdsUrl = "https://console.groq.com/docs/models",
            modelIdsDisplayHost = "console.groq.com/docs/models",
        ),
    )

    fun linksFor(preset: AiProviderPreset): ProviderLinks? = linksByPreset[preset]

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
