package com.starreader.app.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.node.*
import org.commonmark.parser.Parser

private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }

@Composable
internal fun ChatMarkdown(value: String) {
    val document = androidx.compose.runtime.remember(value) { androidx.compose.runtime.mutableStateOf<Node?>(null) }
    androidx.compose.runtime.LaunchedEffect(value) {
        val parsed = withContext(Dispatchers.Default) { Parser.builder().build().parse(value) }
        document.value = parsed
    }
    val parsed = document.value
    if (parsed != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parsed.children().forEach { MarkdownBlock(it) }
    }
}

@Composable
private fun MarkdownBlock(node: Node) {
    when (node) {
        is Heading -> InlineMarkdown(node, (21 - node.level).coerceAtLeast(14), true)
        is FencedCodeBlock -> CodeBlock(node.literal)
        is IndentedCodeBlock -> CodeBlock(node.literal)
        is ThematicBreak -> HorizontalDivider()
        is BlockQuote -> Column(
            Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .35f)).padding(8.dp)
        ) { node.children().forEach { MarkdownBlock(it) } }
        is ListBlock -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            node.children().forEachIndexed { index, item ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.material3.Text(if (node is OrderedList) "${node.markerStartNumber + index}." else "•")
                    Column(Modifier.weight(1f)) { item.children().forEach { MarkdownBlock(it) } }
                }
            }
        }
        else -> InlineMarkdown(node, 13, false)
    }
}

@Composable
private fun CodeBlock(value: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        androidx.compose.material3.Text(value.trimEnd(), Modifier.padding(8.dp), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
}

@Composable
private fun InlineMarkdown(node: Node, size: Int, heading: Boolean) {
    val codeColor = MaterialTheme.colorScheme.primary
    val value = buildAnnotatedString {
        fun visit(item: Node) {
            when (item) {
                is org.commonmark.node.Text -> append(item.literal)
                is Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = codeColor)) { append(item.literal) }
                is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { item.children().forEach(::visit) }
                is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { item.children().forEach(::visit) }
                is SoftLineBreak, is HardLineBreak -> append("\n")
                is HtmlInline -> append(item.literal)
                is HtmlBlock -> append(item.literal)
                else -> item.children().forEach(::visit)
            }
        }
        visit(node)
    }
    androidx.compose.material3.Text(value, fontSize = size.sp, lineHeight = (size + 7).sp,
        fontWeight = if (heading) FontWeight.Bold else FontWeight.Normal)
}
