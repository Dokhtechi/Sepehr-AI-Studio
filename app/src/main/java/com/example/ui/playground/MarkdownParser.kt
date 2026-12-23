package com.example.ui.playground

import org.json.JSONArray
import org.json.JSONObject

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class BulletList(val items: List<String>) : MarkdownBlock
    data class OrderedList(val items: List<Pair<String, String>>) : MarkdownBlock
    data class Blockquote(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String, val isValidJson: Boolean) : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

object MarkdownParser {

    private val ORDERED_ITEM_REGEX = Regex("^(\\d+[.)])\\s+(.*)$")
    private val TABLE_DIVIDER_REGEX = Regex("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)+\\|?$")

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()
        val lines = markdown.replace("\r\n", "\n").split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // Fenced code block (supports streaming unclosed fences gracefully)
            if (trimmed.startsWith("```")) {
                val lang = trimmed.removePrefix("```").trim().lowercase()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size && lines[i].trim().startsWith("```")) {
                    i++
                }
                val rawCode = codeLines.joinToString("\n")
                val validJson = isValidJsonPayload(rawCode)
                val resolvedLang = when {
                    lang.isNotEmpty() -> lang
                    validJson -> "json"
                    else -> ""
                }
                blocks.add(MarkdownBlock.CodeBlock(resolvedLang, rawCode, validJson))
                continue
            }

            // Horizontal rule
            if (trimmed == "---" || trimmed == "***" || trimmed == "___") {
                blocks.add(MarkdownBlock.HorizontalRule)
                i++
                continue
            }

            // Heading
            if (trimmed.startsWith("#")) {
                val hashes = trimmed.takeWhile { it == '#' }.length.coerceIn(1, 6)
                val headingText = trimmed.drop(hashes).trim()
                if (headingText.isNotEmpty()) {
                    blocks.add(MarkdownBlock.Heading(hashes, headingText))
                    i++
                    continue
                }
            }

            // Markdown Table
            if (trimmed.contains('|') && i + 1 < lines.size && TABLE_DIVIDER_REGEX.matches(lines[i + 1].trim())) {
                val headers = parseTableRow(trimmed)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().contains('|')) {
                    val row = parseTableRow(lines[i].trim())
                    if (row.isNotEmpty()) rows.add(row)
                    i++
                }
                if (headers.isNotEmpty()) {
                    blocks.add(MarkdownBlock.Table(headers, rows))
                    continue
                }
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines.add(lines[i].trim().removePrefix(">").trimStart())
                    i++
                }
                blocks.add(MarkdownBlock.Blockquote(quoteLines.joinToString("\n")))
                continue
            }

            // Bullet list
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ")) {
                val items = mutableListOf<String>()
                while (i < lines.size) {
                    val cur = lines[i].trim()
                    when {
                        cur.startsWith("- ") -> items.add(cur.removePrefix("- ").trim())
                        cur.startsWith("* ") -> items.add(cur.removePrefix("* ").trim())
                        cur.startsWith("• ") -> items.add(cur.removePrefix("• ").trim())
                        else -> break
                    }
                    i++
                }
                blocks.add(MarkdownBlock.BulletList(items))
                continue
            }

            // Ordered list
            val firstOrdered = ORDERED_ITEM_REGEX.matchEntire(trimmed)
            if (firstOrdered != null) {
                val items = mutableListOf<Pair<String, String>>()
                while (i < lines.size) {
                    val match = ORDERED_ITEM_REGEX.matchEntire(lines[i].trim()) ?: break
                    items.add(match.groupValues[1] to match.groupValues[2].trim())
                    i++
                }
                blocks.add(MarkdownBlock.OrderedList(items))
                continue
            }

            // Standalone JSON document without fences
            if ((trimmed.startsWith("{") || trimmed.startsWith("[")) &&
                blocks.isEmpty() &&
                isValidJsonPayload(markdown.trim())
            ) {
                blocks.add(MarkdownBlock.CodeBlock("json", markdown.trim(), isValidJson = true))
                break
            }

            // Paragraph
            val paraLines = mutableListOf<String>()
            while (i < lines.size) {
                val cur = lines[i].trim()
                if (cur.isEmpty() ||
                    cur.startsWith("```") ||
                    cur.startsWith("#") ||
                    cur.startsWith(">") ||
                    cur.startsWith("- ") ||
                    cur.startsWith("* ") ||
                    ORDERED_ITEM_REGEX.matches(cur) ||
                    (cur.contains('|') && i + 1 < lines.size && TABLE_DIVIDER_REGEX.matches(lines[i + 1].trim()))
                ) {
                    break
                }
                paraLines.add(lines[i])
                i++
            }
            if (paraLines.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(paraLines.joinToString("\n")))
            } else {
                i++
            }
        }

        return blocks
    }

    fun formatJsonPretty(raw: String): String {
        val trimmed = raw.trim()
        return runCatching {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> raw
            }
        }.getOrDefault(raw)
    }

    fun isValidJsonPayload(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.length < 2) return false
        return runCatching {
            when {
                trimmed.startsWith("{") && trimmed.endsWith("}") -> {
                    JSONObject(trimmed)
                    true
                }
                trimmed.startsWith("[") && trimmed.endsWith("]") -> {
                    JSONArray(trimmed)
                    true
                }
                else -> false
            }
        }.getOrDefault(false)
    }

    private fun parseTableRow(line: String): List<String> {
        val stripped = line.removePrefix("|").removeSuffix("|")
        return stripped.split('|').map { it.trim() }
    }
}
