package io.github.gladtbam.koi.feature.settings.legal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.ui.announced
import io.github.gladtbam.koi.feature.settings.R
import io.github.gladtbam.koi.feature.settings.licenses.ScrollingTextPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 隐私政策或使用条款，按界面语言显示英文或中文。 */
@Composable
fun LegalDocumentScreen(document: LegalDocument, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val language = stringResource(R.string.legal_document_language)
    val parsed by produceState<ParsedLegalDocument?>(null, document, language) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("legal/${document.fileName}.$language.md").bufferedReader().use { it.readText() }
            }.getOrNull()?.let(::parseLegalDocument)
        }
    }
    Surface(modifier = modifier.fillMaxSize().announced(parsed?.title)) {
        Column(
            modifier = Modifier.padding(
                horizontal = KoiDimens.SafeAreaHorizontal,
                vertical = KoiDimens.SafeAreaVertical,
            ),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val doc = parsed
            Text(
                text = doc?.title ?: "",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = stringResource(R.string.legal_scroll_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            if (doc != null) {
                val headingStyle = MaterialTheme.typography.titleMedium
                val text = remember(doc, headingStyle) {
                    doc.toAnnotatedString(SpanStyle(fontSize = headingStyle.fontSize, fontWeight = FontWeight.SemiBold))
                }
                ScrollingTextPanel(
                    text = text,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

private fun ParsedLegalDocument.toAnnotatedString(heading: SpanStyle): AnnotatedString = buildAnnotatedString {
    blocks.forEachIndexed { index, block ->
        if (index > 0) {
            // 列表项之间只换一行，其他块之间空一行
            val previousBullet = blocks[index - 1] is LegalBlock.Bullet
            append(if (block is LegalBlock.Bullet && previousBullet) "\n" else "\n\n")
        }
        when (block) {
            is LegalBlock.Heading -> withStyle(heading) { append(block.text) }
            is LegalBlock.Paragraph -> append(block.text)
            is LegalBlock.Bullet -> append("•  ${block.text}")
        }
    }
}
