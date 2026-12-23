package com.example.ui.playground

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.i18n.PlaygroundStrings
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun MarkdownContent(
    markdown: String,
    strings: PlaygroundStrings,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val inlineCodeColor = MaterialTheme.colorScheme.primary

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MarkdownBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }
                        Text(
                            text = parseInlineMarkdown(block.text, inlineCodeColor, codeBg),
                            style = style,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    is MarkdownBlock.Paragraph -> {
                        Text(
                            text = parseInlineMarkdown(block.text, inlineCodeColor, codeBg),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    is MarkdownBlock.BulletList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.items.forEach { item ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = parseInlineMarkdown(item, inlineCodeColor, codeBg),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    is MarkdownBlock.OrderedList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.items.forEach { (num, item) ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = num,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = parseInlineMarkdown(item, inlineCodeColor, codeBg),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }

                    is MarkdownBlock.Blockquote -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Text(
                                    text = parseInlineMarkdown(block.text, inlineCodeColor, codeBg),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    is MarkdownBlock.CodeBlock -> {
                        CodeBlockCard(
                            block = block,
                            strings = strings,
                            onCopyCode = onCopyCode
                        )
                    }

                    is MarkdownBlock.Table -> {
                        MarkdownTableCard(
                            headers = block.headers,
                            rows = block.rows,
                            inlineCodeColor = inlineCodeColor,
                            codeBg = codeBg
                        )
                    }

                    MarkdownBlock.HorizontalRule -> {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlockCard(
    block: MarkdownBlock.CodeBlock,
    strings: PlaygroundStrings,
    onCopyCode: (String) -> Unit
) {
    var prettyPrinted by remember(block.code) { mutableStateOf(false) }
    val displayCode = remember(block.code, prettyPrinted) {
        if (prettyPrinted && block.isValidJson) {
            MarkdownParser.formatJsonPretty(block.code)
        } else {
            block.code
        }
    }
    val highlighted = remember(displayCode, block.language) {
        highlightSyntax(displayCode, block.language)
    }

    // Code blocks always render LTR even in Persian RTL UI
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF0D1117),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF161B22))
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = block.language.ifBlank { "code" }.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily
                        ),
                        color = Color(0xFF8B949E)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (block.isValidJson) {
                            IconButton(onClick = { prettyPrinted = !prettyPrinted }) {
                                Icon(
                                    imageVector = Icons.Rounded.DataObject,
                                    contentDescription = strings.formatJson,
                                    tint = if (prettyPrinted) Color(0xFF58A6FF) else Color(0xFF8B949E),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(onClick = { onCopyCode(displayCode) }) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = strings.copyCode,
                                tint = Color(0xFF8B949E),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp)
                ) {
                    Text(
                        text = highlighted,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        ),
                        color = Color(0xFFE6EDF3)
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownTableCard(
    headers: List<String>,
    rows: List<List<String>>,
    inlineCodeColor: Color,
    codeBg: Color
) {
    val colCount = maxOf(headers.size, rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Row(
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .height(IntrinsicSize.Min)
            ) {
                for (c in 0 until colCount) {
                    Text(
                        text = parseInlineMarkdown(headers.getOrElse(c) { "" }, inlineCodeColor, codeBg),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .widthIn(min = 110.dp, max = 220.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                    if (c < colCount - 1) {
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            rows.forEach { row ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                    for (c in 0 until colCount) {
                        Text(
                            text = parseInlineMarkdown(row.getOrElse(c) { "" }, inlineCodeColor, codeBg),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .widthIn(min = 110.dp, max = 220.dp)
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                        if (c < colCount - 1) {
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

private val INLINE_TOKEN_REGEX = Regex(
    "(\\[[^\\]]+\\]\\(https?://[^\\s)]+\\)|`[^`]+`|\\*\\*[^*]+\\*\\*|~~[^~]+~~|\\*[^*\\s][^*]*\\*)"
)

private val MARKDOWN_LINK_REGEX = Regex("^\\[([^\\]]+)\\]\\((https?://[^\\s)]+)\\)$")

private fun parseInlineMarkdown(
    text: String,
    inlineCodeColor: Color,
    inlineCodeBg: Color
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    INLINE_TOKEN_REGEX.findAll(text).forEach { match ->
        if (match.range.first > cursor) {
            append(text.substring(cursor, match.range.first))
        }
        val token = match.value
        val linkMatch = MARKDOWN_LINK_REGEX.matchEntire(token)
        when {
            linkMatch != null -> {
                val label = linkMatch.groupValues[1]
                val url = linkMatch.groupValues[2]
                pushLink(
                    LinkAnnotation.Url(
                        url = url,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = inlineCodeColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            )
                        )
                    )
                )
                append(label)
                pop()
            }

            token.startsWith("`") && token.endsWith("`") -> {
                pushStyle(
                    SpanStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        color = inlineCodeColor,
                        background = inlineCodeBg
                    )
                )
                append(" ${token.drop(1).dropLast(1)} ")
                pop()
            }

            token.startsWith("**") && token.endsWith("**") -> {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(token.drop(2).dropLast(2))
                pop()
            }

            token.startsWith("~~") && token.endsWith("~~") -> {
                pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                append(token.drop(2).dropLast(2))
                pop()
            }

            token.startsWith("*") && token.endsWith("*") -> {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append(token.drop(1).dropLast(1))
                pop()
            }
        }
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}

private val KEYWORD_COLOR = Color(0xFFFF7B72)
private val STRING_COLOR = Color(0xFFA5D6FF)
private val COMMENT_COLOR = Color(0xFF8B949E)
private val NUMBER_COLOR = Color(0xFF79C0FF)
private val TYPE_COLOR = Color(0xFFD2A8FF)
private val JSON_KEY_COLOR = Color(0xFF7EE787)

private val CODE_KEYWORDS = setOf(
    "fun", "val", "var", "class", "object", "interface", "data", "sealed", "enum", "override",
    "suspend", "return", "if", "else", "when", "for", "while", "try", "catch", "finally",
    "private", "public", "internal", "protected", "import", "package", "companion", "null",
    "true", "false", "def", "async", "await", "const", "let", "function", "export", "from",
    "select", "where", "insert", "update", "delete", "table", "in", "is", "as", "by", "lazy"
)

private val SYNTAX_REGEX = Regex(
    "(//[^\\n]*|#[^\\n]*|/\\*[\\s\\S]*?\\*/)|(\"([^\"\\\\]|\\\\.)*\"|'([^'\\\\]|\\\\.)*')|(@[A-Za-z_][A-Za-z0-9_]*)|\\b(\\d+(?:\\.\\d+)?)\\b|\\b([A-Za-z_][A-Za-z0-9_]*)\\b"
)

private val JSON_TOKEN_REGEX = Regex(
    "(\"([^\"\\\\]|\\\\.)*\")(\\s*:)?|\\b(true|false|null)\\b|\\b(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)\\b"
)

private fun highlightSyntax(code: String, language: String): AnnotatedString = buildAnnotatedString {
    append(code)
    if (language.equals("json", ignoreCase = true)) {
        JSON_TOKEN_REGEX.findAll(code).forEach { match ->
            val strToken = match.groups[1]
            val colon = match.groups[3]
            val boolOrNull = match.groups[4]
            val number = match.groups[5]
            when {
                strToken != null && colon != null -> {
                    addStyle(SpanStyle(color = JSON_KEY_COLOR), strToken.range.first, strToken.range.last + 1)
                }
                strToken != null -> {
                    addStyle(SpanStyle(color = STRING_COLOR), strToken.range.first, strToken.range.last + 1)
                }
                boolOrNull != null -> {
                    addStyle(SpanStyle(color = KEYWORD_COLOR, fontWeight = FontWeight.Medium), boolOrNull.range.first, boolOrNull.range.last + 1)
                }
                number != null -> {
                    addStyle(SpanStyle(color = NUMBER_COLOR), number.range.first, number.range.last + 1)
                }
            }
        }
        return@buildAnnotatedString
    }

    SYNTAX_REGEX.findAll(code).forEach { match ->
        val comment = match.groups[1]
        val stringLit = match.groups[2]
        val annotation = match.groups[5]
        val number = match.groups[6]
        val word = match.groups[7]
        when {
            comment != null -> addStyle(SpanStyle(color = COMMENT_COLOR, fontStyle = FontStyle.Italic), comment.range.first, comment.range.last + 1)
            stringLit != null -> addStyle(SpanStyle(color = STRING_COLOR), stringLit.range.first, stringLit.range.last + 1)
            annotation != null -> addStyle(SpanStyle(color = TYPE_COLOR), annotation.range.first, annotation.range.last + 1)
            number != null -> addStyle(SpanStyle(color = NUMBER_COLOR), number.range.first, number.range.last + 1)
            word != null -> {
                val value = word.value
                when {
                    value in CODE_KEYWORDS -> addStyle(SpanStyle(color = KEYWORD_COLOR, fontWeight = FontWeight.Medium), word.range.first, word.range.last + 1)
                    value.first().isUpperCase() -> addStyle(SpanStyle(color = TYPE_COLOR), word.range.first, word.range.last + 1)
                }
            }
        }
    }
}
