package com.de5des.justmanga.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Hand-crafted minimalist monochrome line icons (1.9-2.1dp rounded strokes matching bold typography).
 * Shared geometry grammar with Just Seen; zero Material icon dependency.
 */
@Composable
fun IconSearch(color: Color, size: Dp = 19.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val sw = 2.0f * sx
        drawCircle(
            color = color,
            radius = 6.2f * sx,
            center = Offset(10.5f * sx, 10.5f * sy),
            style = Stroke(width = sw),
        )
        drawLine(
            color = color,
            start = Offset(15.3f * sx, 15.3f * sy),
            end = Offset(20.0f * sx, 20.0f * sy),
            strokeWidth = sw,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun IconList(color: Color, size: Dp = 19.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val sw = 2.0f * sx
        drawLine(color, Offset(4f * sx, 7f * sy), Offset(20f * sx, 7f * sy), sw, StrokeCap.Round)
        drawLine(color, Offset(4f * sx, 12f * sy), Offset(20f * sx, 12f * sy), sw, StrokeCap.Round)
        drawLine(color, Offset(4f * sx, 17f * sy), Offset(14f * sx, 17f * sy), sw, StrokeCap.Round)
    }
}

@Composable
fun IconGrid(color: Color, size: Dp = 19.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val sw = 1.9f * sx
        val cr = CornerRadius(1.5f * sx, 1.5f * sy)
        val rectSize = Size(6.8f * sx, 6.8f * sy)
        val stroke = Stroke(width = sw)
        drawRoundRect(color, Offset(4.0f * sx, 4.0f * sy), rectSize, cr, style = stroke)
        drawRoundRect(color, Offset(13.2f * sx, 4.0f * sy), rectSize, cr, style = stroke)
        drawRoundRect(color, Offset(4.0f * sx, 13.2f * sy), rectSize, cr, style = stroke)
        drawRoundRect(color, Offset(13.2f * sx, 13.2f * sy), rectSize, cr, style = stroke)
    }
}

@Composable
fun IconRefresh(color: Color, size: Dp = 19.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val sw = 2.0f * sx
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val topLeft = Offset(5f * sx, 5f * sy)
        val arcSize = Size(14f * sx, 14f * sy)
        drawArc(color, startAngle = -140f, sweepAngle = 128f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        drawArc(color, startAngle = 40f, sweepAngle = 128f, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
        val h1 = Path().apply {
            moveTo(16.2f * sx, 10.6f * sy)
            lineTo(19.2f * sx, 11.1f * sy)
            lineTo(19.7f * sx, 7.9f * sy)
        }
        val h2 = Path().apply {
            moveTo(7.8f * sx, 13.4f * sy)
            lineTo(4.8f * sx, 12.9f * sy)
            lineTo(4.3f * sx, 16.1f * sy)
        }
        drawPath(h1, color, style = stroke)
        drawPath(h2, color, style = stroke)
    }
}

@Composable
fun IconSettings(color: Color, size: Dp = 19.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val sw = 1.9f * sx
        drawLine(color, Offset(4f * sx, 7f * sy), Offset(20f * sx, 7f * sy), sw, StrokeCap.Round)
        drawLine(color, Offset(4f * sx, 12f * sy), Offset(20f * sx, 12f * sy), sw, StrokeCap.Round)
        drawLine(color, Offset(4f * sx, 17f * sy), Offset(20f * sx, 17f * sy), sw, StrokeCap.Round)
        val kr = CornerRadius(1.0f * sx, 1.0f * sy)
        val ks = Size(3.4f * sx, 4.4f * sy)
        drawRoundRect(color, Offset(13.0f * sx, 4.8f * sy), ks, kr)
        drawRoundRect(color, Offset(7.0f * sx, 9.8f * sy), ks, kr)
        drawRoundRect(color, Offset(14.5f * sx, 14.8f * sy), ks, kr)
    }
}

@Composable
fun IconBack(color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val path = Path().apply {
            moveTo(15f * sx, 5.5f * sy)
            lineTo(8.5f * sx, 12f * sy)
            lineTo(15f * sx, 18.5f * sy)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.1f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun IconArrowRight(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val sw = 2.0f * sx
        drawLine(color, Offset(5f * sx, 12f * sy), Offset(18f * sx, 12f * sy), sw, StrokeCap.Round)
        val head = Path().apply {
            moveTo(13f * sx, 7f * sy)
            lineTo(18.5f * sx, 12f * sy)
            lineTo(13f * sx, 17f * sy)
        }
        drawPath(
            path = head,
            color = color,
            style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun IconPrevVol(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val sw = 2.0f * sx
        drawLine(color, Offset(6.5f * sx, 6.5f * sy), Offset(6.5f * sx, 17.5f * sy), sw, StrokeCap.Round)
        val path = Path().apply {
            moveTo(17f * sx, 6.5f * sy)
            lineTo(10.8f * sx, 12f * sy)
            lineTo(17f * sx, 17.5f * sy)
        }
        drawPath(path, color = color, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun IconNextVol(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val sw = 2.0f * sx
        val path = Path().apply {
            moveTo(7f * sx, 6.5f * sy)
            lineTo(13.2f * sx, 12f * sy)
            lineTo(7f * sx, 17.5f * sy)
        }
        drawPath(path, color = color, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color, Offset(17.5f * sx, 6.5f * sy), Offset(17.5f * sx, 17.5f * sy), sw, StrokeCap.Round)
    }
}

@Composable
fun IconCheck(color: Color, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val path = Path().apply {
            moveTo(4.5f * sx, 12.5f * sy)
            lineTo(9.8f * sx, 17.8f * sy)
            lineTo(19.5f * sx, 6.8f * sy)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.1f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun IconFolder(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 24f
        val sy = this.size.height / 24f
        val path = Path().apply {
            moveTo(3.5f * sx, 6.5f * sy)
            lineTo(9.5f * sx, 6.5f * sy)
            lineTo(11.5f * sx, 8.8f * sy)
            lineTo(20.5f * sx, 8.8f * sy)
            lineTo(20.5f * sx, 18.2f * sy)
            lineTo(3.5f * sx, 18.2f * sy)
            close()
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 1.9f * sx, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun IconClose(color: Color, size: Dp = 12.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 12f
        val sy = this.size.height / 12f
        val sw = 1.9f * sx
        drawLine(color, Offset(2f * sx, 2f * sy), Offset(10f * sx, 10f * sy), sw, StrokeCap.Round)
        drawLine(color, Offset(10f * sx, 2f * sy), Offset(2f * sx, 10f * sy), sw, StrokeCap.Round)
    }
}
