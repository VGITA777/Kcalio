package com.kcalio.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivacyPolicyContentParityTest {

    @Test
    fun markdownSourceOfTruth_matchesMetadataHeadingsUrlsAndTechnicalTokens() {
        val markdown = resolveProjectFile("PRIVACY_POLICY.md").readText()

        // 1. Metadata parity
        assertTrue(markdown.contains("**Effective Date:** ${PrivacyPolicyDocument.EFFECTIVE_DATE}"))
        assertTrue(markdown.contains("**Last Updated:** ${PrivacyPolicyDocument.LAST_UPDATED}"))
        assertTrue(markdown.contains("`${PrivacyPolicyDocument.PACKAGE_NAME}`"))
        assertTrue(markdown.contains(PrivacyPolicyDocument.MAINTAINER_HANDLE))

        // 2. Exact 13 section headings parity (order + case-insensitive text)
        val headingRegex = Regex("""(?m)^##\s+(\d+)\.\s+(.+?)\s*$""")
        val markdownHeadings = headingRegex.findAll(markdown).toList()
        assertEquals(
            "PRIVACY_POLICY.md section count must match PrivacyPolicySectionId.entries",
            PrivacyPolicySectionId.entries.size,
            markdownHeadings.size,
        )

        markdownHeadings.forEachIndexed { index, match ->
            val mdNumber = match.groupValues[1].toInt()
            val mdTitle = match.groupValues[2].trim()
            val section = PrivacyPolicySectionId.entries[index]
            assertEquals(index + 1, mdNumber)
            assertEquals(String.format("%02d", mdNumber), section.numberLabel)
            assertEquals(
                "Section $mdNumber heading drifted from PRIVACY_POLICY.md",
                mdTitle.lowercase(),
                section.title.lowercase(),
            )
        }

        // 3. Exact bidirectional HTTPS hyperlink parity between PRIVACY_POLICY.md and screen model
        val markdownLinkRegex = Regex("""\]\((https://[^)\s]+)\)""")
        val markdownUrls = markdownLinkRegex.findAll(markdown)
            .map { it.groupValues[1] }
            .toSet()
        assertTrue("Expected external HTTPS links in PRIVACY_POLICY.md", markdownUrls.isNotEmpty())
        assertEquals(
            "Interactive URLs on PrivacyPolicyScreen must exactly match HTTPS links in PRIVACY_POLICY.md",
            markdownUrls,
            PrivacyPolicyDocument.allInteractiveUrls,
        )
        PrivacyPolicyDocument.allInteractiveUrls.forEach { url ->
            assertTrue("All interactive links must use HTTPS: $url", url.startsWith("https://"))
        }

        // 4. Subsection structure parity (4.1-4.4, 7.1-7.3, and Library-Merged Manifest Entries)
        val stringsXml = resolveProjectFile("app/src/main/res/values/strings.xml").readText()
        val expectedSubsections = listOf(
            "4.1" to "privacy_policy_ai_nano_heading",
            "4.2" to "privacy_policy_ai_byok_heading",
            "4.3" to "privacy_policy_ai_disabled_heading",
            "4.4" to "privacy_policy_ai_review_heading",
            "7.1" to "privacy_policy_security_key_heading",
            "7.2" to "privacy_policy_security_backup_exclusion_heading",
            "7.3" to "privacy_policy_security_manual_exports_heading",
        )
        expectedSubsections.forEach { (code, stringKey) ->
            val mdSubsectionRegex = Regex("""(?m)^###\s+${Regex.escape(code)}\s+(.+?)\s*$""")
            val mdSubMatch = mdSubsectionRegex.find(markdown)
            assertTrue("Expected ### $code subsection in PRIVACY_POLICY.md", mdSubMatch != null)
            val mdSubTitle = mdSubMatch!!.groupValues[1].replace("`", "").trim()
            val xmlRegex = Regex("""<string name="${Regex.escape(stringKey)}">([^<]+)</string>""")
            val xmlTitle = xmlRegex.find(stringsXml)?.groupValues?.get(1)
                ?.replace("&amp;", "&")
                ?.trim()
            assertEquals(
                "Subsection $code heading in strings.xml ($stringKey) drifted from PRIVACY_POLICY.md",
                mdSubTitle.lowercase(),
                xmlTitle?.lowercase(),
            )
        }

        // 5. All key technical identifiers and factual disclosures exist in both markdown and screen model
        val renderedCorpus = buildRenderedCorpus()
        val requiredTechnicalTokens = listOf(
            // Storage files & DBs
            "user.db",
            "kcalio_preferences",
            "encrypted_api_key.pb",
            "kcalio_tink_keyset_prefs",
            "kcalio_byok_keyset",
            "catalog.db",
            "catalog_asset_revision.txt",
            "com.google.mlkit.internal",
            "com.google.android.datatransport.events",
            // Permissions & merged manifest entries
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "com.google.android.apps.aicore.service.BIND_SERVICE",
            "com.google.android.aicore",
            "com.kcalio.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            // AI, security, photo & backup technical guarantees
            "com.google.mlkit:genai-prompt",
            "MlKitInitProvider",
            "checkStatus()",
            "firebaselogging.googleapis.com",
            "generativelanguage.googleapis.com",
            "x-goog-api-key",
            "PickVisualMedia",
            "TakePicture",
            "cacheDir/ai_images/",
            "1024 px",
            "80%",
            "ARGB_8888",
            "onCleared()",
            "AES256-GCM",
            "android-keystore://kcalio_byok_master_key",
            "android:allowBackup=\"false\"",
            "backup_rules.xml",
            "data_extraction_rules.xml",
            "VACUUM INTO",
            "cacheDir/backup_tmp/",
            "RFC 4180",
        )

        requiredTechnicalTokens.forEach { token ->
            assertTrue(
                "Token '$token' expected in PRIVACY_POLICY.md",
                markdown.contains(token),
            )
            assertTrue(
                "Token '$token' missing from PrivacyPolicyDocument in-app screen content",
                renderedCorpus.contains(token),
            )
        }

        // 6. Every listed "never requested" permission matches PRIVACY_POLICY.md Section 6
        PrivacyPolicyDocument.neverRequestedPermissions.forEach { perm ->
            val tokenToCheck = if (perm.contains("SMS")) "SMS/Call Log" else perm
            assertTrue(
                "Never-requested permission '$tokenToCheck' missing from PRIVACY_POLICY.md",
                markdown.contains(tokenToCheck),
            )
        }
    }

    @Test
    fun appManifestBackupRulesAndLogging_matchPrivacyPolicyGuarantees() {
        val manifest = resolveProjectFile("app/src/main/AndroidManifest.xml").readText()
        val backupRules = resolveProjectFile("app/src/main/res/xml/backup_rules.xml").readText()
        val extractionRules = resolveProjectFile("app/src/main/res/xml/data_extraction_rules.xml").readText()
        val filePaths = resolveProjectFile("app/src/main/res/xml/file_paths.xml").readText()

        // Declared permissions in app manifest must match PrivacyPolicyDocument.declaredPermissions exactly
        val usesPermRegex = Regex("""<uses-permission\s+android:name="([^"]+)"""")
        val manifestPermissions = usesPermRegex.findAll(manifest)
            .map { it.groupValues[1] }
            .toSet()
        val documentedPermissions = PrivacyPolicyDocument.declaredPermissions
            .map { it.permissionName }
            .toSet()
        assertEquals(
            "App AndroidManifest.xml permissions drifted from PrivacyPolicyDocument.declaredPermissions",
            documentedPermissions,
            manifestPermissions,
        )

        // None of the never-requested permissions may appear in AndroidManifest.xml
        PrivacyPolicyDocument.neverRequestedPermissions
            .filterNot { it.contains("SMS") }
            .forEach { forbidden ->
                assertFalse(
                    "Forbidden permission '$forbidden' must not be declared in AndroidManifest.xml",
                    manifest.contains("android.permission.$forbidden"),
                )
            }

        // Backup exclusion guarantees
        assertTrue(
            "AndroidManifest.xml must declare android:allowBackup=\"false\"",
            manifest.contains("android:allowBackup=\"false\""),
        )
        val requiredBackupExclusions = listOf(
            """domain="root" path="."""",
            """domain="file" path="."""",
            """domain="file" path="datastore/."""",
            """domain="database" path="."""",
            """domain="sharedpref" path="."""",
            """domain="external" path="."""",
        )
        requiredBackupExclusions.forEach { exclusion ->
            assertTrue("backup_rules.xml missing $exclusion", backupRules.contains(exclusion))
            assertTrue("data_extraction_rules.xml missing $exclusion", extractionRules.contains(exclusion))
        }
        assertTrue(extractionRules.contains("<cloud-backup>") && extractionRules.contains("<device-transfer>"))

        // FileProvider must only expose cache-path ai_images/ (never wildcard root)
        assertTrue(filePaths.contains("""path="ai_images/""""))
        assertFalse(filePaths.contains("""path="/""""))
        assertFalse(filePaths.contains("""path=".""""))

        // Zero android.util.Log calls across all main Kotlin sources (Section 7.1 guarantee)
        val mainSourceRoot = resolveProjectDirectory("app/src/main/java")
        val logCallRegex = Regex("""(?m)^\s*import\s+android\.util\.Log\b|\bandroid\.util\.Log\.""")
        val offenders = mainSourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file ->
                // Ignore prose string literals in PrivacyPolicyContent.kt mentioning android.util.Log
                file.name != "PrivacyPolicyContent.kt" && logCallRegex.containsMatchIn(file.readText())
            }
            .map { it.relativeTo(mainSourceRoot).path }
            .toList()
        assertEquals(
            "Section 7.1 guarantees zero android.util.Log calls in app code, found in: $offenders",
            emptyList<String>(),
            offenders,
        )
    }

    private fun buildRenderedCorpus(): String = buildString {
        appendLine(PrivacyPolicyDocument.EFFECTIVE_DATE)
        appendLine(PrivacyPolicyDocument.LAST_UPDATED)
        appendLine(PrivacyPolicyDocument.APP_NAME)
        appendLine(PrivacyPolicyDocument.PACKAGE_NAME)
        appendLine(PrivacyPolicyDocument.overviewIntro)
        PrivacyPolicyDocument.corePillars.forEach {
            appendLine(it.title)
            appendLine(it.summary)
        }
        appendLine(PrivacyPolicyDocument.egressIntro)
        PrivacyPolicyDocument.egressCircumstances.forEach {
            appendLine(it.title)
            appendLine(it.body)
        }
        appendLine(PrivacyPolicyDocument.localStorageIntro)
        (PrivacyPolicyDocument.localStorageEntries + PrivacyPolicyDocument.nonPersonalLocalFiles).forEach {
            appendLine(it.category)
            appendLine(it.storageLocation)
            it.fileTokens.forEach { token -> appendLine(token) }
            appendLine(it.fieldsStored)
            appendLine(it.purpose)
        }
        appendLine(PrivacyPolicyDocument.notCollectedIntro)
        PrivacyPolicyDocument.notCollectedItems.forEach { appendLine(it) }
        appendLine(PrivacyPolicyDocument.aiIntro)
        PrivacyPolicyDocument.aiNanoPoints.forEach {
            appendLine(it.title)
            appendLine(it.body)
        }
        appendLine(PrivacyPolicyDocument.mlKitDiagnosticsHeading)
        appendLine(PrivacyPolicyDocument.mlKitDiagnosticsIntro)
        PrivacyPolicyDocument.mlKitDiagnosticFields.forEach { appendLine(it) }
        appendLine(PrivacyPolicyDocument.mlKitDiagnosticsAssurance)
        appendLine(PrivacyPolicyDocument.byokEndpointToken)
        PrivacyPolicyDocument.aiByokPoints.forEach {
            appendLine(it.title)
            appendLine(it.body)
        }
        PrivacyPolicyDocument.aiDisabledPoints.forEach { appendLine(it) }
        appendLine(PrivacyPolicyDocument.aiReviewNote)
        PrivacyPolicyDocument.photoLifecycleItems.forEach {
            appendLine(it.title)
            appendLine(it.body)
        }
        appendLine(PrivacyPolicyDocument.permissionsIntro)
        (PrivacyPolicyDocument.declaredPermissions + PrivacyPolicyDocument.mergedManifestEntries).forEach {
            appendLine(it.permissionName)
            appendLine(it.sourceLabel.orEmpty())
            appendLine(it.purpose)
        }
        PrivacyPolicyDocument.neverRequestedPermissions.forEach { appendLine(it) }
        PrivacyPolicyDocument.apiKeySecurityPoints.forEach { appendLine(it) }
        PrivacyPolicyDocument.autoBackupPoints.forEach { appendLine(it) }
        appendLine(PrivacyPolicyDocument.manualExportIntro)
        PrivacyPolicyDocument.manualExportItems.forEach {
            appendLine(it.title)
            appendLine(it.body)
        }
        appendLine(PrivacyPolicyDocument.unencryptedExportWarning)
        appendLine(PrivacyPolicyDocument.externalLinksIntro)
        PrivacyPolicyDocument.retentionControls.forEach {
            appendLine(it.title)
            appendLine(it.body)
        }
        appendLine(PrivacyPolicyDocument.healthNoticeBody)
        appendLine(PrivacyPolicyDocument.childrenPrivacyBody)
        appendLine(PrivacyPolicyDocument.changesPolicyBody)
        appendLine(PrivacyPolicyDocument.contactBody)
    }

    private fun resolveProjectFile(relativeFromRoot: String): File {
        return listOf(
            File(relativeFromRoot),
            File("..", relativeFromRoot),
        ).firstOrNull { it.isFile }
            ?: error("Could not locate project file '$relativeFromRoot'")
    }

    private fun resolveProjectDirectory(relativeFromRoot: String): File {
        return listOf(
            File(relativeFromRoot),
            File("..", relativeFromRoot),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate project directory '$relativeFromRoot'")
    }
}
