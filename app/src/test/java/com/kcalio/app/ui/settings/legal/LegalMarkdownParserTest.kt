package com.kcalio.app.ui.settings.legal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LegalMarkdownParserTest {

    @Test
    fun generatedSources_matchRootMarkdownFilesByteForByteAfterLfNormalization() {
        val rootPrivacy = resolveProjectFile("PRIVACY_POLICY.md")
            .readText(Charsets.UTF_8)
            .replace("\r\n", "\n")
            .replace("\r", "\n")
        val rootTerms = resolveProjectFile("TERMS_OF_USE.md")
            .readText(Charsets.UTF_8)
            .replace("\r\n", "\n")
            .replace("\r", "\n")

        assertEquals(rootPrivacy, LegalMarkdownSources.PRIVACY_POLICY_MARKDOWN)
        assertEquals(rootTerms, LegalMarkdownSources.TERMS_OF_USE_MARKDOWN)
    }

    @Test
    fun parse_extractsMetadataPreambleDynamicSectionsTablesListsCalloutsAndInlineSpans() {
        val sample = """
            # Sample Legal Doc

            **Effective Date:** January 15, 2027  
            **Last Updated:** February 2, 2027  
            **Application:** Kcalio (`com.kcalio.app`)  
            **Software License:** [GNU General Public License v3.0 (GPLv3)](https://example.com/license)  
            **Jurisdiction:** Worldwide

            ---

            Quick intro paragraph with **bold**, *italic*, and `token`.

            - **First Pillar:** Short summary one.
            - **Second Pillar:** Short summary two.

            ---

            ## 1. First Section

            > **Important notice:** Always review `output.json` before saving.

            1. Step one with [Docs](https://example.com/docs).
            2. Step two ignores unsafe [Bad](http://insecure.example.com).

            ## Unnumbered Custom Section

            ### 2.1 Nested Details

            - **Diagnostics:** Summary line
              - Sub-item `one`
              - Sub-item *two*

              **Assurance:** Never uploaded.
            - **Endpoint:** Sends requests to:  
              `https://api.example.com/v1`

            | Column A | Column B |
            | :--- | :--- |
            | `PERM_A` | Used for **sync** |

            - **GitHub Repo:** [https://github.com/example/repo](https://github.com/example/repo)
            - Support (**Community**): [https://github.com/example/repo/issues](https://github.com/example/repo/issues)
        """.trimIndent()

        val doc = LegalMarkdownParser.parse(sample)

        // Metadata
        assertEquals("Sample Legal Doc", doc.title)
        assertEquals("January 15, 2027", doc.metadata.effectiveDate)
        assertEquals("February 2, 2027", doc.metadata.lastUpdated)
        assertEquals("Feb 2, 2027", doc.metadata.lastUpdatedShort)
        assertEquals("Kcalio", doc.metadata.appName)
        assertEquals("com.kcalio.app", doc.metadata.packageName)
        assertEquals("GPLv3", doc.metadata.licenseShortName)
        assertEquals(1, doc.metadata.extraFields.size)
        assertEquals("Jurisdiction", doc.metadata.extraFields[0].label)
        assertEquals("Worldwide", doc.metadata.extraFields[0].value)

        // Hero preamble
        assertEquals(2, doc.heroPreambleBlocks.size)
        assertTrue(doc.heroPreambleBlocks[0] is LegalBlock.Paragraph)
        val preambleList = doc.heroPreambleBlocks[1] as LegalBlock.BulletList
        assertEquals(2, preambleList.items.size)
        assertEquals("First Pillar", preambleList.items[0].leadTitle)

        // Dynamic sections (including unnumbered H2)
        assertEquals(2, doc.sections.size)
        assertEquals("01", doc.sections[0].numberLabel)
        assertEquals("First Section", doc.sections[0].title)
        assertEquals("02", doc.sections[1].numberLabel)
        assertEquals("Unnumbered Custom Section", doc.sections[1].title)

        // Section 1: Callout + Ordered list + HTTPS-only link filtering
        val s1Blocks = doc.sections[0].blocks
        assertTrue(s1Blocks[0] is LegalBlock.Callout)
        val orderedList = s1Blocks[1] as LegalBlock.BulletList
        assertTrue(orderedList.ordered)
        assertEquals(2, orderedList.items.size)
        assertEquals(listOf("https://example.com/docs"), doc.sections[0].extractedLinks.map { it.url })
        assertFalse(doc.allExternalUrls.any { it.startsWith("http://") })

        // Section 2: Subsection, nested bullets + trailing paragraph, hard-break endpoint, table, link list
        val s2Blocks = doc.sections[1].blocks
        val subHeading = s2Blocks[0] as LegalBlock.SubsectionHeading
        assertEquals("2.1", subHeading.code)
        assertEquals("Nested Details", subHeading.title.toPlainText())

        val detailList = s2Blocks[1] as LegalBlock.BulletList
        assertEquals("Diagnostics", detailList.items[0].leadTitle)
        assertEquals(2, detailList.items[0].subBullets.size)
        assertEquals(1, detailList.items[0].trailingParagraphs.size)
        assertEquals("Assurance: Never uploaded.", detailList.items[0].trailingParagraphs[0].toPlainText())

        assertEquals("Endpoint", detailList.items[1].leadTitle)
        assertEquals(1, detailList.items[1].trailingParagraphs.size)
        assertEquals(
            LegalInlineSpan.Code("https://api.example.com/v1"),
            detailList.items[1].trailingParagraphs[0].single(),
        )

        val table = s2Blocks[2] as LegalBlock.Table
        assertEquals(listOf("Column A", "Column B"), table.headers)
        assertEquals(1, table.rows.size)
        assertEquals(LegalInlineSpan.Code("PERM_A"), table.rows[0][0].single())

        val linkList = s2Blocks[3] as LegalBlock.LinkList
        assertEquals(2, linkList.items.size)
        assertEquals("GitHub Repo", linkList.items[0].title)
        assertNull(linkList.items[0].supportingLabel)
        assertEquals("Support", linkList.items[1].title)
        assertEquals("Community", linkList.items[1].supportingLabel)
        // Pure link list URLs should not be duplicated into supplemental extractedLinks
        assertTrue(doc.sections[1].extractedLinks.isEmpty())
    }

    private fun resolveProjectFile(relativeFromRoot: String): File = listOf(
        File(relativeFromRoot),
        File("..", relativeFromRoot),
    ).firstOrNull { it.isFile }
        ?: error("Could not locate project file '$relativeFromRoot'")
}
