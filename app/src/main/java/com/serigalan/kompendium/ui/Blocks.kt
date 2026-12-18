package com.serigalan.kompendium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.text.TextMMD
import com.serigalan.kompendium.R
import com.serigalan.kompendium.data.Block

private val grayscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/**
 * Exactly one paged child per block, so that saved reading positions (child index + character)
 * stay valid when pictures are switched off: a hidden picture becomes an empty child.
 */
@Composable
fun BlockItem(
    block: Block,
    onLink: (String) -> Unit,
    expanded: SnapshotStateMap<String, Boolean>,
) {
    when (block) {
        is Block.Heading -> PageText(
            text = AnnotatedString(block.text),
            style = headingStyle(if (block.level <= 3) 3 else 4),
            heading = true,
            before = 22.dp,
        )
        is Block.Para -> Paragraph(block, onLink)
        is Block.Item -> ListItem(block, onLink)
        is Block.Image -> ImageItem(block, expanded)
    }
}

@Composable
private fun Paragraph(block: Block.Para, onLink: (String) -> Unit) {
    val text = remember(block.rich) { block.rich.toAnnotated() }
    val indent = (block.indent * 18).dp
    when (block.style) {
        Block.Style.QUOTE -> PageText(
            text = text,
            style = readingStyle().copy(fontStyle = FontStyle.Italic).typeset(),
            modifier = Modifier
                .drawBehind { drawRect(Ink, topLeft = Offset(indent.toPx(), 0f), size = Size(3.dp.toPx(), size.height)) }
                .padding(start = indent + 14.dp),
            onLink = onLink,
        )
        Block.Style.NOTE -> PageText(
            text = text,
            style = smallStyle().copy(fontStyle = FontStyle.Italic).typeset(),
            modifier = Modifier.padding(start = indent),
            onLink = onLink,
        )
        Block.Style.ROW -> PageText(
            text = text,
            style = smallStyle(),
            modifier = Modifier.padding(start = indent),
            before = 6.dp,
            onLink = onLink,
        )
        Block.Style.CODE -> PageText(
            text = text,
            style = smallStyle().copy(fontFamily = FontFamily.Monospace),
            modifier = Modifier.padding(start = indent),
        )
        Block.Style.NORMAL -> PageText(
            text = text,
            style = readingStyle().typeset(),
            modifier = Modifier.padding(start = indent),
            onLink = onLink,
        )
    }
}

@Composable
private fun ListItem(block: Block.Item, onLink: (String) -> Unit) {
    val text = remember(block.rich) { block.rich.toAnnotated() }
    val source = remember { LineSource() }
    val style = readingStyle()
    Row(
        Modifier
            .pagedItem(source, before = 6.dp)
            .padding(start = (block.depth * 18).dp),
    ) {
        BasicText(
            text = block.marker,
            style = style,
            modifier = Modifier.width(if (block.marker.length > 2) 34.dp else 22.dp),
        )
        PageText(text = text, style = style.typeset(), onLink = onLink, source = source, paged = false)
    }
}

@Composable
private fun ImageItem(block: Block.Image, expanded: SnapshotStateMap<String, Boolean>) {
    val settings = LocalStore.current.settings
    if (!settings.images) {
        Spacer(Modifier.height(0.dp))
        return
    }
    val open = expanded[block.url] ?: !settings.imagesCollapsed
    val caption = block.caption?.text?.takeIf { it.isNotBlank() }
    if (!open) {
        WideButton(
            label = stringResource(R.string.picture_show),
            detail = caption,
            leading = Glyphs.Picture,
            trailing = null,
            onClick = { expanded[block.url] = true },
        )
        return
    }
    val page = LocalPageSize.current
    Column(Modifier.fillMaxWidth()) {
        val ratio = if (block.width > 0 && block.height > 0) block.height.toFloat() / block.width else 0.66f
        // Fit the picture and its caption on one page; never upscale small files much.
        val maxHeight = page.height * if (settings.imagesCollapsed) 0.5f else 0.6f
        val natural = page.width * ratio
        val height = min(natural, maxHeight)
        val width = if (natural > maxHeight) height / ratio else page.width
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            AsyncImage(
                model = block.url,
                contentDescription = caption ?: stringResource(R.string.picture),
                modifier = Modifier.size(width.coerceAtMost(page.width), height),
                placeholder = ColorPainter(Faint.copy(alpha = 0.12f)),
                error = ColorPainter(Faint.copy(alpha = 0.12f)),
                contentScale = ContentScale.Fit,
                colorFilter = grayscale,
            )
        }
        if (caption != null) {
            TextMMD(
                text = caption,
                modifier = Modifier.padding(top = 6.dp),
                style = smallStyle().copy(fontStyle = FontStyle.Italic),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (settings.imagesCollapsed) {
            OutlinedButtonMMD(
                onClick = { expanded[block.url] = false },
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Icon(Glyphs.Collapse, contentDescription = null, tint = Ink, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                TextMMD(
                    text = stringResource(R.string.picture_hide),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp),
                )
            }
        }
    }
}

/** A heading child inside a paged list: kept together with the line after it. */
@Composable
fun ListHeading(text: String, first: Boolean = false) {
    PageText(
        text = AnnotatedString(text),
        style = headingStyle(3),
        heading = true,
        before = if (first) null else 22.dp,
    )
}

/** A thin rule child between list entries. */
@Composable
fun ListRule() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Ink))
}
