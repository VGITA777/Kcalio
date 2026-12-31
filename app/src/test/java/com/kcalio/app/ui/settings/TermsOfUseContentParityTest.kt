package com.kcalio.app.ui.settings

import com.kcalio.app.ui.settings.legal.LegalBlock
import com.kcalio.app.ui.settings.legal.LegalDocuments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TermsOfUseContentParityTest {

    @Test
    fun parsedTermsOfUse_preservesAllMetadataHeadingsSubsectionsUrlsAndDisclosures() {
        val markdown = resolveProjectFile("TERMS_OF_USE.md").readText(Charsets.UTF_8)
        val document = LegalDocuments.termsOfUse

        // 1. Metadata parity
        assertNotNull(document.metadata.effectiveDate)
        assertNotNull(document.metadata.lastUpdated)
        assertEquals("com.kcalio.app", document.metadata.packageName)
        assertEquals("GPLv3", document.metadata.licenseShortName)
        assertTrue(markdown.contains("**Effective Date:** ${document.metadata.effectiveDate}"))
        assertTrue(markdown.contains("**Last Updated:** ${document.metadata.lastUpdated}"))

        // 2. Hero preamble (At-a-glance key takeaways) present
        assertTrue(
            "Expected hero preamble blocks parsed from TERMS_OF_USE.md",
            document.heroPreambleBlocks.isNotEmpty(),
        )

        // 3. Exact section count, numbering, and heading parity with TERMS_OF_USE.md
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
        assertTrue("Expected external HTTPS links in TERMS_OF_USE.md", markdownUrls.isNotEmpty())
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

        // 6. Key health disclaimer, liability, open-source, and technical disclosures preserved
        val renderedCorpus = document.toPlainTextCorpus()
        val requiredTokens = listOf(
            "not a medical device",
            "Mifflin-St Jeor",
            "7,700 kcal/kg",
            "1,200 kcal/day",
            "1,500 kcal/day",
            "1.0 kg/week",
            "catalog.db",
            "USDA FoodData Central",
            "Open Food Facts",
            "world.openfoodfacts.org",
            "ODbL 1.0",
            "crowd-sourced",
            "Nutrition Label OCR",
            "ONNX Runtime",
            "ch_PP-OCRv5_det_mobile.onnx",
            "latin_PP-OCRv5_rec_mobile.onnx",
            "mandatory user review",
            "com.google.mlkit:genai-prompt",
            "Review & Confirm",
            "entirely at your own risk",
            "personal injury",
            "adverse health effect",
            "allergic reaction",
            "AS IS",
            "AS AVAILABLE",
            "GNU General Public License v3.0",
            "GPLv3",
            "generativelanguage.googleapis.com",
            "api.openai.com/v1",
            "api.anthropic.com",
            "openrouter.ai/api/v1",
            "api.groq.com/openai/v1",
            "Ollama (Local)",
            "keysByProvider",
            "encrypted_api_key.pb",
            "network_security_config.xml",
            "foss",
            "full",
            "user.db",
            "kcalio_preferences",
            "android:allowBackup=\"false\"",
            ".sqlite",
            ".json",
            ".csv",
            "TERMS_OF_USE.md",
        )

        requiredTokens.forEach { token ->
            assertTrue("Token '$token' expected in TERMS_OF_USE.md", markdown.contains(token))
            assertTrue(
                "Token '$token' missing from parsed TermsOfUse document",
                renderedCorpus.contains(token),
            )
        }
    }

    @Test
    fun repositoryFacts_matchTermsOfUseDisclosures() {
        val licenseText = resolveProjectFile("LICENSE").readText()
        assertTrue(licenseText.contains("GNU GENERAL PUBLIC LICENSE"))
        assertTrue(licenseText.contains("Version 3"))

        val manifest = resolveProjectFile("app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("""android:allowBackup="false""""))

        val goalUseCase = resolveProjectFile(
            "app/src/main/java/com/kcalio/app/domain/usecase/CalculateGoalPlanUseCase.kt",
        ).readText()
        assertTrue(goalUseCase.contains("7700.0"))
        assertTrue(goalUseCase.contains("1200"))
        assertTrue(goalUseCase.contains("1500"))
        assertTrue(goalUseCase.contains("MAX_SAFE_WEEKLY_LOSS_KG = 1.0"))
    }

    private fun resolveProjectFile(relativeFromRoot: String): File = listOf(
        File(relativeFromRoot),
        File("..", relativeFromRoot),
    ).firstOrNull { it.isFile }
        ?: error("Could not locate project file '$relativeFromRoot'")
}
