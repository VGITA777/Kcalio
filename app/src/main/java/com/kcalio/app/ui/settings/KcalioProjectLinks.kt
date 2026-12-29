package com.kcalio.app.ui.settings

import androidx.compose.ui.platform.UriHandler

object KcalioProjectLinks {
    const val GITHUB_REPO_URL: String = "https://github.com/VGITA777/Kcalio"
    const val GITHUB_REPO_DISPLAY_HOST: String = "github.com/VGITA777/Kcalio"

    const val PRIVACY_POLICY_URL: String =
        "https://github.com/VGITA777/Kcalio/blob/master/PRIVACY_POLICY.md"
    const val PRIVACY_POLICY_DISPLAY_HOST: String =
        "github.com/VGITA777/Kcalio/blob/master/PRIVACY_POLICY.md"

    /**
     * Opens an external HTTPS link through [uriHandler] without throwing when no browser
     * application is installed or able to handle the intent.
     *
     * @return `true` if the URI was dispatched cleanly, `false` if no handler could open it.
     */
    fun openExternalUriSafely(uriHandler: UriHandler, uri: String): Boolean =
        GoogleAiStudioLinks.openExternalUriSafely(uriHandler, uri)
}
