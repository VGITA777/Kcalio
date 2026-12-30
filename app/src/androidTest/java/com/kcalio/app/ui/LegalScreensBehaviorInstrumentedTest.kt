package com.kcalio.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kcalio.app.R
import com.kcalio.app.ui.settings.AboutSection
import com.kcalio.app.ui.settings.KcalioProjectLinks
import com.kcalio.app.ui.settings.PrivacyPolicyScreen
import com.kcalio.app.ui.settings.TermsOfUseScreen
import com.kcalio.app.ui.settings.legal.LegalDocuments
import com.kcalio.app.ui.theme.KcalioTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegalScreensBehaviorInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun aboutSection_rendersPrivacyAndTermsRowsAndInvokesCallbacks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val opensInBrowserLabel = context.getString(R.string.settings_external_link_opens_browser)
        val githubActionLabel = context.getString(R.string.settings_about_github_action)
        val privacyTitle = context.getString(R.string.settings_about_privacy_policy_title)
        val termsTitle = context.getString(R.string.settings_about_terms_of_use_title)

        var githubClicks = 0
        var privacyClicks = 0
        var termsClicks = 0

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                AboutSection(
                    opensInBrowserLabel = opensInBrowserLabel,
                    onOpenGithubRepo = { githubClicks++ },
                    onOpenPrivacyPolicy = { privacyClicks++ },
                    onOpenTermsOfUse = { termsClicks++ },
                )
            }
        }

        composeRule.onNodeWithText(privacyTitle).assertIsDisplayed().performClick()
        composeRule.onNodeWithText(termsTitle).assertIsDisplayed().performClick()
        composeRule.onNode(hasContentDescription(githubActionLabel, substring = true))
            .assertIsDisplayed()
            .performClick()

        composeRule.runOnIdle {
            assertEquals(1, privacyClicks)
            assertEquals(1, termsClicks)
            assertEquals(1, githubClicks)
        }
    }

    @Test
    fun termsOfUseScreen_tocJumpUpdatesSelectionAndHandlesPinnedBottomSectionAndActions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val heroTitle = context.getString(R.string.terms_of_use_hero_title)
        val openOnlineLabel = context.getString(R.string.terms_of_use_open_online_action)
        val navigateBackDesc = context.getString(R.string.navigate_back)
        val sections = LegalDocuments.termsOfUse.sections
        val firstSection = sections.first()
        val healthSection = sections.first { it.number == 2 }
        val lastSection = sections.last()

        var backClicks = 0
        val openedUrls = mutableListOf<String>()

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                TermsOfUseScreen(
                    onNavigateBack = { backClicks++ },
                    onOpenPrivacyPolicy = {},
                    onOpenExternalUrl = { openedUrls.add(it) },
                )
            }
        }

        val tocMatcher = hasScrollToIndexAction() and hasAnyChild(isSelectable())
        val firstChip = hasText(firstSection.numberLabel) and isSelectable()
        val healthChip = hasText(healthSection.numberLabel) and isSelectable()
        val bottomChip = hasText(lastSection.numberLabel) and isSelectable()

        composeRule.onNodeWithText(heroTitle).assertIsDisplayed()
        composeRule.onNode(firstChip).assertIsDisplayed().assertIsSelected()

        // Top bar external action
        composeRule.onNode(hasContentDescription(openOnlineLabel, substring = true))
            .assertIsDisplayed()
            .performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(KcalioProjectLinks.TERMS_OF_USE_URL), openedUrls)
        }

        // Jump to middle section via TOC chip
        composeRule.onNode(tocMatcher).performScrollToNode(healthChip)
        composeRule.onNode(healthChip).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(
                hasText(healthSection.title) and isHeading(),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasText(healthSection.title) and isHeading())
            .assertIsDisplayed()
        composeRule.onNode(healthChip).assertIsSelected()
        composeRule.onNode(tocMatcher).performScrollToNode(firstChip)
        composeRule.onNode(firstChip).assertIsNotSelected()

        // Jump to bottom section (verifies pinned bottom TOC selection)
        composeRule.onNode(tocMatcher).performScrollToNode(bottomChip)
        composeRule.onNode(bottomChip).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(
                hasText(lastSection.title) and isHeading(),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasText(lastSection.title) and isHeading())
            .assertIsDisplayed()
        composeRule.onNode(bottomChip).assertIsSelected()

        // Navigate back
        composeRule.onNodeWithContentDescription(navigateBackDesc).performClick()
        composeRule.runOnIdle {
            assertEquals(1, backClicks)
        }
    }

    @Test
    fun termsOfUseScreen_invokesInAppPrivacyPolicyAndExternalLicenseLink() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val openPrivacyRowTitle = context.getString(R.string.terms_of_use_open_privacy_in_app_title)

        var openPrivacyClicks = 0
        val openedUrls = mutableListOf<String>()

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                TermsOfUseScreen(
                    onNavigateBack = {},
                    onOpenPrivacyPolicy = { openPrivacyClicks++ },
                    onOpenExternalUrl = { openedUrls.add(it) },
                    initialSectionNumber = 1,
                )
            }
        }

        val readingList = hasScrollToIndexAction() and !hasAnyChild(isSelectable())
        composeRule.onNode(readingList).performScrollToNode(hasText(openPrivacyRowTitle))
        composeRule.onNodeWithText(openPrivacyRowTitle).assertIsDisplayed().performClick()

        val gplLinkHost = KcalioProjectLinks.LICENSE_DISPLAY_HOST
        composeRule.onNode(readingList).performScrollToNode(hasText(gplLinkHost))
        composeRule.onNodeWithText(gplLinkHost).assertIsDisplayed().performClick()

        composeRule.runOnIdle {
            assertEquals(1, openPrivacyClicks)
            assertEquals(listOf(KcalioProjectLinks.LICENSE_URL), openedUrls)
        }
    }

    @Test
    fun privacyPolicyScreen_tocJumpUpdatesSelectionAndOpensInAppTermsOfUse() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val heroTitle = context.getString(R.string.privacy_policy_hero_title)
        val openOnlineLabel = context.getString(R.string.privacy_policy_open_online_action)
        val openTermsRowTitle = context.getString(R.string.privacy_policy_open_terms_in_app_title)
        val sections = LegalDocuments.privacyPolicy.sections
        val firstSection = sections.first()
        val localDataSection = sections.first { it.number == 2 }
        val healthSection = sections.first { it.title.contains("health", ignoreCase = true) }
        val lastSection = sections.last()

        var openTermsClicks = 0
        val openedUrls = mutableListOf<String>()

        composeRule.setContent {
            KcalioTheme(dynamicColor = false) {
                PrivacyPolicyScreen(
                    onNavigateBack = {},
                    onOpenTermsOfUse = { openTermsClicks++ },
                    onOpenExternalUrl = { openedUrls.add(it) },
                )
            }
        }

        val tocMatcher = hasScrollToIndexAction() and hasAnyChild(isSelectable())
        val readingList = hasScrollToIndexAction() and !hasAnyChild(isSelectable())
        val overviewChip = hasText(firstSection.numberLabel) and isSelectable()
        val localDataChip = hasText(localDataSection.numberLabel) and isSelectable()
        val healthChip = hasText(healthSection.numberLabel) and isSelectable()
        val contactChip = hasText(lastSection.numberLabel) and isSelectable()

        composeRule.onNodeWithText(heroTitle).assertIsDisplayed()
        composeRule.onNode(overviewChip).assertIsDisplayed().assertIsSelected()

        // Top bar external link
        composeRule.onNode(hasContentDescription(openOnlineLabel, substring = true))
            .assertIsDisplayed()
            .performClick()
        composeRule.runOnIdle {
            assertEquals(listOf(KcalioProjectLinks.PRIVACY_POLICY_URL), openedUrls)
        }

        // Jump to Section 02 via TOC chip
        composeRule.onNode(tocMatcher).performScrollToNode(localDataChip)
        composeRule.onNode(localDataChip).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(
                hasText(localDataSection.title) and isHeading(),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasText(localDataSection.title) and isHeading())
            .assertIsDisplayed()
        composeRule.onNode(localDataChip).assertIsSelected()

        // Jump to Health notice section and tap the in-app Terms of Use cross-link row
        composeRule.onNode(tocMatcher).performScrollToNode(healthChip)
        composeRule.onNode(healthChip).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(hasText(openTermsRowTitle)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(readingList).performScrollToNode(hasText(openTermsRowTitle))
        composeRule.onNodeWithText(openTermsRowTitle).assertIsDisplayed().performClick()
        composeRule.runOnIdle {
            assertEquals(1, openTermsClicks)
        }

        // Jump to bottom section (Contact) and verify pinned TOC highlight
        composeRule.onNode(tocMatcher).performScrollToNode(contactChip)
        composeRule.onNode(contactChip).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodes(
                hasText(lastSection.title) and isHeading(),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(hasText(lastSection.title) and isHeading())
            .assertIsDisplayed()
        composeRule.onNode(contactChip).assertIsSelected()
    }
}
