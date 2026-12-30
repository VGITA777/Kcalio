package com.kcalio.app.ui.settings.legal

/**
 * Single runtime entry point for Kcalio's legal documents, parsed lazily from the build-time
 * embedded root `PRIVACY_POLICY.md` and `TERMS_OF_USE.md` files.
 */
object LegalDocuments {
    val privacyPolicy: LegalDocument by lazy(LazyThreadSafetyMode.PUBLICATION) {
        LegalMarkdownParser.parse(LegalMarkdownSources.PRIVACY_POLICY_MARKDOWN)
    }

    val termsOfUse: LegalDocument by lazy(LazyThreadSafetyMode.PUBLICATION) {
        LegalMarkdownParser.parse(LegalMarkdownSources.TERMS_OF_USE_MARKDOWN)
    }

    /**
     * Triggers lazy AST parsing off the main thread (e.g. from Settings on `Dispatchers.Default`)
     * so first navigation into Privacy Policy or Terms of Use incurs zero main-thread parse work.
     */
    fun warmUp() {
        privacyPolicy
        termsOfUse
    }
}
