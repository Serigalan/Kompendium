package com.serigalan.kompendium.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.mudita.mmd.components.buttons.OutlinedButtonMMD
import com.mudita.mmd.components.text.TextMMD
import com.serigalan.kompendium.R
import com.serigalan.kompendium.data.Rich
import com.serigalan.kompendium.data.Span
import com.serigalan.kompendium.data.Store
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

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
        hyphens = Hyphens.None,
        lineBreak = LineBreak.Simple,
    )
}

/** Language of the article on screen; its hyphenation patterns are used. */
val LocalTextLang = staticCompositionLocalOf<String?> { null }

private val JUSTIFIED_BREAKS = LineBreak(
    strategy = LineBreak.Strategy.HighQuality,
    strictness = LineBreak.Strictness.Normal,
    wordBreak = LineBreak.WordBreak.Default,
)

/** Running text of an article: justified and hyphenated when the settings say so. */
@Composable
fun TextStyle.typeset(): TextStyle {
    val settings = LocalStore.current.settings
    val lang = LocalTextLang.current
    return copy(
        textAlign = if (settings.justify) TextAlign.Justify else TextAlign.Start,
        hyphens = if (settings.hyphenate) Hyphens.Auto else Hyphens.None,
        // A justified paragraph is broken as a whole; spaces may be stretched or narrowed.
        lineBreak = if (settings.justify) JUSTIFIED_BREAKS else LineBreak.Simple,
        localeList = if (lang != null) LocaleList(lang) else localeList,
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
            Span.Kind.LINK -> addStringAnnotation(LINK, s.target ?: continue, s.start, s.end)
        }
    }
}

/**
 * A paged text child. Its lines are reported to [Paged]; links are underlined with a dashed
 * line and a tap on one calls [onLink] with the article title. The text must be the top of
 * its child.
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
    val links = remember(text) { text.getStringAnnotations(LINK, 0, text.length).map { it.start until it.end } }
    val hasLinks = onLink != null && links.isNotEmpty()
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val hyphen = remember(style) {
        if (links.isNotEmpty() && style.textAlign == TextAlign.Justify) measurer.measure("-", style).getBoundingBox(0).width else 0f
    }
    val positions = remember { arrayOfNulls<LinePositions>(1) }
    val dashes = if (links.isNotEmpty()) Modifier.drawBehind { positions[0]?.let { dashedUnderlines(it, links) } } else Modifier
    val tap = if (hasLinks) {
        Modifier.pointerInput(text) {
            detectTapGestures { pos ->
                val offset = positions[0]?.offsetAt(pos) ?: -1
                if (offset < 0) return@detectTapGestures
                val hit = text.getStringAnnotations(LINK, offset, offset).firstOrNull()
                    ?: text.getStringAnnotations(LINK, (offset - 1).coerceAtLeast(0), offset).firstOrNull()
                if (hit != null) onLink?.invoke(hit.item)
            }
        }
    } else Modifier
    BasicText(
        text = text,
        modifier = (if (paged) modifier.pagedItem(source, heading, before) else modifier).then(dashes).then(tap),
        style = style,
        onTextLayout = {
            source.layout = it
            positions[0] = if (links.isNotEmpty()) LinePositions(it, hyphen) else null
        },
    )
}

/**
 * Horizontal positions in laid-out text. In a justified line Android reports character positions
 * as if the line were not stretched; only the line ends are right. Here the width added to each
 * space is put back, so that underlines and taps meet the words on screen.
 */
internal class LinePositions(val layout: TextLayoutResult, hyphenWidth: Float) {
    private val text = layout.layoutInput.text.text
    private val stretch = FloatArray(layout.lineCount)

    init {
        if (layout.layoutInput.style.textAlign == TextAlign.Justify) {
            // The last line of a paragraph is not stretched.
            for (line in 0 until layout.lineCount - 1) {
                val start = layout.getLineStart(line)
                val end = layout.getLineEnd(line, visibleEnd = true)
                val breakAt = layout.getLineEnd(line)
                if (end <= start || text[breakAt - 1] == '\n') continue
                val spaces = (start until end).count { text[it] == ' ' }
                if (spaces == 0) continue
                // A word broken inside gets a hyphen, which takes part of the line's width.
                val hyphenated = breakAt < text.length && text[breakAt - 1].isLetterOrDigit() && text[breakAt].isLetterOrDigit()
                val natural = layout.getBoundingBox(end - 1).right - layout.getLineLeft(line) + if (hyphenated) hyphenWidth else 0f
                val full = layout.getLineRight(line) - layout.getLineLeft(line)
                // Negative when the line breaker narrowed the spaces to fit one more word.
                stretch[line] = (full - natural) / spaces
            }
        }
    }

    /** Left edge of the character at [offset] on [line]. */
    fun x(offset: Int, line: Int): Float {
        val start = layout.getLineStart(line)
        val natural = if (offset > start) layout.getBoundingBox(offset - 1).right else layout.getLineLeft(line)
        if (stretch[line] == 0f) return natural
        var spaces = 0
        for (i in start until offset) if (text[i] == ' ') spaces++
        return natural + spaces * stretch[line]
    }

    /** Offset of the character under [position], or -1 beside the text. */
    fun offsetAt(position: Offset): Int {
        val line = layout.getLineForVerticalPosition(position.y)
        if (position.x < layout.getLineLeft(line) - 8 || position.x > layout.getLineRight(line) + 8) return -1
        if (stretch[line] == 0f) return layout.getOffsetForPosition(position)
        val start = layout.getLineStart(line)
        val end = layout.getLineEnd(line, visibleEnd = true)
        for (i in start until end) if (position.x < x(i + 1, line)) return i
        return (end - 1).coerceAtLeast(start)
    }
}

/** Dashed line under each link, split where the link wraps to the next line. */
private fun DrawScope.dashedUnderlines(positions: LinePositions, links: List<IntRange>) {
    val layout = positions.layout
    val stroke = 1.3.dp.toPx()
    val effect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.5.dp.toPx()))
    val below = 2.5.dp.toPx()
    val length = layout.layoutInput.text.length
    for (range in links) {
        if (range.isEmpty() || range.last >= length) continue
        val firstLine = layout.getLineForOffset(range.first)
        val lastLine = layout.getLineForOffset(range.last)
        for (line in firstLine..lastLine) {
            val lineEnd = layout.getLineEnd(line, visibleEnd = true)
            val start = max(range.first, layout.getLineStart(line))
            val end = min(range.last + 1, lineEnd)
            if (end <= start) continue
            val x1 = positions.x(start, line)
            val x2 = if (end >= lineEnd) layout.getLineRight(line) else positions.x(end, line)
            val y = layout.getLineBaseline(line) + below
            drawLine(Ink, Offset(min(x1, x2), y), Offset(max(x1, x2), y), stroke, pathEffect = effect)
        }
    }
}

/**
 * Dashed line below the entries of a list, as Mudita's own apps draw it: 1 dp thick, 2 dp
 * dashes and gaps, in a 2 dp high strip.
 */
@Composable
fun DashedDivider(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(2.dp)) {
        val y = size.height / 2
        drawLine(
            Ink,
            Offset(0f, y),
            Offset(size.width, y),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())),
        )
    }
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
    /** Short text next to the icon, e.g. "C3"; makes it an outlined button. */
    val label: String? = null,
    /** Text before the icon (for forward buttons: "C3 →"). */
    val labelFirst: Boolean = false,
    val outlined: Boolean = label != null,
    val onClick: () -> Unit,
)

/** Top bar: optional action left, title with a second line, optional action right. */
@Composable
fun Header(
    title: String,
    subtitle: String? = null,
    left: HeaderAction? = null,
    right: HeaderAction? = null,
    /** A further button left of [right]. */
    extra: HeaderAction? = null,
    onTitle: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth().background(Paper)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(58.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                left == null -> Spacer(Modifier.width(16.dp))
                left.outlined -> {
                    Spacer(Modifier.width(10.dp))
                    OutlinedHeaderButton(left)
                    Spacer(Modifier.width(10.dp))
                }
                else -> HeaderButton(left)
            }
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
            if (extra != null) {
                Spacer(Modifier.width(8.dp))
                OutlinedHeaderButton(extra)
            }
            when {
                right == null -> Spacer(Modifier.width(16.dp))
                right.outlined -> {
                    Spacer(Modifier.width(10.dp))
                    OutlinedHeaderButton(right)
                    Spacer(Modifier.width(10.dp))
                }
                else -> HeaderButton(right)
            }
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

/** Outlined MMD button in the header: chapter arrows like "← C1" and "C3 →". */
@Composable
private fun OutlinedHeaderButton(action: HeaderAction) {
    OutlinedButtonMMD(
        onClick = action.onClick,
        enabled = action.enabled,
        modifier = Modifier
            .height(40.dp)
            .semantics(mergeDescendants = true) { contentDescription = action.description },
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
    ) {
        val glyph = @Composable {
            Icon(action.icon, contentDescription = null, tint = if (action.enabled) Ink else Faint, modifier = Modifier.size(22.dp))
        }
        val label = action.label
        if (!action.labelFirst || label == null) glyph()
        if (label != null) {
            if (!action.labelFirst) Spacer(Modifier.width(4.dp))
            TextMMD(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
            if (action.labelFirst) {
                Spacer(Modifier.width(4.dp))
                glyph()
            }
        }
    }
}

enum class Place(@StringRes val label: Int, val icon: ImageVector) {
    HOME(R.string.tab_home, Glyphs.Home),
    SEARCH(R.string.tab_search, Glyphs.Search),
    TABS(R.string.tab_tabs, Glyphs.Tabs),
    MENU(R.string.tab_menu, Glyphs.Menu),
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
                        text = stringResource(place.label),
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

/** Square outlined MMD button with a glyph, such as the close button of a list entry. */
@Composable
fun OutlinedIconButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    OutlinedButtonMMD(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        contentPadding = PaddingValues(0.dp),
    ) {
        Icon(icon, contentDescription = null, tint = Ink, modifier = Modifier.size(22.dp))
    }
}

/**
 * Shows [content] in the interface language [tag], or in the phone's language for null:
 * strings are read from resources of that language without restarting the activity.
 */
@Composable
fun AppLanguage(tag: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val (localContext, localConfiguration) = remember(tag, context, configuration) {
        if (tag == null) {
            context to configuration
        } else {
            val config = Configuration(configuration).apply { setLocales(android.os.LocaleList(Locale.forLanguageTag(tag))) }
            val resources = context.createConfigurationContext(config).resources
            val wrapped: Context = object : ContextWrapper(context) {
                override fun getResources(): Resources = resources
            }
            wrapped to config
        }
    }
    CompositionLocalProvider(LocalContext provides localContext, LocalConfiguration provides localConfiguration, content = content)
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
