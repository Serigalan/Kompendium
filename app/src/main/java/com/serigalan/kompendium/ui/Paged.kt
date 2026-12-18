package com.serigalan.kompendium.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mudita.mmd.R as MmdR
import com.serigalan.kompendium.R
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** Position of the first line of a page: child index and character offset inside a text child. */
data class Anchor(val item: Int, val char: Int)

/** One line on the page: a text line, or a whole picture or button that cannot be split. */
class PageLine(val top: Int, val bottom: Int, val item: Int, val char: Int, val heading: Boolean)

class Pages(val tops: IntArray, val bottoms: IntArray, val first: IntArray) {
    val count: Int get() = tops.size
}

/**
 * Splits laid-out lines into pages, the way the Bible app for the Kompakt does it:
 * every page starts at the top of a line and takes lines while they fit completely; a page
 * never ends with a heading when more lines follow (the heading moves to the next page).
 * With an anchor, a page starts exactly at the anchor line and earlier pages are cut
 * backwards from it, so the reader keeps their place when the layout changes above.
 */
object Pagination {
    fun pages(lines: List<PageLine>, height: Int, anchorLine: Int = 0): Pages {
        if (lines.isEmpty()) return Pages(intArrayOf(0), intArrayOf(0), intArrayOf(0))
        val h = height.coerceAtLeast(1)
        val anchor = anchorLine.coerceIn(0, lines.lastIndex)
        val starts = ArrayList<Int>()

        val back = ArrayList<Int>()
        var end = anchor
        while (end > 0) {
            var j = end - 1
            while (j > 0 && lines[end - 1].bottom - lines[j - 1].top <= h) j--
            back += j
            end = j
        }
        for (i in back.indices.reversed()) starts += back[i]

        var s = anchor
        while (s <= lines.lastIndex) {
            starts += s
            var e = s + 1
            while (e <= lines.lastIndex && lines[e].bottom - lines[s].top <= h) e++
            if (e <= lines.lastIndex) {
                var k = e
                while (k - 1 > s && lines[k - 1].heading) k--
                e = k
            }
            s = e
        }

        val tops = IntArray(starts.size) { lines[starts[it]].top }
        val bottoms = IntArray(starts.size) {
            val last = if (it + 1 < starts.size) starts[it + 1] - 1 else lines.lastIndex
            lines[last].bottom
        }
        return Pages(tops, bottoms, starts.toIntArray())
    }

    /** Index of the line that holds [anchor]: the last line not after it. */
    fun lineOf(lines: List<PageLine>, anchor: Anchor): Int {
        var found = 0
        for ((i, l) in lines.withIndex()) {
            if (l.item < anchor.item || (l.item == anchor.item && l.char <= anchor.char)) found = i else break
        }
        return found
    }
}

@Stable
class PagedState(initial: Anchor? = null, atEnd: Boolean = false) {
    var page by mutableIntStateOf(0)
        private set
    var count by mutableIntStateOf(1)
        private set

    /** First line of the current page; null until the first layout. */
    var anchor: Anchor? = initial
        private set

    internal var pages: Pages? = null
    internal var visibleHeight by mutableIntStateOf(Int.MAX_VALUE)
    internal var version by mutableIntStateOf(0)
    private var landAtEnd = atEnd
    private var lines: List<PageLine> = emptyList()
    private var signature: IntArray? = null

    val canForward: Boolean get() = page < count - 1
    val canBack: Boolean get() = page > 0

    fun turn(forward: Boolean): Boolean {
        val p = pages ?: return false
        val target = page + if (forward) 1 else -1
        if (target !in 0 until p.count) return false
        page = target
        anchor = lines.getOrNull(p.first[target])?.let { Anchor(it.item, it.char) }
        return true
    }

    /** Shows the page that holds [target] (used to return to a chapter's button). */
    fun jumpTo(target: Anchor) {
        anchor = target
        landAtEnd = false
        signature = null
        version++
    }

    internal fun layout(newLines: List<PageLine>, height: Int) {
        val sig = IntArray(newLines.size * 2 + 1)
        sig[0] = height
        newLines.forEachIndexed { i, l -> sig[i * 2 + 1] = l.top; sig[i * 2 + 2] = l.bottom }
        if (signature?.contentEquals(sig) == true) return
        signature = sig
        lines = newLines
        val start = anchor
        val anchorLine = if (!landAtEnd && start != null) Pagination.lineOf(newLines, start) else 0
        val p = Pagination.pages(newLines, height, anchorLine)
        pages = p
        val index = if (landAtEnd) p.count - 1 else p.first.indexOf(anchorLine).coerceAtLeast(0)
        landAtEnd = false
        if (count != p.count) count = p.count
        if (page != index) page = index
        newLines.getOrNull(p.first[index])?.let { anchor = Anchor(it.item, it.char) }
    }
}

/** Receives the text layout of a child so the pager can break pages between its lines. */
class LineSource {
    var layout: TextLayoutResult? = null
}

private class PagedItem(val heading: Boolean, val text: LineSource?, val before: Dp?) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?): Any = this@PagedItem
}

/**
 * Marks a direct child of [Paged]. [text] must belong to a text drawn at the child's top edge;
 * [heading] keeps the child together with the line after it; [before] overrides the gap above.
 */
fun Modifier.pagedItem(text: LineSource? = null, heading: Boolean = false, before: Dp? = null): Modifier =
    this.then(PagedItem(heading, text, before))

/**
 * A column of children that is shown one page at a time instead of scrolling. Children are
 * measured with unlimited height, split into pages at line boundaries, and the current page
 * is shown clipped below its last complete line. Swipes turn the page.
 */
@Composable
fun Paged(
    state: PagedState,
    modifier: Modifier = Modifier,
    gap: Dp = 12.dp,
    onTurn: (forward: Boolean) -> Unit = { state.turn(it) },
    content: @Composable () -> Unit,
) {
    val turn by rememberUpdatedState(onTurn)
    Layout(
        content = content,
        modifier = modifier
            .pointerInput(Unit) { detectPageSwipes { turn(it) } }
            .clipToBounds()
            .drawWithContent {
                clipRect(bottom = state.visibleHeight.toFloat().coerceAtMost(size.height)) {
                    this@drawWithContent.drawContent()
                }
            },
    ) { measurables, constraints ->
        state.version
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val child = Constraints(maxWidth = width)
        val placeables = ArrayList<Placeable>(measurables.size)
        val tops = IntArray(measurables.size)
        val lines = ArrayList<PageLine>()
        var y = 0
        var previousHeading = false
        var any = false
        measurables.forEachIndexed { i, m ->
            val p = m.measure(child)
            placeables += p
            val data = m.parentData as? PagedItem
            if (p.height > 0) {
                if (any) {
                    y += when {
                        previousHeading -> 6.dp.roundToPx()
                        data?.before != null -> data.before.roundToPx()
                        else -> gap.roundToPx()
                    }
                }
                tops[i] = y
                val text = data?.text?.layout
                if (text != null && text.lineCount > 0 && text.size.height <= p.height + 1) {
                    for (l in 0 until text.lineCount) {
                        lines += PageLine(
                            top = y + floor(text.getLineTop(l)).toInt(),
                            bottom = y + ceil(text.getLineBottom(l)).toInt(),
                            item = i,
                            char = text.getLineStart(l),
                            heading = data.heading,
                        )
                    }
                } else {
                    lines += PageLine(y, y + p.height, i, 0, data?.heading == true)
                }
                y += p.height
                previousHeading = data?.heading == true
                any = true
            } else {
                tops[i] = y
            }
        }
        state.layout(lines, height)
        layout(width, height) {
            val pages = state.pages
            val page = state.page
            val top = pages?.tops?.getOrNull(page) ?: 0
            val bottom = pages?.bottoms?.getOrNull(page) ?: height
            state.visibleHeight = bottom - top
            placeables.forEachIndexed { i, p ->
                if (p.height > 0 && tops[i] < bottom && tops[i] + p.height > top) p.place(0, tops[i] - top)
            }
        }
    }
}

/**
 * Turns pages with a swipe of at least 24 dp: to the left or upwards goes forward. Once the
 * finger moves past the touch slop the gesture is consumed early, so a button or link under
 * the finger does not also fire.
 */
suspend fun PointerInputScope.detectPageSwipes(onTurn: (forward: Boolean) -> Unit) {
    val threshold = 24.dp.toPx()
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var total = Offset.Zero
        var dragging = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            total += change.position - change.previousPosition
            if (!dragging && total.getDistance() > slop) dragging = true
            if (dragging) change.consume()
            if (!change.pressed) break
        }
        if (dragging) {
            val horizontal = abs(total.x) > abs(total.y)
            val amount = if (horizontal) total.x else total.y
            if (abs(amount) > threshold) onTurn(amount < 0)
        }
    }
}

/**
 * Scrollbar in the style of MMD's lists: filled arrows, dotted when there is no page in that
 * direction, and between them an outlined track whose thumb marks the current page.
 */
@Composable
fun PageBar(state: PagedState, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.width(40.dp).fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Arrow(up = true, enabled = state.canBack) { state.turn(false) }
        Box(
            Modifier
                .weight(1f)
                .padding(vertical = 4.dp)
                .width(8.dp)
                .border(1.dp, Ink, RoundedCornerShape(4.dp)),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val n = state.count
                if (n <= 1) return@Canvas
                val seg = size.height / n
                drawRoundRect(
                    Ink,
                    topLeft = Offset(0f, seg * state.page),
                    size = Size(size.width, seg),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )
            }
        }
        Arrow(up = false, enabled = state.canForward) { state.turn(true) }
    }
}

@Composable
private fun Arrow(up: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val description = stringResource(if (up) R.string.page_previous else R.string.page_next)
    val icon = when {
        up && enabled -> MmdR.drawable.chevron_filled_up
        up -> MmdR.drawable.chevron_dotted_up
        enabled -> MmdR.drawable.chevron_filled_down
        else -> MmdR.drawable.chevron_dotted_down
    }
    Box(
        modifier = Modifier
            .size(width = 40.dp, height = 44.dp)
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, role = Role.Button, interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
    }
}

/** The screen's handler for the volume and page keys; the last registered one wins. */
object KeyTurns {
    var target: ((forward: Boolean) -> Unit)? = null
}

@Composable
fun KeyTurnTarget(handler: (forward: Boolean) -> Unit) {
    val current by rememberUpdatedState(handler)
    DisposableEffect(Unit) {
        val target: (Boolean) -> Unit = { current(it) }
        KeyTurns.target = target
        onDispose { if (KeyTurns.target === target) KeyTurns.target = null }
    }
}
