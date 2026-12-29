package com.kcalio.app.ui.settings

import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleAiStudioLinksTest {

    @Test
    fun openExternalUriSafely_dispatchesUriAndReturnsTrueOnSuccess() {
        val openedUris = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                openedUris.add(uri)
            }
        }

        assertTrue(GoogleAiStudioLinks.openExternalUriSafely(handler, GoogleAiStudioLinks.API_KEYS_URL))
        assertTrue(GoogleAiStudioLinks.openExternalUriSafely(handler, GoogleAiStudioLinks.MODEL_IDS_URL))
        assertEquals(
            listOf(GoogleAiStudioLinks.API_KEYS_URL, GoogleAiStudioLinks.MODEL_IDS_URL),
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

        assertFalse(GoogleAiStudioLinks.openExternalUriSafely(noBrowserHandler, GoogleAiStudioLinks.API_KEYS_URL))
        assertFalse(GoogleAiStudioLinks.openExternalUriSafely(composeWrappedHandler, GoogleAiStudioLinks.MODEL_IDS_URL))
    }
}
