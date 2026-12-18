package com.serigalan.kompendium.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.PathData
import androidx.compose.ui.unit.dp

/** Line icons drawn for black and white: no fills, 2 px strokes on a 24 px grid. */
object Glyphs {
    val Home = glyph {
        moveTo(3.5f, 11.5f); lineTo(12f, 4f); lineTo(20.5f, 11.5f)
        moveTo(6f, 9.5f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 9.5f)
        moveTo(10f, 20f); lineTo(10f, 14.5f); lineTo(14f, 14.5f); lineTo(14f, 20f)
    }
    val Search = glyph {
        moveTo(4f, 10.5f)
        arcToRelative(6.5f, 6.5f, 0f, true, true, 13f, 0f)
        arcToRelative(6.5f, 6.5f, 0f, true, true, -13f, 0f)
        moveTo(15.3f, 15.3f); lineTo(20.5f, 20.5f)
    }
    val Tabs = glyph {
        moveTo(8f, 7f); lineTo(8f, 4f); lineTo(20f, 4f); lineTo(20f, 16f); lineTo(17f, 16f)
        moveTo(4f, 8f); lineTo(16f, 8f); lineTo(16f, 20f); lineTo(4f, 20f); close()
    }
    val Menu = glyph {
        moveTo(4f, 6.5f); lineTo(20f, 6.5f)
        moveTo(4f, 12f); lineTo(20f, 12f)
        moveTo(4f, 17.5f); lineTo(20f, 17.5f)
    }
    val Back = glyph {
        moveTo(20f, 12f); lineTo(4.5f, 12f)
        moveTo(10.5f, 6f); lineTo(4.5f, 12f); lineTo(10.5f, 18f)
    }
    val Forward = glyph {
        moveTo(4f, 12f); lineTo(19.5f, 12f)
        moveTo(13.5f, 6f); lineTo(19.5f, 12f); lineTo(13.5f, 18f)
    }
    /** Table of contents: the article overview. */
    val Overview = glyph {
        moveTo(4.5f, 6.5f); lineTo(4.6f, 6.5f)
        moveTo(4.5f, 12f); lineTo(4.6f, 12f)
        moveTo(4.5f, 17.5f); lineTo(4.6f, 17.5f)
        moveTo(9f, 6.5f); lineTo(20f, 6.5f)
        moveTo(9f, 12f); lineTo(20f, 12f)
        moveTo(9f, 17.5f); lineTo(20f, 17.5f)
    }
    /** Arrow into a tray: save for reading offline. */
    val Download = glyph {
        moveTo(12f, 4f); lineTo(12f, 14.5f)
        moveTo(7.5f, 10f); lineTo(12f, 14.5f); lineTo(16.5f, 10f)
        moveTo(4.5f, 15f); lineTo(4.5f, 19.5f); lineTo(19.5f, 19.5f); lineTo(19.5f, 15f)
    }
    /** Check mark over a tray: saved for reading offline. */
    val Downloaded = glyph {
        moveTo(7f, 9.5f); lineTo(10.5f, 13f); lineTo(17f, 6.5f)
        moveTo(4.5f, 15f); lineTo(4.5f, 19.5f); lineTo(19.5f, 19.5f); lineTo(19.5f, 15f)
    }
    val Next = glyph {
        moveTo(9f, 5f); lineTo(16f, 12f); lineTo(9f, 19f)
    }
    /** Thin chevron at the end of a list row that opens a page. */
    val RowNext = glyph(strokeWidth = 1.5f) {
        moveTo(10f, 5f); lineTo(16f, 11.75f); lineTo(10f, 18.5f)
    }
    val Close = glyph {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }
    val Picture = glyph {
        moveTo(3f, 5f); lineTo(21f, 5f); lineTo(21f, 19f); lineTo(3f, 19f); close()
        moveTo(3f, 16.5f); lineTo(8.5f, 11f); lineTo(13f, 15.5f); lineTo(15.5f, 13f); lineTo(21f, 18f)
        moveTo(14.5f, 9f)
        arcToRelative(1.5f, 1.5f, 0f, true, true, 3f, 0f)
        arcToRelative(1.5f, 1.5f, 0f, true, true, -3f, 0f)
    }
    val Collapse = glyph {
        moveTo(5f, 15f); lineTo(12f, 8f); lineTo(19f, 15f)
    }

    private fun glyph(strokeWidth: Float = 2f, build: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(
            pathData = PathData(build),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}
