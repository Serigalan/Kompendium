package com.serigalan.kompendium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.text.TextMMD
import com.serigalan.kompendium.data.Rich
import com.serigalan.kompendium.data.Span
import com.serigalan.kompendium.data.Store

val LocalStore = compositionLocalOf<Store> { error("No store") }

/** Size of the paged area, for sizing pictures so that they fit on one page. */
val LocalPageSize = compositionLocalOf { DpSize(320.dp, 400.dp) }

val Ink = Color.Black
val Paper = Color.White
val Faint = Color(0xFF6A6A6A)

/** Reading text in the chosen size; Lato from the Mudita Mindful Design typography. */
@Composable
fun readingStyle(): TextStyle {
    val size = LocalStore.current.settings.textSize.sp
    return MaterialTheme.typography.bodyLarge.copy(
        fontSize = size.sp,
        lineHeight = (size * 1.42f).sp,
        fontWeight = FontWeight.Normal,
        color = Ink,
        hyphens = Hyphens.Auto,
        lineBreak = LineBreak.Simple,
    )
}

@Composable
fun smallStyle(): TextStyle = readingStyle().let {
    val size = it.fontSize.value * 0.84f
    it.copy(fontSize = size.sp, lineHeight = (size * 1.36f).sp)
}

@Composable
fun headingStyle(level: Int): TextStyle = readingStyle().let {
    val factor = when (level) {
        1 -> 1.45f
        2 -> 1.25f
        3 -> 1.12f
        else -> 1.0f
    }
    val size = it.fontSize.value * factor
    it.copy(fontSize = size.sp, lineHeight = (size * 1.25f).sp, fontWeight = FontWeight.Bold, hyphens = Hyphens.None)
}

const val LINK = "link"

fun Rich.toAnnotated(): AnnotatedString = buildAnnotatedString {
    append(text)
    for (s in spans) {
        when (s.kind) {
            Span.Kind.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s.start, s.end)
            Span.Kind.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
            Span.Kind.SUP -> addStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.7.em), s.start, s.end)
            Span.Kind.SUB -> addStyle(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 0.7.em), s.start, s.end)
            Span.Kind.LINK -> {
                addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s.start, s.end)
                addStringAnnotation(LINK, s.target ?: continue, s.start, s.end)
            }
        }
    }
}

/**
 * A paged text child. Its lines are reported to [Paged]; a tap on an underlined link calls
 * [onLink] with the article title. The text must be the top of its child.
 */
@Composable
fun PageText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    heading: Boolean = false,
    before: Dp? = null,
    onLink: ((String) -> Unit)? = null,
    source: LineSource = remember { LineSource() },
    paged: Boolean = true,
) {
    val hasLinks = onLink != null && text.getStringAnnotations(LINK, 0, text.length).isNotEmpty()
    val tap = if (hasLinks) {
        Modifier.pointerInput(text) {
            detectTapGestures { pos ->
                val layout = source.layout ?: return@detectTapGestures
                val line = layout.getLineForVerticalPosition(pos.y)
                if (pos.x < layout.getLineLeft(line) - 8 || pos.x > layout.getLineRight(line) + 8) return@detectTapGestures
                val offset = layout.getOffsetForPosition(pos)
                val hit = text.getStringAnnotations(LINK, offset, offset).firstOrNull()
                    ?: text.getStringAnnotations(LINK, (offset - 1).coerceAtLeast(0), offset).firstOrNull()
                if (hit != null) onLink?.invoke(hit.item)
            }
        }
    } else Modifier
    BasicText(
        text = text,
        modifier = (if (paged) modifier.pagedItem(source, heading, before) else modifier).then(tap),
        style = style,
        onTextLayout = { source.layout = it },
    )
}

/** Thin black rule below headers and above the tab bar. */
@Composable
fun Rule(modifier: Modifier = Modifier, thickness: Dp = 2.dp) {
    Box(modifier.fillMaxWidth().height(thickness).background(Ink))
}

class HeaderAction(
    val icon: ImageVector,
    val description: String,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** Top bar: optional action left, title with a second line, optional action right. */
@Composable
fun Header(
    title: String,
    subtitle: String? = null,
    left: HeaderAction? = null,
    right: HeaderAction? = null,
    onTitle: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().background(Paper)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(58.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (left != null) HeaderButton(left) else Spacer(Modifier.width(16.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(
                        if (onTitle != null) {
                            Modifier.clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onTitle)
                        } else Modifier,
                    ),
                verticalArrangement = Arrangement.Center,
            ) {
                TextMMD(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    TextMMD(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Normal),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (right != null) HeaderButton(right) else Spacer(Modifier.width(16.dp))
        }
        Rule()
    }
}

@Composable
private fun HeaderButton(action: HeaderAction) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .clickable(
                enabled = action.enabled,
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClickLabel = action.description,
                onClick = action.onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = action.icon,
            contentDescription = action.description,
            tint = if (action.enabled) Ink else Color(0xFFB0B0B0),
            modifier = Modifier.size(28.dp),
        )
    }
}

enum class Place(val label: String, val icon: ImageVector) {
    HOME("Home", Glyphs.Home),
    SEARCH("Suche", Glyphs.Search),
    TABS("Tabs", Glyphs.Tabs),
    MENU("Menü", Glyphs.Menu),
}

/** Bottom tab bar, drawn like the one of the Bible app: filled box for the current place. */
@Composable
fun MainTabs(current: Place?, onSelect: (Place) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Paper)) {
        Rule()
        Row(Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 8.dp)) {
            Place.entries.forEach { place ->
                val selected = place == current
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = selected,
                            interactionSource = null,
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelect(place) },
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 7.dp)
                            .size(40.dp)
                            .then(
                                if (selected) Modifier.background(Ink, RoundedCornerShape(12.dp))
                                else Modifier.border(2.25.dp, Ink, RoundedCornerShape(12.dp)),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(place.icon, contentDescription = null, tint = if (selected) Paper else Ink, modifier = Modifier.size(24.dp))
                    }
                    TextMMD(
                        text = place.label,
                        modifier = Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Full-width outlined MMD button with a label and an optional trailing glyph. */
@Composable
fun WideButton(
    label: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    leading: ImageVector? = null,
    trailing: ImageVector? = Glyphs.Next,
    maxLines: Int = 2,
    onClick: () -> Unit,
) {
    OutlinedButtonMMD(onClick = onClick, modifier = modifier.fillMaxWidth()) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = Ink, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            TextMMD(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                TextMMD(
                    text = detail,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Icon(trailing, contentDescription = null, tint = Ink, modifier = Modifier.size(22.dp))
        }
    }
}

/** A plain message line inside a paged list (loading, empty, error). */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    PageText(AnnotatedString(text), smallStyle().copy(color = Faint), modifier)
}
