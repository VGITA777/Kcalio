package com.kcalio.app.ui.settings

import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KcalioProjectLinksTest {

    @Test
    fun githubRepoUrl_pointsToOfficialOpenSourceRepository() {
        assertEquals("https://github.com/VGITA777/Kcalio", KcalioProjectLinks.GITHUB_REPO_URL)
        assertEquals("github.com/VGITA777/Kcalio", KcalioProjectLinks.GITHUB_REPO_DISPLAY_HOST)
        assertTrue(KcalioProjectLinks.GITHUB_REPO_URL.startsWith("https://"))
        assertTrue(KcalioProjectLinks.GITHUB_REPO_URL.endsWith(KcalioProjectLinks.GITHUB_REPO_DISPLAY_HOST))
    }

    @Test
    fun privacyPolicyUrl_pointsToCanonicalRepositoryDocument() {
        assertEquals(
            "https://github.com/VGITA777/Kcalio/blob/master/PRIVACY_POLICY.md",
            KcalioProjectLinks.PRIVACY_POLICY_URL,
        )
        assertEquals(
            "github.com/VGITA777/Kcalio/blob/master/PRIVACY_POLICY.md",
            KcalioProjectLinks.PRIVACY_POLICY_DISPLAY_HOST,
        )
        assertTrue(KcalioProjectLinks.PRIVACY_POLICY_URL.startsWith("https://"))
        assertTrue(KcalioProjectLinks.PRIVACY_POLICY_URL.endsWith(KcalioProjectLinks.PRIVACY_POLICY_DISPLAY_HOST))
    }

    @Test
    fun openExternalUriSafely_dispatchesProjectUrlsAndReturnsTrueOnSuccess() {
        val openedUris = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) {
                openedUris.add(uri)
            }
        }

        assertTrue(KcalioProjectLinks.openExternalUriSafely(handler, KcalioProjectLinks.GITHUB_REPO_URL))
        assertTrue(KcalioProjectLinks.openExternalUriSafely(handler, KcalioProjectLinks.PRIVACY_POLICY_URL))
        assertEquals(
            listOf(
                KcalioProjectLinks.GITHUB_REPO_URL,
                KcalioProjectLinks.PRIVACY_POLICY_URL,
            ),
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

        assertFalse(KcalioProjectLinks.openExternalUriSafely(noBrowserHandler, KcalioProjectLinks.GITHUB_REPO_URL))
        assertFalse(KcalioProjectLinks.openExternalUriSafely(composeWrappedHandler, KcalioProjectLinks.GITHUB_REPO_URL))
    }
}
