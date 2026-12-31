package com.kcalio.app.ui.settings

import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler
import com.kcalio.app.domain.model.AiProviderPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiProviderLinksTest {

    @Test
    fun linksFor_returnsHttpsLinksForHostedProvidersAndNullForLocalOrCustom() {
        val expectedCloudPresets = listOf(
            AiProviderPreset.GEMINI to "https://aistudio.google.com/apikey",
            AiProviderPreset.OPENAI to "https://platform.openai.com/api-keys",
            AiProviderPreset.ANTHROPIC to "https://console.anthropic.com/settings/keys",
            AiProviderPreset.OPENROUTER to "https://openrouter.ai/settings/keys",
            AiProviderPreset.GROQ to "https://console.groq.com/keys",
        )

        expectedCloudPresets.forEach { (preset, expectedApiKeysUrl) ->
            val links = AiProviderLinks.linksFor(preset)
            assertNotNull("Expected non-null links for $preset", links)
            requireNotNull(links)
            assertEquals(expectedApiKeysUrl, links.apiKeysUrl)
            assertTrue("API keys URL must be HTTPS: ${links.apiKeysUrl}", links.apiKeysUrl.startsWith("https://"))
            assertTrue("Model IDs URL must be HTTPS: ${links.modelIdsUrl}", links.modelIdsUrl.startsWith("https://"))
            assertTrue(links.apiKeysDisplayHost.isNotBlank())
            assertTrue(links.modelIdsDisplayHost.isNotBlank())
            assertTrue(links.apiKeysUrl.removePrefix("https://") == links.apiKeysDisplayHost)
            assertTrue(links.modelIdsUrl.removePrefix("https://") == links.modelIdsDisplayHost)
        }

        assertNull(AiProviderLinks.linksFor(AiProviderPreset.OLLAMA_LOCAL))
        assertNull(AiProviderLinks.linksFor(AiProviderPreset.CUSTOM))
    }

    @Test
    fun openExternalUriSafely_dispatchesUriAndReturnsTrueOnSuccess() {
        val openedUris = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                openedUris.add(uri)
            }
        }

        val geminiLinks = AiProviderLinks.linksFor(AiProviderPreset.GEMINI)!!
        val anthropicLinks = AiProviderLinks.linksFor(AiProviderPreset.ANTHROPIC)!!

        assertTrue(AiProviderLinks.openExternalUriSafely(handler, geminiLinks.apiKeysUrl))
        assertTrue(AiProviderLinks.openExternalUriSafely(handler, anthropicLinks.modelIdsUrl))
        assertEquals(
            listOf(geminiLinks.apiKeysUrl, anthropicLinks.modelIdsUrl),
            openedUris,
        )
    }

    @Test
    fun openExternalUriSafely_catchesActivityNotFoundAndIllegalArgumentWithoutThrowing() {
        val noBrowserHandler = object : UriHandler {
            override fun openUri(uri: String) {
                throw ActivityNotFoundException("No Activity found to handle Intent")
            }
        }
        val composeWrappedHandler = object : UriHandler {
            override fun openUri(uri: String) {
                throw IllegalArgumentException("Can't open URI", ActivityNotFoundException())
            }
        }

        val openAiLinks = AiProviderLinks.linksFor(AiProviderPreset.OPENAI)!!
        assertFalse(AiProviderLinks.openExternalUriSafely(noBrowserHandler, openAiLinks.apiKeysUrl))
        assertFalse(AiProviderLinks.openExternalUriSafely(composeWrappedHandler, openAiLinks.modelIdsUrl))
        assertFalse(AiProviderLinks.openExternalUriSafely(composeWrappedHandler, "not a valid uri"))
    }
}
