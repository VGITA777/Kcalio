package com.kcalio.app.ui.settings

import com.kcalio.app.ui.settings.legal.LegalBlock
import com.kcalio.app.ui.settings.legal.LegalDocuments
import com.kcalio.app.ui.settings.legal.toPlainText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivacyPolicyContentParityTest {

    @Test
    fun parsedPrivacyPolicy_preservesAllMetadataHeadingsSubsectionsLinksAndTechnicalTokens() {
        val markdown = resolveProjectFile("PRIVACY_POLICY.md").readText(Charsets.UTF_8)
        val document = LegalDocuments.privacyPolicy

        // 1. Metadata parity
        assertNotNull(document.metadata.effectiveDate)
        assertNotNull(document.metadata.lastUpdated)
        assertEquals("com.kcalio.app", document.metadata.packageName)
        assertTrue(markdown.contains("**Effective Date:** ${document.metadata.effectiveDate}"))
        assertTrue(markdown.contains("**Last Updated:** ${document.metadata.lastUpdated}"))

        // 2. Hero preamble (At-a-glance pillars) present and non-empty
        assertTrue(
            "Expected hero preamble blocks parsed from PRIVACY_POLICY.md",
            document.heroPreambleBlocks.isNotEmpty(),
        )

        // 3. Exact section count, numbering, and heading parity with PRIVACY_POLICY.md
        val headingRegex = Regex("""(?m)^##\s+(\d+)\.\s+(.+?)\s*$""")
        val markdownHeadings = headingRegex.findAll(markdown).toList()
        assertEquals(markdownHeadings.size, document.sections.size)
        markdownHeadings.forEachIndexed { index, match ->
            val mdNumber = match.groupValues[1].toInt()
            val mdTitle = match.groupValues[2].trim()
            val section = document.sections[index]
            assertEquals(mdNumber, section.number)
            assertEquals(String.format("%02d", mdNumber), section.numberLabel)
            assertEquals(mdTitle, section.title)
        }

        // 4. Exact bidirectional HTTPS hyperlink parity
        val markdownLinkRegex = Regex("""\]\((https://[^)\s]+)\)""")
        val markdownUrls = markdownLinkRegex.findAll(markdown)
            .map { it.groupValues[1] }
            .toSet()
        assertTrue("Expected external HTTPS links in PRIVACY_POLICY.md", markdownUrls.isNotEmpty())
        assertEquals(markdownUrls, document.allExternalUrls)
        document.allExternalUrls.forEach { url ->
            assertTrue("All interactive links must use HTTPS: $url", url.startsWith("https://"))
        }

        // 5. All ### subsections parsed cleanly
        val subHeadingRegex = Regex("""(?m)^###\s+(.+?)\s*$""")
        val expectedSubCount = subHeadingRegex.findAll(markdown).count()
        val parsedSubCount = document.sections.sumOf { section ->
            section.blocks.count { it is LegalBlock.SubsectionHeading }
        }
        assertEquals(expectedSubCount, parsedSubCount)

        // 6. All key technical identifiers exist in both markdown and parsed document corpus
        val renderedCorpus = document.toPlainTextCorpus()
        val requiredTechnicalTokens = listOf(
            "user.db",
            "kcalio_preferences",
            "encrypted_api_key.pb",
            "keysByProvider",
            "kcalio_tink_keyset_prefs",
            "kcalio_byok_keyset",
            "catalog.db",
            "catalog_asset_revision.txt",
            "com.google.mlkit.internal",
            "com.google.android.datatransport.events",
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.CAMERA",
            "android.hardware.camera",
            "android.hardware.camera.autofocus",
            "android:required=\"false\"",
            "barcode_products",
            "barcode_product_portions",
            "barcode_custom_food_links",
            "barcode_online_lookup_enabled",
            "world.openfoodfacts.org",
            "ODbL 1.0",
            "ch_PP-OCRv5_det_mobile.onnx",
            "latin_PP-OCRv5_rec_mobile.onnx",
            "filesDir/ocr_models/ppocr_v5_latin/",
            "4d97c44a20d30a81aad087d6a396b08f786c4635742afc391f6621f5c6ae78ae",
            "b20bd37c168a570f583afbc8cd7925603890efbcdc000a59e22c269d160b5f5a",
            "com.microsoft.onnxruntime:onnxruntime-android",
            "BARCODE",
            "LABEL_OCR",
            "OPEN_FOOD_FACTS",
            "USER_MANUAL",
            "com.google.android.apps.aicore.service.BIND_SERVICE",
            "com.google.android.aicore",
            "com.kcalio.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            "com.google.mlkit:genai-prompt",
            "MlKitInitProvider",
            "checkStatus()",
            "firebaselogging.googleapis.com",
            "generativelanguage.googleapis.com",
            "x-goog-api-key",
            "api.openai.com/v1",
            "api.anthropic.com",
            "anthropic-version: 2023-06-01",
            "openrouter.ai/api/v1",
            "api.groq.com/openai/v1",
            "network_security_config.xml",
            "ByokEndpointNetworkInterceptor",
            "ai_provider_preset",
            "ai_provider_protocol",
            "ai_provider_base_url",
            "ai_allow_local_http",
            "ai_selected_model_id",
            "foss",
            "full",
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
            assertTrue("Token '$token' expected in PRIVACY_POLICY.md", markdown.contains(token))
            assertTrue(
                "Token '$token' missing from parsed PrivacyPolicy document",
                renderedCorpus.contains(token),
            )
        }
    }

    @Test
    fun appManifestFilePathsAndLogging_matchPrivacyPolicyGuarantees() {
        val manifest = resolveProjectFile("app/src/main/AndroidManifest.xml").readText()
        val filePaths = resolveProjectFile("app/src/main/res/xml/file_paths.xml").readText()
        val permissionsSection = LegalDocuments.privacyPolicy.sections.first {
            it.title.contains("permissions", ignoreCase = true)
        }
        val declaredPermissionsTable = permissionsSection.blocks
            .filterIsInstance<LegalBlock.Table>()
            .first()
        val documentedPermissions = declaredPermissionsTable.rows
            .map { row -> row[0].toPlainText().trim() }
            .toSet()

        // Declared permissions in app manifest must match Section 6's table exactly
        val usesPermRegex = Regex("""<uses-permission\s+android:name="([^"]+)"""")
        val manifestPermissions = usesPermRegex.findAll(manifest)
            .map { it.groupValues[1] }
            .toSet()
        assertEquals(
            "App AndroidManifest.xml permissions drifted from PRIVACY_POLICY.md Section 6",
            documentedPermissions,
            manifestPermissions,
        )
        assertTrue(
            "Expected android.permission.CAMERA in AndroidManifest.xml",
            "android.permission.CAMERA" in manifestPermissions,
        )
        assertTrue(
            "Expected optional android.hardware.camera feature in AndroidManifest.xml",
            Regex("""<uses-feature\s+android:name="android\.hardware\.camera"\s+android:required="false"\s*/>""")
                .containsMatchIn(manifest),
        )
        assertTrue(
            "Expected optional android.hardware.camera.autofocus feature in AndroidManifest.xml",
            Regex("""<uses-feature\s+android:name="android\.hardware\.camera\.autofocus"\s+android:required="false"\s*/>""")
                .containsMatchIn(manifest),
        )

        // Forbidden permissions documented in Section 6 must never appear in AndroidManifest.xml
        val neverRequestedPermissions = listOf(
            "READ_EXTERNAL_STORAGE",
            "WRITE_EXTERNAL_STORAGE",
            "READ_MEDIA_IMAGES",
            "MANAGE_EXTERNAL_STORAGE",
            "ACCESS_FINE_LOCATION",
            "ACCESS_COARSE_LOCATION",
            "RECORD_AUDIO",
            "READ_CONTACTS",
            "QUERY_ALL_PACKAGES",
            "USE_EXACT_ALARM",
            "FOREGROUND_SERVICE",
        )
        val sectionText = permissionsSection.blocks.joinToString("\n") { block ->
            if (block is LegalBlock.Paragraph) block.spans.toPlainText() else ""
        }
        neverRequestedPermissions.forEach { forbidden ->
            assertTrue(
                "Expected '$forbidden' in PRIVACY_POLICY.md Section 6 never-requested disclosure",
                sectionText.contains(forbidden),
            )
            assertFalse(
                "Forbidden permission '$forbidden' must not be declared in AndroidManifest.xml",
                manifest.contains("android.permission.$forbidden"),
            )
        }

        // FileProvider must only expose cache-path ai_images/ (never wildcard root)
        assertTrue(filePaths.contains("""path="ai_images/""""))
        assertFalse(filePaths.contains("""path="/""""))
        assertFalse(filePaths.contains("""path=".""""))

        // Zero android.util.Log calls across all main, foss, and full Kotlin sources (Section 7.1 guarantee)
        val sourceRoots = listOf(
            "app/src/main/java",
            "app/src/foss/java",
            "app/src/full/java",
        ).map { rel -> rel to resolveProjectDirectory(rel) }
        val logCallRegex = Regex("""(?m)^\s*import\s+android\.util\.Log\b|\bandroid\.util\.Log\.""")
        val offenders = sourceRoots.flatMap { (rel, root) ->
            root.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .filter { file -> logCallRegex.containsMatchIn(file.readText()) }
                .map { file -> "$rel/${file.relativeTo(root).invariantSeparatorsPath}" }
                .toList()
        }
        assertEquals(
            "Section 7.1 guarantees zero android.util.Log calls in app code, found in: $offenders",
            emptyList<String>(),
            offenders,
        )
    }

    private fun resolveProjectFile(relativeFromRoot: String): File = listOf(
        File(relativeFromRoot),
        File("..", relativeFromRoot),
    ).firstOrNull { it.isFile }
        ?: error("Could not locate project file '$relativeFromRoot'")

    private fun resolveProjectDirectory(relativeFromRoot: String): File = listOf(
        File(relativeFromRoot),
        File("..", relativeFromRoot),
    ).firstOrNull { it.isDirectory }
        ?: error("Could not locate project directory '$relativeFromRoot'")
}
