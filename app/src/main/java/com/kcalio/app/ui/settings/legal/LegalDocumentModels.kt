package com.kcalio.app.ui.settings.legal

/**
 * AST representation of a parsed legal Markdown document (`PRIVACY_POLICY.md`,
 * `TERMS_OF_USE.md`, etc.).
 *
 * Collection-bearing document/section/block models intentionally omit `@Immutable` so Compose's
 * Strong Skipping Mode compares singleton AST instances via O(1) reference equality (`===`)
 * instead of recursive O(N) structural `.equals()` traversal inside lazy layouts.
 */
data class LegalDocument(
    val title: String,
    val metadata: LegalDocumentMetadata,
    val heroPreambleBlocks: List<LegalBlock>,
    val sections: List<LegalSection>,
    val allExternalUrls: Set<String>,
) {
    /**
     * Collects the complete plain-text representation of metadata, preamble, and every section
     * (used for tests and search/verification helpers).
     */
    fun toPlainTextCorpus(): String = buildString {
        appendLine(title)
        metadata.effectiveDate?.let(::appendLine)
        metadata.lastUpdated?.let(::appendLine)
        metadata.appName?.let(::appendLine)
        metadata.packageName?.let(::appendLine)
        metadata.licenseShortName?.let(::appendLine)
        metadata.extraFields.forEach { field ->
            appendLine("${field.label}: ${field.value}")
        }
        heroPreambleBlocks.forEach { appendBlockText(it) }
        sections.forEach { section ->
            appendLine("${section.numberLabel} ${section.title}")
            section.blocks.forEach { appendBlockText(it) }
        }
    }

    private fun StringBuilder.appendBlockText(block: LegalBlock) {
        when (block) {
            is LegalBlock.SubsectionHeading -> {
                if (block.code != null) append("${block.code} ")
                appendLine(block.title.toPlainText())
            }

            is LegalBlock.Paragraph -> {
                appendLine(block.spans.toPlainText())
            }

            is LegalBlock.Callout -> {
                block.blocks.forEach { appendBlockText(it) }
            }

            is LegalBlock.BulletList -> {
                block.items.forEach { item ->
                    item.leadTitle?.let(::appendLine)
                    if (item.bodySpans.isNotEmpty()) {
                        appendLine(item.bodySpans.toPlainText())
                    }
                    item.subBullets.forEach { sub ->
                        appendLine(sub.toPlainText())
                    }
                    item.trailingParagraphs.forEach { para ->
                        appendLine(para.toPlainText())
                    }
                }
            }

            is LegalBlock.LinkList -> {
                block.items.forEach { link ->
                    appendLine(link.title)
                    link.supportingLabel?.let(::appendLine)
                    appendLine(link.url)
                }
            }

            is LegalBlock.Table -> {
                appendLine(block.headers.joinToString(" | "))
                block.rows.forEach { row ->
                    appendLine(row.joinToString(" | ") { cell -> cell.toPlainText() })
                }
            }
        }
    }
}

data class LegalDocumentMetadata(
    val effectiveDate: String?,
    val lastUpdated: String?,
    val lastUpdatedShort: String?,
    val appName: String?,
    val packageName: String?,
    val licenseShortName: String?,
    val extraFields: List<LegalMetadataField> = emptyList(),
)

data class LegalMetadataField(
    val label: String,
    val value: String,
)

data class LegalSection(
    val id: String,
    val number: Int,
    val numberLabel: String,
    val title: String,
    val blocks: List<LegalBlock>,
    val extractedLinks: List<LegalExternalLink>,
)

sealed interface LegalBlock {
    data class SubsectionHeading(
        val code: String?,
        val title: List<LegalInlineSpan>,
    ) : LegalBlock

    data class Paragraph(
        val spans: List<LegalInlineSpan>,
    ) : LegalBlock

    data class Callout(
        val blocks: List<LegalBlock>,
    ) : LegalBlock

    data class BulletList(
        val items: List<LegalListItem>,
        val ordered: Boolean,
    ) : LegalBlock

    data class LinkList(
        val items: List<LegalExternalLink>,
    ) : LegalBlock

    data class Table(
        val headers: List<String>,
        val rows: List<List<List<LegalInlineSpan>>>,
    ) : LegalBlock
}

data class LegalListItem(
    val leadTitle: String?,
    val bodySpans: List<LegalInlineSpan>,
    val subBullets: List<List<LegalInlineSpan>> = emptyList(),
    val trailingParagraphs: List<List<LegalInlineSpan>> = emptyList(),
)

sealed interface LegalInlineSpan {
    data class Text(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
    ) : LegalInlineSpan

    data class Code(
        val code: String,
    ) : LegalInlineSpan

    data class Link(
        val label: String,
        val url: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
    ) : LegalInlineSpan
}

data class LegalExternalLink(
    val title: String,
    val url: String,
    val displayHost: String,
    val supportingLabel: String? = null,
)

fun List<LegalInlineSpan>.toPlainText(): String = buildString {
    for (span in this@toPlainText) {
        when (span) {
            is LegalInlineSpan.Text -> append(span.text)
            is LegalInlineSpan.Code -> append(span.code)
            is LegalInlineSpan.Link -> append(span.label)
        }
    }
}
