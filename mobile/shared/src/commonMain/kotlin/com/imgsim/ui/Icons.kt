package com.imgsim.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter

/**
 * A few crisp line icons on a 24-unit grid, drawn with [color] (the tint), so we don't pull in
 * the multi-megabyte icon pack.
 */
class LineIcon(private val color: Color, private val draw: DrawScope.(Color) -> Unit) : Painter() {
    override val intrinsicSize = Size.Unspecified
    override fun DrawScope.onDraw() {
        val u = size.minDimension / 24f
        withTransform({ scale(u, u, pivot = Offset.Zero) }) { draw(color) }
    }
}

private val StrokeStyle = Stroke(width = 1.9f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)

private fun DrawScope.stroke(c: Color, p: Path) = drawPath(p, c, style = StrokeStyle)

private fun rounded(rect: Rect, r: Float, p: Path) = p.addRoundRect(RoundRect(rect, CornerRadius(r)))

fun icon(type: IconType, color: Color) = LineIcon(color) { c ->
    val p = Path()
    when (type) {
        IconType.Home -> {
            p.moveTo(3.5f, 11f); p.lineTo(12f, 3.5f); p.lineTo(20.5f, 11f)
            p.moveTo(5.5f, 9.8f); p.lineTo(5.5f, 20f); p.lineTo(18.5f, 20f); p.lineTo(18.5f, 9.8f)
            p.moveTo(10f, 20f); p.lineTo(10f, 14.5f); p.lineTo(14f, 14.5f); p.lineTo(14f, 20f)
            stroke(c, p)
        }
        IconType.Search -> {
            drawCircle(c, 6.2f, Offset(10.5f, 10.5f), style = StrokeStyle)
            p.moveTo(15.2f, 15.2f); p.lineTo(20.5f, 20.5f)
            stroke(c, p)
        }
        IconType.Grid -> {
            for ((x, y) in listOf(4f to 4f, 14f to 4f, 4f to 14f, 14f to 14f)) {
                rounded(Rect(Offset(x, y), Size(6f, 6f)), 1.4f, p)
            }
            stroke(c, p)
        }
        IconType.PhotoStack -> {
            rounded(Rect(Offset(3f, 6f), Size(15f, 13f)), 2f, p)
            p.moveTo(7f, 6f); p.lineTo(7f, 4.5f); p.lineTo(20.5f, 4.5f); p.lineTo(20.5f, 16f); p.lineTo(18f, 16f)
            p.moveTo(3.5f, 15.5f); p.lineTo(8f, 11.5f); p.lineTo(12f, 15f); p.lineTo(15f, 12.5f); p.lineTo(18f, 15.5f)
            drawCircle(c, 1.5f, Offset(8f, 9.5f))
            stroke(c, p)
        }
        IconType.Spark -> {
            p.moveTo(12f, 3f); p.lineTo(13.8f, 9.2f); p.lineTo(20f, 11f); p.lineTo(13.8f, 12.8f); p.lineTo(12f, 19f)
            p.lineTo(10.2f, 12.8f); p.lineTo(4f, 11f); p.lineTo(10.2f, 9.2f); p.close()
            p.moveTo(18.6f, 17f); p.lineTo(19.2f, 18.9f); p.lineTo(21f, 19.5f); p.lineTo(19.2f, 20.1f)
            p.lineTo(18.6f, 22f); p.lineTo(18f, 20.1f); p.lineTo(16.2f, 19.5f); p.lineTo(18f, 18.9f); p.close()
            stroke(c, p)
        }
        IconType.Back -> {
            p.moveTo(14.5f, 5f); p.lineTo(7.5f, 12f); p.lineTo(14.5f, 19f)
            stroke(c, p)
        }
        IconType.Check -> {
            p.moveTo(5f, 12.5f); p.lineTo(10f, 17.5f); p.lineTo(19f, 7f)
            stroke(c, p)
        }
        IconType.Trash -> {
            p.moveTo(4.5f, 7f); p.lineTo(19.5f, 7f)
            p.moveTo(9.5f, 7f); p.lineTo(9.5f, 4.5f); p.lineTo(14.5f, 4.5f); p.lineTo(14.5f, 7f)
            p.moveTo(6.5f, 7f); p.lineTo(7.5f, 20f); p.lineTo(16.5f, 20f); p.lineTo(17.5f, 7f)
            p.moveTo(10.5f, 10.5f); p.lineTo(10.5f, 16.5f); p.moveTo(13.5f, 10.5f); p.lineTo(13.5f, 16.5f)
            stroke(c, p)
        }
        IconType.Pause -> {
            drawRoundRect(c, Offset(7f, 5.5f), Size(3.4f, 13f), CornerRadius(1.2f))
            drawRoundRect(c, Offset(13.6f, 5.5f), Size(3.4f, 13f), CornerRadius(1.2f))
        }
        IconType.ChevronRight -> {
            p.moveTo(9.5f, 5.5f); p.lineTo(16f, 12f); p.lineTo(9.5f, 18.5f)
            stroke(c, p)
        }
        IconType.Reset -> {
            p.moveTo(5.5f, 12f); p.arcTo(Rect(Offset(5.5f, 5.5f), Size(13f, 13f)), 180f, -285f, false)
            p.moveTo(5.5f, 6.5f); p.lineTo(5.5f, 12f); p.lineTo(10.8f, 12f)
            stroke(c, p)
        }
    }
}

enum class IconType { Home, Search, Grid, PhotoStack, Spark, Back, Check, Trash, Pause, ChevronRight, Reset }
