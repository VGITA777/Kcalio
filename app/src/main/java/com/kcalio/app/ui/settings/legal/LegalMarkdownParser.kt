package com.kcalio.app.ui.settings.legal

/**
 * Zero-dependency Markdown parser that converts Kcalio's root legal `.md` files into an immutable
 * [LegalDocument] AST.
 *
 * Supported CommonMark / GFM constructs:
 * - `#` H1 document title
 * - Top-of-file `**Key:** Value` metadata rows (`Effective Date`, `Last Updated`, `Application`,
 *   `Software License`, etc.)
 * - Optional preamble content between metadata and the first `##` section (rendered in Hero card)
 * - `## N. Heading` (and unnumbered `## Heading`) top-level sections
 * - `### N.M Heading` (and unnumbered `### Heading`) subsections
 * - Paragraphs, GFM tables, blockquotes (`>`), unordered lists (`-`, `*`), ordered lists (`1.`),
 *   nested sub-bullets, indented continuation paragraphs, and pure link lists
 * - Inline `**bold**`, `*italic*`, `` `code` ``, and `[label](https://...)` HTTPS links
 */
object LegalMarkdownParser {
    private val h1Regex = Regex("""^#\s+(.+?)\s*$""")
    private val h2Regex = Regex("""^##\s+(?:(\d+)\.\s+)?(.+?)\s*$""")
    private val h3Regex = Regex("""^###\s+(?:(\d+(?:\.\d+)+)\s+)?(.+?)\s*$""")
    private val horizontalRuleRegex = Regex("""^-{3,}\s*$""")
    private val metadataRowRegex = Regex("""^\*\*([^*]+?):\*\*\s*(.+?)\s*$""")
    private val unorderedItemRegex = Regex("""^[-*]\s+(.*)$""")
    private val orderedItemRegex = Regex("""^\d+\.\s+(.*)$""")
    private val nestedBulletRegex = Regex("""^\s{2,}[-*]\s+(.*)$""")
    private val indentedLineRegex = Regex("""^\s{2,}(\S.*)$""")
    private val tableSeparatorRegex = Regex("""^\|?(?:\s*:?-{3,}:?\s*\|)+\s*:?-{3,}:?\s*\|?$""")
    private val boldLeadColonInsideRegex = Regex("""^\*\*([^*]+?):\*\*\s*(.*)$""")
    private val boldLeadColonOutsideRegex = Regex("""^\*\*([^*]+?)\*\*:\s*(.*)$""")
    private val markdownLinkRegex = Regex("""\[([^\]]+)]\((https://[^)\s]+)\)""")
    private val pureLinkLineRegex = Regex("""^(.+?)\s+\[([^\]]+)]\((https://[^)\s]+)\)\s*$""")
    private val standaloneLinkLineRegex = Regex("""^\[([^\]]+)]\((https://[^)\s]+)\)\s*$""")
    private val trailingParenRegex = Regex("""^(.+?)\s*\(([^()]+)\)\s*$""")
    private val backtickTokenRegex = Regex("""`([^`]+)`""")
    private val applicationPackageParenRegex = Regex("""\(`[^`]+`\)""")
    private val nonAlphanumericRegex = Regex("""[^a-z0-9]+""")

    private val monthAbbreviations = mapOf(
        "January" to "Jan",
        "February" to "Feb",
        "March" to "Mar",
        "April" to "Apr",
        "May" to "May",
        "June" to "Jun",
        "July" to "Jul",
        "August" to "Aug",
        "September" to "Sep",
        "October" to "Oct",
        "November" to "Nov",
        "December" to "Dec",
    )

    fun parse(markdown: String): LegalDocument {
        val normalized = if (markdown.indexOf('\r') == -1) {
            markdown
        } else {
            markdown.replace("\r\n", "\n").replace("\r", "\n")
        }
        val lines = normalized.lines()

        var title = ""
        var index = 0
        while (index < lines.size) {
            val trimmed = lines[index].trim()
            if (trimmed.isEmpty()) {
                index++
                continue
            }
            val h1Match = h1Regex.matchEntire(trimmed)
            if (h1Match != null) {
                title = parseInlineSpans(h1Match.groupValues[1]).toPlainText().trim()
                index++
            }
            break
        }

        // Parse top metadata block until the first `---` or `##` heading.
        val allUrls = linkedSetOf<String>()
        var effectiveDate: String? = null
        var lastUpdated: String? = null
        var appName: String? = null
        var packageName: String? = null
        var licenseShortName: String? = null
        val extraFields = mutableListOf<LegalMetadataField>()

        while (index < lines.size) {
            val trimmed = lines[index].trim()
            if (h2Regex.matches(trimmed)) {
                break
            }
            if (horizontalRuleRegex.matches(trimmed)) {
                index++
                break
            }
            if (trimmed.isEmpty()) {
                index++
                continue
            }
            val metaMatch = metadataRowRegex.matchEntire(trimmed)
            if (metaMatch != null) {
                val rawKey = metaMatch.groupValues[1].trim()
                val rawValue = metaMatch.groupValues[2].trim()
                collectHttpsUrls(rawValue, allUrls)
                val plainValue = parseInlineSpans(rawValue).toPlainText().trim()
                when (rawKey.lowercase()) {
                    "effective date" -> effectiveDate = plainValue
                    "last updated" -> lastUpdated = plainValue
                    "application" -> {
                        val pkgMatch = backtickTokenRegex.find(rawValue)
                        packageName = pkgMatch?.groupValues?.get(1)?.trim()
                        appName = rawValue
                            .replace(applicationPackageParenRegex, "")
                            .trim()
                            .ifEmpty { plainValue }
                    }

                    "source repository" -> {
                        // Already represented via top-bar/sidebar online links and collected in allUrls.
                    }

                    "software license" -> {
                        val parenMatch = trailingParenRegex.matchEntire(plainValue)
                        licenseShortName = parenMatch?.groupValues?.get(2)?.trim() ?: plainValue
                    }

                    else -> extraFields.add(LegalMetadataField(label = rawKey, value = plainValue))
                }
                index++
            } else {
                // Non-metadata content starts preamble directly.
                break
            }
        }

        // Collect optional preamble lines between metadata `---` and first `##` section.
        val preambleLines = mutableListOf<String>()
        while (index < lines.size && !h2Regex.matches(lines[index].trim())) {
            preambleLines.add(lines[index])
            index++
        }
        val heroPreambleBlocks = parseBlocks(preambleLines)
        collectBlockUrls(heroPreambleBlocks, allUrls)

        // Split remaining lines into top-level `##` sections.
        val rawSections = mutableListOf<Triple<Int?, String, MutableList<String>>>()
        while (index < lines.size) {
            val line = lines[index]
            val h2Match = h2Regex.matchEntire(line.trim())
            if (h2Match != null) {
                val explicitNum = h2Match.groupValues[1].toIntOrNull()
                val sectionTitle = parseInlineSpans(h2Match.groupValues[2]).toPlainText().trim()
                rawSections.add(Triple(explicitNum, sectionTitle, mutableListOf()))
            } else if (rawSections.isNotEmpty()) {
                rawSections.last().third.add(line)
            }
            index++
        }

        val sections = rawSections.mapIndexed { idx, (explicitNum, sectionTitle, bodyLines) ->
            val number = explicitNum ?: (idx + 1)
            val numberLabel = number.toString().padStart(2, '0')
            val blocks = parseBlocks(bodyLines)
            collectBlockUrls(blocks, allUrls)
            val extractedLinks = extractSupplementalSectionLinks(blocks)
            LegalSection(
                id = "$numberLabel-${slugify(sectionTitle)}",
                number = number,
                numberLabel = numberLabel,
                title = sectionTitle,
                blocks = blocks,
                extractedLinks = extractedLinks,
            )
        }

        return LegalDocument(
            title = title,
            metadata = LegalDocumentMetadata(
                effectiveDate = effectiveDate,
                lastUpdated = lastUpdated,
                lastUpdatedShort = lastUpdated?.let(::abbreviateDateMonth),
                appName = appName,
                packageName = packageName,
                licenseShortName = licenseShortName,
                extraFields = extraFields,
            ),
            heroPreambleBlocks = heroPreambleBlocks,
            sections = sections,
            allExternalUrls = allUrls,
        )
    }

    internal fun parseBlocks(lines: List<String>): List<LegalBlock> {
        val blocks = mutableListOf<LegalBlock>()
        var i = 0
        while (i < lines.size) {
            val rawLine = lines[i]
            val trimmed = rawLine.trim()

            if (trimmed.isEmpty() || horizontalRuleRegex.matches(trimmed)) {
                i++
                continue
            }

            // 1. Subsection heading (`### ...`)
            val firstChar = trimmed[0]
            if (firstChar == '#') {
                val h3Match = h3Regex.matchEntire(trimmed)
                if (h3Match != null) {
                    val code = h3Match.groupValues[1].takeIf { it.isNotBlank() }
                    val headingTitle = parseInlineSpans(h3Match.groupValues[2].trim())
                    blocks.add(LegalBlock.SubsectionHeading(code = code, title = headingTitle))
                    i++
                    continue
                }
            }

            // 2. Blockquote (`> ...`)
            if (firstChar == '>') {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    val stripped = lines[i].trim().removePrefix(">").removePrefix(" ")
                    quoteLines.add(stripped)
                    i++
                }
                val innerBlocks = parseBlocks(quoteLines)
                if (innerBlocks.isNotEmpty()) {
                    blocks.add(LegalBlock.Callout(blocks = innerBlocks))
                }
                continue
            }

            // 3. GFM Table (`| ... |` followed by separator row `| :--- | ... |`)
            if ((firstChar == '|' || trimmed.indexOf('|') != -1) && isTableStart(lines, i)) {
                val headers = splitTableCells(lines[i]).map { cell ->
                    parseInlineSpans(cell).toPlainText().trim()
                }
                i += 2 // Skip header + separator row
                val rows = mutableListOf<List<List<LegalInlineSpan>>>()
                while (i < lines.size) {
                    val rowTrimmed = lines[i].trim()
                    if (rowTrimmed.isEmpty() || rowTrimmed.indexOf('|') == -1) break
                    val rawCells = splitTableCells(lines[i])
                    if (rawCells.isEmpty()) break
                    val paddedCells = List(headers.size) { colIdx ->
                        parseInlineSpans(rawCells.getOrElse(colIdx) { "" }.trim())
                    }
                    rows.add(paddedCells)
                    i++
                }
                blocks.add(LegalBlock.Table(headers = headers, rows = rows))
                continue
            }

            // 4. Unordered or Ordered List
            val rawFirst = rawLine[0]
            val isUnordered = (rawFirst == '-' || rawFirst == '*') && unorderedItemRegex.matches(rawLine)
            val isOrdered = rawFirst in '0'..'9' && orderedItemRegex.matches(rawLine)
            if (isUnordered || isOrdered) {
                val (listBlock, nextIndex) = parseList(lines, i, ordered = isOrdered)
                blocks.add(listBlock)
                i = nextIndex
                continue
            }

            // 5. Paragraph (stops at blank lines, rules, headings, blockquotes, tables, or lists)
            val paraBuilder = StringBuilder()
            while (i < lines.size) {
                val currRaw = lines[i]
                val currTrimmed = currRaw.trim()
                if (currTrimmed.isEmpty()) break
                val cFirst = currTrimmed[0]
                val currRawFirst = currRaw[0]
                val isBlockBreak = (cFirst == '-' && horizontalRuleRegex.matches(currTrimmed)) ||
                    (cFirst == '#' && h3Regex.matches(currTrimmed)) ||
                    cFirst == '>' ||
                    ((cFirst == '|' || currTrimmed.indexOf('|') != -1) && isTableStart(lines, i)) ||
                    ((currRawFirst == '-' || currRawFirst == '*') && unorderedItemRegex.matches(currRaw)) ||
                    (currRawFirst in '0'..'9' && orderedItemRegex.matches(currRaw))
                if (isBlockBreak) {
                    break
                }
                if (paraBuilder.isNotEmpty()) paraBuilder.append(' ')
                paraBuilder.append(currTrimmed)
                i++
            }
            if (paraBuilder.isNotEmpty()) {
                blocks.add(LegalBlock.Paragraph(spans = parseInlineSpans(paraBuilder.toString())))
            }
        }
        return blocks
    }

    private fun parseList(
        lines: List<String>,
        startIndex: Int,
        ordered: Boolean,
    ): Pair<LegalBlock, Int> {
        val itemRegex = if (ordered) orderedItemRegex else unorderedItemRegex
        val rawItems = mutableListOf<RawListItem>()
        var i = startIndex

        while (i < lines.size) {
            val rawLine = lines[i]
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                // Continue list only if next non-blank line starts another item of the same list kind.
                val nextNonBlank = findNextNonBlank(lines, i + 1)
                if (nextNonBlank != null &&
                    !lines[nextNonBlank].startsWith(" ") &&
                    itemRegex.matches(lines[nextNonBlank])
                ) {
                    i = nextNonBlank
                    continue
                }
                break
            }
            if (rawLine.startsWith(" ")) break
            val itemMatch = itemRegex.matchEntire(rawLine) ?: break

            val firstLineRaw = itemMatch.groupValues[1]
            val firstLineHadHardBreak = firstLineRaw.endsWith("  ")
            val primaryText = StringBuilder(firstLineRaw.trim())
            val subBullets = mutableListOf<List<LegalInlineSpan>>()
            val trailingParagraphs = mutableListOf<List<LegalInlineSpan>>()
            var sawBlankLineInsideItem = false
            var pendingHardBreak = firstLineHadHardBreak
            i++

            while (i < lines.size) {
                val subRaw = lines[i]
                val subTrimmed = subRaw.trim()
                if (subTrimmed.isEmpty()) {
                    val nextNonBlank = findNextNonBlank(lines, i + 1)
                    if (nextNonBlank != null && indentedLineRegex.matches(lines[nextNonBlank])) {
                        sawBlankLineInsideItem = true
                        i = nextNonBlank
                        continue
                    }
                    break
                }

                val nestedMatch = nestedBulletRegex.matchEntire(subRaw)
                if (nestedMatch != null) {
                    subBullets.add(parseInlineSpans(nestedMatch.groupValues[1].trim()))
                    pendingHardBreak = false
                    i++
                    continue
                }

                val indentMatch = indentedLineRegex.matchEntire(subRaw)
                if (indentMatch != null) {
                    val indentText = indentMatch.groupValues[1].trim()
                    if (sawBlankLineInsideItem || subBullets.isNotEmpty() || pendingHardBreak) {
                        val paraLines = mutableListOf(indentText)
                        i++
                        while (i < lines.size) {
                            val nextRaw = lines[i]
                            if (nextRaw.trim().isEmpty() || nestedBulletRegex.matches(nextRaw)) break
                            val nextIndent = indentedLineRegex.matchEntire(nextRaw) ?: break
                            paraLines.add(nextIndent.groupValues[1].trim())
                            i++
                        }
                        trailingParagraphs.add(parseInlineSpans(paraLines.joinToString(" ")))
                        sawBlankLineInsideItem = false
                        pendingHardBreak = false
                    } else {
                        if (primaryText.isNotEmpty()) primaryText.append(' ')
                        primaryText.append(indentText)
                        pendingHardBreak = subRaw.endsWith("  ")
                        i++
                    }
                    continue
                }

                break
            }

            rawItems.add(
                RawListItem(
                    rawPrimaryText = primaryText.toString(),
                    subBullets = subBullets,
                    trailingParagraphs = trailingParagraphs,
                ),
            )
        }

        // Convert pure link lists into LegalBlock.LinkList for native external-link cards.
        if (!ordered && rawItems.isNotEmpty()) {
            val pureLinks = rawItems.map { item ->
                if (item.subBullets.isNotEmpty() || item.trailingParagraphs.isNotEmpty()) {
                    null
                } else {
                    tryParsePureLinkItem(item.rawPrimaryText)
                }
            }
            if (pureLinks.all { it != null }) {
                return LegalBlock.LinkList(items = pureLinks.filterNotNull()) to i
            }
        }

        val items = rawItems.map { raw ->
            val leadMatch = boldLeadColonInsideRegex.matchEntire(raw.rawPrimaryText)
                ?: boldLeadColonOutsideRegex.matchEntire(raw.rawPrimaryText)
            if (leadMatch != null) {
                val leadTitle = parseInlineSpans(leadMatch.groupValues[1]).toPlainText().trim()
                val bodyRaw = leadMatch.groupValues[2].trim()
                LegalListItem(
                    leadTitle = leadTitle,
                    bodySpans = if (bodyRaw.isEmpty()) emptyList() else parseInlineSpans(bodyRaw),
                    subBullets = raw.subBullets,
                    trailingParagraphs = raw.trailingParagraphs,
                )
            } else {
                LegalListItem(
                    leadTitle = null,
                    bodySpans = parseInlineSpans(raw.rawPrimaryText),
                    subBullets = raw.subBullets,
                    trailingParagraphs = raw.trailingParagraphs,
                )
            }
        }
        return LegalBlock.BulletList(items = items, ordered = ordered) to i
    }

    private fun tryParsePureLinkItem(rawText: String): LegalExternalLink? {
        val standaloneMatch = standaloneLinkLineRegex.matchEntire(rawText)
        if (standaloneMatch != null) {
            val label = parseInlineSpans(standaloneMatch.groupValues[1]).toPlainText().trim()
            val url = standaloneMatch.groupValues[2].trim()
            val displayHost = extractDisplayHost(url)
            val title = if (label == url) displayHost else label
            return LegalExternalLink(title = title, url = url, displayHost = displayHost)
        }

        val labeledMatch = pureLinkLineRegex.matchEntire(rawText) ?: return null
        val prefixRaw = labeledMatch.groupValues[1].trim()
        val url = labeledMatch.groupValues[3].trim()
        val displayHost = extractDisplayHost(url)

        val plainWithColon = parseInlineSpans(prefixRaw).toPlainText().trim()
        if (!plainWithColon.endsWith(":")) return null
        val plainPrefix = plainWithColon.removeSuffix(":").trim()
        val parenMatch = trailingParenRegex.matchEntire(plainPrefix)
        val title: String
        val supportingLabel: String?
        if (parenMatch != null) {
            title = parenMatch.groupValues[1].trim()
            supportingLabel = parenMatch.groupValues[2].trim().takeIf { it.isNotEmpty() }
        } else {
            title = plainPrefix
            supportingLabel = null
        }

        return LegalExternalLink(
            title = title.ifEmpty { displayHost },
            url = url,
            displayHost = displayHost,
            supportingLabel = supportingLabel,
        )
    }

    internal fun parseInlineSpans(
        text: String,
        bold: Boolean = false,
        italic: Boolean = false,
    ): List<LegalInlineSpan> {
        if (text.isEmpty()) return emptyList()
        val result = mutableListOf<LegalInlineSpan>()
        val textBuffer = StringBuilder()

        fun flushText() {
            if (textBuffer.isNotEmpty()) {
                val content = textBuffer.toString()
                textBuffer.clear()
                val last = result.lastOrNull()
                if (last is LegalInlineSpan.Text && last.bold == bold && last.italic == italic) {
                    result[result.lastIndex] = last.copy(text = last.text + content)
                } else {
                    result.add(LegalInlineSpan.Text(text = content, bold = bold, italic = italic))
                }
            }
        }

        var i = 0
        while (i < text.length) {
            val ch = text[i]

            // Escaped punctuation (e.g. `\*`, `\[`, `\|`)
            if (ch == '\\' && i + 1 < text.length && text[i + 1] in "\\*`_[]()|") {
                textBuffer.append(text[i + 1])
                i += 2
                continue
            }

            // Inline code: `...`
            if (ch == '`') {
                val close = text.indexOf('`', i + 1)
                if (close > i + 1) {
                    flushText()
                    result.add(LegalInlineSpan.Code(code = text.substring(i + 1, close)))
                    i = close + 1
                    continue
                }
            }

            // Inline link: [label](https://...)
            if (ch == '[') {
                val closeBracket = findMatchingBracket(text, i)
                if (closeBracket != -1 && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val rawLabel = text.substring(i + 1, closeBracket)
                        val rawUrl = text.substring(closeBracket + 2, closeParen).trim()
                        if (rawUrl.startsWith("https://")) {
                            flushText()
                            val cleanLabel = parseInlineSpans(rawLabel, bold = bold, italic = italic)
                                .toPlainText()
                                .trim()
                            result.add(
                                LegalInlineSpan.Link(
                                    label = cleanLabel.ifEmpty { extractDisplayHost(rawUrl) },
                                    url = rawUrl,
                                    bold = bold,
                                    italic = italic,
                                ),
                            )
                            i = closeParen + 1
                            continue
                        }
                    }
                }
            }

            // Bold: **...**
            if (ch == '*' && i + 1 < text.length && text[i + 1] == '*') {
                val close = text.indexOf("**", i + 2)
                if (close > i + 2) {
                    flushText()
                    result.addAll(
                        parseInlineSpans(
                            text = text.substring(i + 2, close),
                            bold = true,
                            italic = italic,
                        ),
                    )
                    i = close + 2
                    continue
                }
            }

            // Italic: *...* (single asterisk not followed by space)
            if (ch == '*' &&
                (i + 1 < text.length && text[i + 1] != '*' && !text[i + 1].isWhitespace())
            ) {
                val close = findClosingSingleAsterisk(text, i + 1)
                if (close > i + 1) {
                    flushText()
                    result.addAll(
                        parseInlineSpans(
                            text = text.substring(i + 1, close),
                            bold = bold,
                            italic = true,
                        ),
                    )
                    i = close + 1
                    continue
                }
            }

            textBuffer.append(ch)
            i++
        }

        flushText()
        return result
    }

    internal fun extractDisplayHost(url: String): String = url
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")
        .removeSuffix("/")

    internal fun abbreviateDateMonth(fullDate: String): String {
        val firstWord = fullDate.substringBefore(' ')
        val shortMonth = monthAbbreviations[firstWord] ?: return fullDate
        return fullDate.replaceFirst(firstWord, shortMonth)
    }

    private fun findMatchingBracket(text: String, openIndex: Int): Int {
        var depth = 0
        var i = openIndex
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i++
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun findClosingSingleAsterisk(text: String, searchFrom: Int): Int {
        var i = searchFrom
        while (i < text.length) {
            if (text[i] == '\\') {
                i += 2
                continue
            }
            if (text[i] == '`') {
                val codeClose = text.indexOf('`', i + 1)
                i = if (codeClose > i) codeClose + 1 else i + 1
                continue
            }
            if (text[i] == '*') {
                val isDouble = (i + 1 < text.length && text[i + 1] == '*')
                if (isDouble) {
                    val doubleClose = text.indexOf("**", i + 2)
                    i = if (doubleClose > i) doubleClose + 2 else i + 2
                    continue
                }
                if (i > searchFrom && !text[i - 1].isWhitespace()) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun isTableStart(lines: List<String>, index: Int): Boolean {
        if (index + 1 >= lines.size) return false
        val header = lines[index].trim()
        val separator = lines[index + 1].trim()
        return header.contains("|") && tableSeparatorRegex.matches(separator)
    }

    private fun splitTableCells(line: String): List<String> {
        val trimmed = line.trim().removePrefix("|").removeSuffix("|")
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        var inBackticks = false
        var i = 0
        while (i < trimmed.length) {
            val ch = trimmed[i]
            if (ch == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|') {
                current.append('|')
                i += 2
                continue
            }
            if (ch == '`') {
                inBackticks = !inBackticks
                current.append(ch)
                i++
                continue
            }
            if (ch == '|' && !inBackticks) {
                cells.add(current.toString().trim())
                current.clear()
                i++
                continue
            }
            current.append(ch)
            i++
        }
        cells.add(current.toString().trim())
        return cells
    }

    private fun findNextNonBlank(lines: List<String>, fromIndex: Int): Int? {
        var idx = fromIndex
        while (idx < lines.size) {
            if (lines[idx].trim().isNotEmpty()) return idx
            idx++
        }
        return null
    }

    private fun collectHttpsUrls(rawMarkdown: String, target: MutableSet<String>) {
        markdownLinkRegex.findAll(rawMarkdown).forEach { match ->
            target.add(match.groupValues[2].trim())
        }
    }

    private fun collectBlockUrls(blocks: List<LegalBlock>, target: MutableSet<String>) {
        blocks.forEach { block ->
            when (block) {
                is LegalBlock.SubsectionHeading -> collectSpanUrls(block.title, target)
                is LegalBlock.Paragraph -> collectSpanUrls(block.spans, target)
                is LegalBlock.Callout -> collectBlockUrls(block.blocks, target)
                is LegalBlock.BulletList -> block.items.forEach { item ->
                    collectSpanUrls(item.bodySpans, target)
                    item.subBullets.forEach { collectSpanUrls(it, target) }
                    item.trailingParagraphs.forEach { collectSpanUrls(it, target) }
                }

                is LegalBlock.LinkList -> block.items.forEach { target.add(it.url) }
                is LegalBlock.Table -> block.rows.forEach { row ->
                    row.forEach { cell -> collectSpanUrls(cell, target) }
                }
            }
        }
    }

    private fun collectSpanUrls(spans: List<LegalInlineSpan>, target: MutableSet<String>) {
        spans.forEach { span ->
            if (span is LegalInlineSpan.Link) {
                target.add(span.url)
            }
        }
    }

    private fun extractSupplementalSectionLinks(blocks: List<LegalBlock>): List<LegalExternalLink> {
        val explicitLinkListUrls = blocks
            .filterIsInstance<LegalBlock.LinkList>()
            .flatMap { it.items }
            .mapTo(mutableSetOf()) { it.url }

        val collected = linkedMapOf<String, LegalExternalLink>()

        fun scanSpans(spans: List<LegalInlineSpan>) {
            spans.forEach { span ->
                if (span is LegalInlineSpan.Link &&
                    span.url !in explicitLinkListUrls &&
                    span.url !in collected
                ) {
                    val host = extractDisplayHost(span.url)
                    collected[span.url] = LegalExternalLink(
                        title = if (span.label == span.url) host else span.label,
                        url = span.url,
                        displayHost = host,
                    )
                }
            }
        }

        fun scanBlocks(list: List<LegalBlock>) {
            list.forEach { block ->
                when (block) {
                    is LegalBlock.SubsectionHeading -> scanSpans(block.title)
                    is LegalBlock.Paragraph -> scanSpans(block.spans)
                    is LegalBlock.Callout -> scanBlocks(block.blocks)
                    is LegalBlock.BulletList -> block.items.forEach { item ->
                        scanSpans(item.bodySpans)
                        item.subBullets.forEach(::scanSpans)
                        item.trailingParagraphs.forEach(::scanSpans)
                    }

                    is LegalBlock.LinkList -> Unit
                    is LegalBlock.Table -> block.rows.forEach { row ->
                        row.forEach(::scanSpans)
                    }
                }
            }
        }

        scanBlocks(blocks)
        return collected.values.toList()
    }

    private fun slugify(text: String): String = text
        .lowercase()
        .replace(nonAlphanumericRegex, "-")
        .trim('-')
        .ifEmpty { "section" }

    private data class RawListItem(
        val rawPrimaryText: String,
        val subBullets: List<List<LegalInlineSpan>>,
        val trailingParagraphs: List<List<LegalInlineSpan>>,
    )
}
