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
import com.de5des.justmanga.ui.theme.JustMangaTokens

/**
 * Custom razor-sharp geometric icons with square caps & miter joins echoing Eye-3 blade aesthetic.
 * Zero dependency on bloated Material icon packs.
 */

@Composable
fun IconSlashMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = 10.dp, height = 20.dp)) {
        val sx = size.width / 10f
        val sy = size.height / 20f
        val p = Path().apply {
            moveTo(8.5f * sx, 1.5f * sy)
            lineTo(1.5f * sx, 18.5f * sy)
            lineTo(3.4f * sx, 18.5f * sy)
            lineTo(10.0f * sx, 1.5f * sy)
            close()
        }
        drawPath(p, color = JustMangaTokens.Crimson)
    }
}

@Composable
fun IconSearch(color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val stroke = Stroke(width = 1.9f * u, cap = StrokeCap.Square)
        drawCircle(
            color = color,
            radius = 6.5f * u,
            center = Offset(10.5f * u, 10.5f * u),
            style = stroke,
        )
        drawLine(
            color = color,
            start = Offset(15.5f * u, 15.5f * u),
            end = Offset(20.5f * u, 20.5f * u),
            strokeWidth = 1.9f * u,
            cap = StrokeCap.Square,
        )
    }
}

@Composable
fun IconClose(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val sw = 1.9f * u
        drawLine(color, Offset(6f * u, 6f * u), Offset(18f * u, 18f * u), sw, StrokeCap.Square)
        drawLine(color, Offset(18f * u, 6f * u), Offset(6f * u, 18f * u), sw, StrokeCap.Square)
    }
}

@Composable
fun IconSettings(color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val sw = 1.7f * u
        drawLine(color, Offset(4f * u, 6.5f * u), Offset(20f * u, 6.5f * u), sw, StrokeCap.Square)
        drawLine(color, Offset(4f * u, 12f * u), Offset(20f * u, 12f * u), sw, StrokeCap.Square)
        drawLine(color, Offset(4f * u, 17.5f * u), Offset(20f * u, 17.5f * u), sw, StrokeCap.Square)
        val r = CornerRadius(0.5f * u, 0.5f * u)
        drawRoundRect(color, Offset(13f * u, 4.3f * u), Size(3.4f * u, 4.4f * u), r)
        drawRoundRect(color, Offset(7f * u, 9.8f * u), Size(3.4f * u, 4.4f * u), r)
        drawRoundRect(color, Offset(14.5f * u, 15.3f * u), Size(3.4f * u, 4.4f * u), r)
    }
}

@Composable
fun IconBack(color: Color, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val p = Path().apply {
            moveTo(15f * u, 5.5f * u)
            lineTo(8f * u, 12f * u)
            lineTo(15f * u, 18.5f * u)
        }
        drawPath(
            path = p,
            color = color,
            style = Stroke(width = 2.0f * u, cap = StrokeCap.Square, join = StrokeJoin.Miter),
        )
    }
}

@Composable
fun IconArrowRight(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val sw = 1.8f * u
        drawLine(color, Offset(5f * u, 12f * u), Offset(18f * u, 12f * u), sw, StrokeCap.Square)
        val p = Path().apply {
            moveTo(13f * u, 7f * u)
            lineTo(18.5f * u, 12f * u)
            lineTo(13f * u, 17f * u)
        }
        drawPath(p, color = color, style = Stroke(width = sw, cap = StrokeCap.Square, join = StrokeJoin.Miter))
    }
}

@Composable
fun IconPrevVol(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val sw = 1.9f * u
        drawLine(color, Offset(6f * u, 6.5f * u), Offset(6f * u, 17.5f * u), sw, StrokeCap.Square)
        val p = Path().apply {
            moveTo(17f * u, 6.5f * u)
            lineTo(10.5f * u, 12f * u)
            lineTo(17f * u, 17.5f * u)
        }
        drawPath(p, color = color, style = Stroke(width = sw, cap = StrokeCap.Square, join = StrokeJoin.Miter))
    }
}

@Composable
fun IconNextVol(color: Color, size: Dp = 18.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val sw = 1.9f * u
        val p = Path().apply {
            moveTo(7f * u, 6.5f * u)
            lineTo(13.5f * u, 12f * u)
            lineTo(7f * u, 17.5f * u)
        }
        drawPath(p, color = color, style = Stroke(width = sw, cap = StrokeCap.Square, join = StrokeJoin.Miter))
        drawLine(color, Offset(18f * u, 6.5f * u), Offset(18f * u, 17.5f * u), sw, StrokeCap.Square)
    }
}

@Composable
fun IconCheck(color: Color, size: Dp = 13.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val p = Path().apply {
            moveTo(4.5f * u, 12.5f * u)
            lineTo(9.8f * u, 17.8f * u)
            lineTo(19.5f * u, 6.8f * u)
        }
        drawPath(
            path = p,
            color = color,
            style = Stroke(width = 2.2f * u, cap = StrokeCap.Square, join = StrokeJoin.Miter),
        )
    }
}

@Composable
fun IconSyncMeta(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val sw = 1.8f * u
        val stroke = Stroke(width = sw, cap = StrokeCap.Square, join = StrokeJoin.Miter)
        val arcTopLeft = Offset(5f * u, 5f * u)
        val arcSize = Size(14f * u, 14f * u)
        drawArc(color, startAngle = -140f, sweepAngle = 130f, useCenter = false, topLeft = arcTopLeft, size = arcSize, style = stroke)
        drawArc(color, startAngle = 40f, sweepAngle = 130f, useCenter = false, topLeft = arcTopLeft, size = arcSize, style = stroke)
        val h1 = Path().apply {
            moveTo(16.2f * u, 11f * u)
            lineTo(19.4f * u, 11.4f * u)
            lineTo(19.8f * u, 8f * u)
        }
        val h2 = Path().apply {
            moveTo(7.8f * u, 13f * u)
            lineTo(4.6f * u, 12.6f * u)
            lineTo(4.2f * u, 16f * u)
        }
        drawPath(h1, color, style = stroke)
        drawPath(h2, color, style = stroke)
    }
}

@Composable
fun IconFolder(color: Color, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val u = this.size.width / 24f
        val p = Path().apply {
            moveTo(3.5f * u, 6.5f * u)
            lineTo(9.5f * u, 6.5f * u)
            lineTo(11.5f * u, 8.8f * u)
            lineTo(20.5f * u, 8.8f * u)
            lineTo(20.5f * u, 18.2f * u)
            lineTo(3.5f * u, 18.2f * u)
            close()
        }
        drawPath(
            path = p,
            color = color,
            style = Stroke(width = 1.8f * u, cap = StrokeCap.Square, join = StrokeJoin.Miter),
        )
    }
}

@Composable
fun IconTankobonEmpty(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(width = 56.dp, height = 68.dp)) {
        val sx = size.width / 56f
        val sy = size.height / 68f
        drawRoundRect(
            color = JustMangaTokens.PaperWhite.copy(alpha = 0.32f),
            topLeft = Offset(6f * sx, 4f * sy),
            size = Size(44f * sx, 60f * sy),
            cornerRadius = CornerRadius(2f * sx, 2f * sy),
            style = Stroke(width = 1.6f * sx),
        )
        drawLine(
            color = JustMangaTokens.PaperWhite.copy(alpha = 0.18f),
            start = Offset(13f * sx, 4f * sy),
            end = Offset(13f * sx, 64f * sy),
            strokeWidth = 1.2f * sx,
        )
        drawLine(
            color = JustMangaTokens.PaperWhite.copy(alpha = 0.16f),
            start = Offset(19f * sx, 26f * sy),
            end = Offset(44f * sx, 26f * sy),
            strokeWidth = 1.2f * sx,
        )
        val slash = Path().apply {
            moveTo(42f * sx, 13f * sy)
            lineTo(20f * sx, 52f * sy)
            lineTo(23f * sx, 52f * sy)
            lineTo(45f * sx, 13f * sy)
            close()
        }
        drawPath(slash, color = JustMangaTokens.Crimson)
    }
}
