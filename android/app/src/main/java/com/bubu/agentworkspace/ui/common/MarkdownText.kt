package com.bubu.agentworkspace.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp

/**
 * Small hand-rolled Markdown renderer (v1.2, Group C item 8).
 *
 * No new dependency: renders headers (`#` / `##` / `###`), bold
 * (`**text**`), italic (`*text*`), inline code (`` `text` ``),
 * unordered lists (`- ` / `* `) and ordered lists (`1. `).
 * Anything else renders as plain text — this is a reader, not a
 * full Markdown engine, and it never executes anything in the text.
 */
@Composable
fun MarkdownText(markdown: String, modifier: Modifier = Modifier) {
    val annotated = remember(markdown) { renderMarkdown(markdown) }
    Text(annotated, modifier = modifier, style = MaterialTheme.typography.bodyMedium)
}

/** Pure rendering — unit-testable without Compose. */
fun renderMarkdown(markdown: String): AnnotatedString = buildAnnotatedString {
    val lines = markdown.lines()
    for ((index, rawLine) in lines.withIndex()) {
        if (index > 0) append("\n")
        val line = rawLine.trimEnd()
        when {
            line.startsWith("### ") -> withStyle(
                SpanStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp),
            ) { appendInline(line.removePrefix("### ")) }
            line.startsWith("## ") -> withStyle(
                SpanStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp),
            ) { appendInline(line.removePrefix("## ")) }
            line.startsWith("# ") -> withStyle(
                SpanStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp),
            ) { appendInline(line.removePrefix("# ")) }
            line.startsWith("- ") || line.startsWith("* ") ->
                append("• ").also { appendInline(line.substring(2)) }
            Regex("^\\d+\\.\\s").containsMatchIn(line) -> {
                val num = line.substringBefore(".")
                append("$num. ")
                appendInline(line.substringAfter(". "))
            }
            else -> appendInline(line)
        }
    }
}

private fun AnnotatedString.Builder.appendInline(text: String) {
    // Tokenise **bold**, *italic*, `code` left to right.
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end == -1) { append(text.substring(i)); return }
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(text.substring(i + 2, end))
                }
                i = end + 2
            }
            text.startsWith("`", i) -> {
                val end = text.indexOf("`", i + 1)
                if (end == -1) { append(text.substring(i)); return }
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)) {
                    append(text.substring(i + 1, end))
                }
                i = end + 1
            }
            text.startsWith("*", i) -> {
                val end = text.indexOf("*", i + 1)
                if (end == -1) { append(text.substring(i)); return }
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(text.substring(i + 1, end))
                }
                i = end + 1
            }
            else -> {
                // Append up to the next markup opener.
                val next = listOf(
                    text.indexOf("**", i).takeIf { it >= 0 },
                    text.indexOf("`", i).takeIf { it >= 0 },
                    text.indexOf("*", i).takeIf { it >= 0 },
                ).filterNotNull().minOrNull() ?: text.length
                append(text.substring(i, next))
                i = next
            }
        }
    }
}
