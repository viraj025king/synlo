package com.synlo.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun BrandHexBadge(sizeDp: Int = 38) {
    val palette = SynloTheme.colors
    val shape = RoundedCornerShape((sizeDp * 0.34f).dp)
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(palette.brandGradient)
            .border(1.dp, palette.lightCatcherBorder, shape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size((sizeDp * 0.56f).dp)) {
            val w = size.width
            val h = size.height
            val hex = Path().apply {
                moveTo(w * 0.5f, h * 0.08f)
                lineTo(w * 0.9f, h * 0.3f)
                lineTo(w * 0.9f, h * 0.7f)
                lineTo(w * 0.5f, h * 0.92f)
                lineTo(w * 0.1f, h * 0.7f)
                lineTo(w * 0.1f, h * 0.3f)
                close()
            }
            drawPath(
                hex,
                color = palette.onAccent,
                style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round)
            )
            drawCircle(
                color = palette.onAccent,
                radius = w * 0.14f,
                center = Offset(w * 0.5f, h * 0.5f)
            )
        }
    }
}

@Composable
fun SettingsGearIcon(tint: Color = SynloTheme.colors.textSecondary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        val innerR = this.size.minDimension * 0.17f
        val outerR = this.size.minDimension * 0.31f
        val toothStart = this.size.minDimension * 0.33f
        val toothEnd = this.size.minDimension * 0.44f
        drawCircle(color = tint, radius = outerR, center = Offset(cx, cy), style = Stroke(width = 1.9.dp.toPx()))
        drawCircle(color = tint, radius = innerR, center = Offset(cx, cy), style = Stroke(width = 1.6.dp.toPx()))
        for (i in 0 until 8) {
            val angle = Math.toRadians((i * 45).toDouble())
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            drawLine(
                color = tint,
                start = Offset(cx + cosA * toothStart, cy + sinA * toothStart),
                end = Offset(cx + cosA * toothEnd, cy + sinA * toothEnd),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun PlusIcon(tint: Color = SynloTheme.colors.onAccent, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        val r = this.size.minDimension * 0.34f
        drawLine(tint, Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = 2.1.dp.toPx(), cap = StrokeCap.Round)
        drawLine(tint, Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = 2.1.dp.toPx(), cap = StrokeCap.Round)
    }
}

@Composable
fun GhostMaskIcon(tint: Color = SynloTheme.colors.accentTertiary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val dome = Path().apply {
            moveTo(w * 0.22f, h * 0.84f)
            lineTo(w * 0.22f, h * 0.45f)
            quadraticTo(w * 0.22f, h * 0.14f, w * 0.5f, h * 0.14f)
            quadraticTo(w * 0.78f, h * 0.14f, w * 0.78f, h * 0.45f)
            lineTo(w * 0.78f, h * 0.84f)
            lineTo(w * 0.64f, h * 0.72f)
            lineTo(w * 0.5f, h * 0.84f)
            lineTo(w * 0.36f, h * 0.72f)
            close()
        }
        drawPath(dome, color = tint, style = Stroke(width = 1.7.dp.toPx(), join = StrokeJoin.Round))
        drawCircle(tint, radius = w * 0.06f, center = Offset(w * 0.4f, h * 0.46f))
        drawCircle(tint, radius = w * 0.06f, center = Offset(w * 0.6f, h * 0.46f))
    }
}

@Composable
fun SearchIcon(tint: Color = SynloTheme.colors.textMuted, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val r = this.size.minDimension * 0.31f
        val c = Offset(this.size.width * 0.44f, this.size.height * 0.44f)
        drawCircle(tint, radius = r, center = c, style = Stroke(width = 1.8.dp.toPx()))
        drawLine(
            color = tint,
            start = Offset(c.x + r * 0.72f, c.y + r * 0.72f),
            end = Offset(this.size.width * 0.86f, this.size.height * 0.86f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun BackArrowIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawLine(tint, Offset(w * 0.82f, h * 0.5f), Offset(w * 0.2f, h * 0.5f), 2.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.45f, h * 0.24f), Offset(w * 0.18f, h * 0.5f), 2.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.45f, h * 0.76f), Offset(w * 0.18f, h * 0.5f), 2.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun SendArrowIcon(tint: Color = Color.White, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.16f, h * 0.18f)
            lineTo(w * 0.88f, h * 0.5f)
            lineTo(w * 0.16f, h * 0.82f)
            lineTo(w * 0.28f, h * 0.5f)
            close()
        }
        drawPath(path, color = tint)
    }
}

@Composable
fun PhotoIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val pad = w * 0.12f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(w - pad * 2f, h - pad * 2f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = Stroke(width = 1.8.dp.toPx())
        )
        drawCircle(color = tint, radius = w * 0.08f, center = Offset(w * 0.36f, h * 0.36f))
        val mountain = Path().apply {
            moveTo(pad + 2f, h - pad - 2f)
            lineTo(w * 0.44f, h * 0.54f)
            lineTo(w * 0.64f, h * 0.72f)
            lineTo(w * 0.78f, h * 0.58f)
            lineTo(w - pad - 2f, h - pad - 2f)
            close()
        }
        drawPath(mountain, color = tint.copy(alpha = 0.85f))
    }
}

@Composable
fun PhoneIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val receiver = Path().apply {
            moveTo(w * 0.24f, h * 0.18f)
            lineTo(w * 0.39f, h * 0.18f)
            lineTo(w * 0.45f, h * 0.36f)
            lineTo(w * 0.34f, h * 0.46f)
            quadraticTo(w * 0.42f, h * 0.60f, w * 0.54f, h * 0.66f)
            lineTo(w * 0.64f, h * 0.55f)
            lineTo(w * 0.82f, h * 0.61f)
            lineTo(w * 0.82f, h * 0.76f)
            quadraticTo(w * 0.82f, h * 0.85f, w * 0.70f, h * 0.84f)
            quadraticTo(w * 0.20f, h * 0.78f, w * 0.16f, h * 0.28f)
            quadraticTo(w * 0.16f, h * 0.18f, w * 0.24f, h * 0.18f)
            close()
        }
        drawPath(
            receiver,
            color = tint,
            style = Stroke(width = 1.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun VideoCameraIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.1f, h * 0.26f),
            size = Size(w * 0.54f, h * 0.48f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = Stroke(width = 1.85.dp.toPx(), join = StrokeJoin.Round)
        )
        val lens = Path().apply {
            moveTo(w * 0.66f, h * 0.42f)
            lineTo(w * 0.9f, h * 0.27f)
            lineTo(w * 0.9f, h * 0.73f)
            lineTo(w * 0.66f, h * 0.58f)
            close()
        }
        drawPath(
            lens,
            color = tint,
            style = Stroke(width = 1.85.dp.toPx(), join = StrokeJoin.Round)
        )
    }
}

@Composable
fun MicIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.36f, h * 0.12f),
            size = Size(w * 0.28f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = stroke
        )
        drawArc(
            color = tint,
            startAngle = 15f,
            sweepAngle = 150f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.28f),
            size = Size(w * 0.56f, h * 0.42f),
            style = stroke
        )
        drawLine(tint, Offset(w * 0.5f, h * 0.70f), Offset(w * 0.5f, h * 0.88f), 1.85.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.34f, h * 0.88f), Offset(w * 0.66f, h * 0.88f), 1.85.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun MicOffIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.36f, h * 0.12f),
            size = Size(w * 0.28f, h * 0.42f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = stroke
        )
        drawArc(
            color = tint,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.28f),
            size = Size(w * 0.56f, h * 0.40f),
            style = stroke
        )
        drawLine(tint, Offset(w * 0.5f, h * 0.69f), Offset(w * 0.5f, h * 0.87f), 1.85.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.16f, h * 0.16f), Offset(w * 0.84f, h * 0.84f), 2.1.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun SpeakerIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cone = Path().apply {
            moveTo(w * 0.14f, h * 0.38f)
            lineTo(w * 0.34f, h * 0.38f)
            lineTo(w * 0.56f, h * 0.18f)
            lineTo(w * 0.56f, h * 0.82f)
            lineTo(w * 0.34f, h * 0.62f)
            lineTo(w * 0.14f, h * 0.62f)
            close()
        }
        drawPath(cone, color = tint, style = Stroke(width = 1.8.dp.toPx(), join = StrokeJoin.Round))
        drawArc(
            color = tint,
            startAngle = -52f,
            sweepAngle = 104f,
            useCenter = false,
            topLeft = Offset(w * 0.50f, h * 0.30f),
            size = Size(w * 0.24f, h * 0.40f),
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        )
        drawArc(
            color = tint,
            startAngle = -55f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(w * 0.54f, h * 0.18f),
            size = Size(w * 0.34f, h * 0.64f),
            style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun CameraFlipIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = tint,
            startAngle = 200f,
            sweepAngle = 135f,
            useCenter = false,
            topLeft = Offset(w * 0.16f, h * 0.16f),
            size = Size(w * 0.68f, h * 0.68f),
            style = stroke
        )
        drawArc(
            color = tint,
            startAngle = 20f,
            sweepAngle = 135f,
            useCenter = false,
            topLeft = Offset(w * 0.16f, h * 0.16f),
            size = Size(w * 0.68f, h * 0.68f),
            style = stroke
        )
        drawLine(tint, Offset(w * 0.72f, h * 0.18f), Offset(w * 0.78f, h * 0.34f), 1.9.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.60f, h * 0.31f), Offset(w * 0.78f, h * 0.34f), 1.9.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.28f, h * 0.82f), Offset(w * 0.22f, h * 0.66f), 1.9.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.40f, h * 0.69f), Offset(w * 0.22f, h * 0.66f), 1.9.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun TrashIcon(tint: Color = SynloTheme.colors.dangerSoft, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = 1.8.dp.toPx()
        drawLine(tint, Offset(w * 0.18f, h * 0.26f), Offset(w * 0.82f, h * 0.26f), strokeW, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.38f, h * 0.15f), Offset(w * 0.62f, h * 0.15f), strokeW, StrokeCap.Round)
        val body = Path().apply {
            moveTo(w * 0.26f, h * 0.26f)
            lineTo(w * 0.31f, h * 0.84f)
            lineTo(w * 0.69f, h * 0.84f)
            lineTo(w * 0.74f, h * 0.26f)
        }
        drawPath(body, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.44f, h * 0.42f), Offset(w * 0.45f, h * 0.70f), 1.5.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.56f, h * 0.42f), Offset(w * 0.55f, h * 0.70f), 1.5.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun CloseIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val p = this.size.minDimension * 0.24f
        val end = this.size.minDimension - p
        drawLine(tint, Offset(p, p), Offset(end, end), 2.1.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(end, p), Offset(p, end), 2.1.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun CheckIcon(tint: Color = SynloTheme.colors.onAccent, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.18f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.76f)
            lineTo(w * 0.84f, h * 0.24f)
        }
        drawPath(path, color = tint, style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun ChevronDownIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.36f)
            lineTo(w * 0.5f, h * 0.68f)
            lineTo(w * 0.78f, h * 0.36f)
        }
        drawPath(path, color = tint, style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun ReplyArrowIcon(tint: Color = SynloTheme.colors.accentTertiary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.42f, h * 0.22f)
            lineTo(w * 0.16f, h * 0.46f)
            lineTo(w * 0.42f, h * 0.70f)
        }
        drawPath(path, color = tint, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val curve = Path().apply {
            moveTo(w * 0.18f, h * 0.46f)
            lineTo(w * 0.60f, h * 0.46f)
            quadraticTo(w * 0.84f, h * 0.46f, w * 0.84f, h * 0.78f)
        }
        drawPath(curve, color = tint, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun CopyIcon(tint: Color = SynloTheme.colors.textSecondary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.7.dp.toPx(), join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.30f, h * 0.14f),
            size = Size(w * 0.54f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke
        )
        val back = Path().apply {
            moveTo(w * 0.62f, h * 0.86f)
            lineTo(w * 0.18f, h * 0.86f)
            lineTo(w * 0.18f, h * 0.34f)
        }
        drawPath(back, color = tint, style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun LockShieldIcon(tint: Color = SynloTheme.colors.emeraldLive, size: Dp = 14.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.20f, h * 0.44f),
            size = Size(w * 0.60f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = Stroke(width = 1.65.dp.toPx(), join = StrokeJoin.Round)
        )
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.30f, h * 0.12f),
            size = Size(w * 0.40f, h * 0.44f),
            style = Stroke(width = 1.65.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun PlayIcon(tint: Color = Color.White, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val tri = Path().apply {
            moveTo(w * 0.28f, h * 0.18f)
            lineTo(w * 0.84f, h * 0.50f)
            lineTo(w * 0.28f, h * 0.82f)
            close()
        }
        drawPath(tri, color = tint)
    }
}

@Composable
fun PauseIcon(tint: Color = Color.White, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val barW = w * 0.18f
        drawRoundRect(tint, Offset(w * 0.25f, h * 0.20f), Size(barW, h * 0.60f), CornerRadius(3f, 3f))
        drawRoundRect(tint, Offset(w * 0.57f, h * 0.20f), Size(barW, h * 0.60f), CornerRadius(3f, 3f))
    }
}

@Composable
fun DownloadIcon(tint: Color = SynloTheme.colors.onAccent, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.9.dp.toPx()
        drawLine(tint, Offset(w * 0.5f, h * 0.14f), Offset(w * 0.5f, h * 0.66f), sw, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.30f, h * 0.48f), Offset(w * 0.5f, h * 0.68f), sw, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.70f, h * 0.48f), Offset(w * 0.5f, h * 0.68f), sw, StrokeCap.Round)
        val tray = Path().apply {
            moveTo(w * 0.18f, h * 0.72f)
            lineTo(w * 0.18f, h * 0.86f)
            lineTo(w * 0.82f, h * 0.86f)
            lineTo(w * 0.82f, h * 0.72f)
        }
        drawPath(tray, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PaletteIcon(tint: Color = SynloTheme.colors.accentTertiary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        drawCircle(tint, radius = this.size.minDimension * 0.38f, center = Offset(cx, cy), style = Stroke(width = 1.8.dp.toPx()))
        drawCircle(tint, radius = this.size.minDimension * 0.08f, center = Offset(cx - this.size.width * 0.14f, cy - this.size.height * 0.06f))
        drawCircle(tint, radius = this.size.minDimension * 0.08f, center = Offset(cx + this.size.width * 0.12f, cy - this.size.height * 0.10f))
        drawCircle(tint, radius = this.size.minDimension * 0.08f, center = Offset(cx + this.size.width * 0.04f, cy + this.size.height * 0.14f))
    }
}

@Composable
fun SparkleIcon(tint: Color = SynloTheme.colors.accentTertiary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val star = Path().apply {
            moveTo(w * 0.5f, h * 0.08f)
            lineTo(w * 0.60f, h * 0.40f)
            lineTo(w * 0.92f, h * 0.50f)
            lineTo(w * 0.60f, h * 0.60f)
            lineTo(w * 0.50f, h * 0.92f)
            lineTo(w * 0.40f, h * 0.60f)
            lineTo(w * 0.08f, h * 0.50f)
            lineTo(w * 0.40f, h * 0.40f)
            close()
        }
        drawPath(star, color = tint)
    }
}

@Composable
fun CameraOffIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.1f, h * 0.26f),
            size = Size(w * 0.56f, h * 0.48f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke
        )
        val lens = Path().apply {
            moveTo(w * 0.66f, h * 0.42f)
            lineTo(w * 0.9f, h * 0.27f)
            lineTo(w * 0.9f, h * 0.73f)
            lineTo(w * 0.66f, h * 0.58f)
            close()
        }
        drawPath(lens, color = tint, style = stroke)
        drawLine(tint, Offset(w * 0.14f, h * 0.16f), Offset(w * 0.86f, h * 0.84f), 2.1.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun TimerIcon(tint: Color = SynloTheme.colors.textSecondary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.75.dp.toPx()
        drawCircle(
            color = tint,
            radius = this.size.minDimension * 0.34f,
            center = Offset(w * 0.5f, h * 0.56f),
            style = Stroke(width = sw)
        )
        drawLine(tint, Offset(w * 0.40f, h * 0.13f), Offset(w * 0.60f, h * 0.13f), sw, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.50f, h * 0.56f), Offset(w * 0.50f, h * 0.38f), sw, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.50f, h * 0.56f), Offset(w * 0.64f, h * 0.56f), sw, StrokeCap.Round)
    }
}

@Composable
fun PinIcon(tint: Color = SynloTheme.colors.accentTertiary, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.7.dp.toPx()
        val head = Path().apply {
            moveTo(w * 0.32f, h * 0.16f)
            lineTo(w * 0.68f, h * 0.16f)
            lineTo(w * 0.62f, h * 0.48f)
            lineTo(w * 0.78f, h * 0.60f)
            lineTo(w * 0.22f, h * 0.60f)
            lineTo(w * 0.38f, h * 0.48f)
            close()
        }
        drawPath(head, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.50f, h * 0.60f), Offset(w * 0.50f, h * 0.90f), sw, StrokeCap.Round)
    }
}

@Composable
fun EditIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.75.dp.toPx()
        val pen = Path().apply {
            moveTo(w * 0.18f, h * 0.82f)
            lineTo(w * 0.24f, h * 0.60f)
            lineTo(w * 0.68f, h * 0.16f)
            lineTo(w * 0.84f, h * 0.32f)
            lineTo(w * 0.40f, h * 0.76f)
            close()
        }
        drawPath(pen, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
    }
}

@Composable
fun ForwardIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.9.dp.toPx()
        val arrow = Path().apply {
            moveTo(w * 0.58f, h * 0.22f)
            lineTo(w * 0.84f, h * 0.46f)
            lineTo(w * 0.58f, h * 0.70f)
        }
        drawPath(arrow, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val curve = Path().apply {
            moveTo(w * 0.82f, h * 0.46f)
            lineTo(w * 0.40f, h * 0.46f)
            quadraticTo(w * 0.16f, h * 0.46f, w * 0.16f, h * 0.78f)
        }
        drawPath(curve, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round))
    }
}

@Composable
fun QrCodeIcon(tint: Color = SynloTheme.colors.accentTertiary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.65.dp.toPx()
        drawRect(tint, Offset(w * 0.14f, h * 0.14f), Size(w * 0.28f, h * 0.28f), style = Stroke(sw))
        drawRect(tint, Offset(w * 0.58f, h * 0.14f), Size(w * 0.28f, h * 0.28f), style = Stroke(sw))
        drawRect(tint, Offset(w * 0.14f, h * 0.58f), Size(w * 0.28f, h * 0.28f), style = Stroke(sw))
        drawRect(tint, Offset(w * 0.58f, h * 0.58f), Size(w * 0.12f, h * 0.12f))
        drawRect(tint, Offset(w * 0.74f, h * 0.74f), Size(w * 0.12f, h * 0.12f))
    }
}

@Composable
fun GroupIcon(tint: Color = SynloTheme.colors.textPrimary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.75.dp.toPx()
        drawCircle(tint, radius = this.size.minDimension * 0.16f, center = Offset(w * 0.38f, h * 0.34f), style = Stroke(sw))
        drawCircle(tint, radius = this.size.minDimension * 0.13f, center = Offset(w * 0.68f, h * 0.37f), style = Stroke(sw))
        val arc1 = Path().apply {
            moveTo(w * 0.14f, h * 0.80f)
            quadraticTo(w * 0.38f, h * 0.55f, w * 0.62f, h * 0.80f)
        }
        drawPath(arc1, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round))
        val arc2 = Path().apply {
            moveTo(w * 0.56f, h * 0.78f)
            quadraticTo(w * 0.70f, h * 0.58f, w * 0.86f, h * 0.78f)
        }
        drawPath(arc2, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round))
    }
}

@Composable
fun EyeIcon(tint: Color = SynloTheme.colors.accentTertiary, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.7.dp.toPx()
        val p = Path().apply {
            moveTo(w * 0.10f, h * 0.50f)
            quadraticTo(w * 0.50f, h * 0.16f, w * 0.90f, h * 0.50f)
            quadraticTo(w * 0.50f, h * 0.84f, w * 0.10f, h * 0.50f)
            close()
        }
        drawPath(p, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
        drawCircle(tint, radius = this.size.minDimension * 0.13f, center = Offset(w * 0.50f, h * 0.50f))
    }
}

@Composable
fun BellOffIcon(tint: Color = SynloTheme.colors.textMuted, size: Dp = 14.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.65.dp.toPx()
        val bell = Path().apply {
            moveTo(w * 0.24f, h * 0.66f)
            lineTo(w * 0.76f, h * 0.66f)
            lineTo(w * 0.68f, h * 0.34f)
            quadraticTo(w * 0.50f, h * 0.14f, w * 0.32f, h * 0.34f)
            close()
        }
        drawPath(bell, color = tint, style = Stroke(width = sw, join = StrokeJoin.Round))
        drawLine(tint, Offset(w * 0.16f, h * 0.16f), Offset(w * 0.84f, h * 0.84f), 1.9.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun ArchiveIcon(tint: Color = SynloTheme.colors.textSecondary, size: Dp = 15.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.7.dp.toPx()
        drawRoundRect(tint, Offset(w * 0.14f, h * 0.16f), Size(w * 0.72f, h * 0.20f), CornerRadius(3f, 3f), style = Stroke(sw))
        drawRoundRect(tint, Offset(w * 0.18f, h * 0.36f), Size(w * 0.64f, h * 0.48f), CornerRadius(3f, 3f), style = Stroke(sw))
        drawLine(tint, Offset(w * 0.38f, h * 0.56f), Offset(w * 0.62f, h * 0.56f), sw, StrokeCap.Round)
    }
}

@Composable
fun FingerprintIcon(tint: Color = SynloTheme.colors.accentTertiary, size: Dp = 16.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.6.dp.toPx()
        drawArc(tint, 200f, 140f, false, Offset(w * 0.16f, h * 0.14f), Size(w * 0.68f, h * 0.72f), style = Stroke(sw, cap = StrokeCap.Round))
        drawArc(tint, 195f, 165f, false, Offset(w * 0.28f, h * 0.26f), Size(w * 0.44f, h * 0.52f), style = Stroke(sw, cap = StrokeCap.Round))
        drawLine(tint, Offset(w * 0.50f, h * 0.42f), Offset(w * 0.50f, h * 0.84f), sw, StrokeCap.Round)
    }
}
