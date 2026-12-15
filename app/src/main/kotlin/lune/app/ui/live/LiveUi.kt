package lune.app.ui.live

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import lune.app.ui.components.hhmm
import lune.app.ui.components.parseHex
import lune.core.transit.Departure
import lune.core.transit.LineStyle
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Neutral dark surfaces of the live screens, matching the map. */
object Live {
    val Base = Color(0xFF15171A)
    val Sheet = Color(0xFF1B1D21)
    val Raised = Color(0xFF24272C)
    val Text = Color(0xFFF1F2F4)
    val Muted = Color(0xFF9EA2A9)
    val Divider = Color(0xFF2C2F35)
}

/** The line's own colour (lavender when it has none). */
fun LineStyle.tint(): Color = parseHex(color, Color(0xFFB8A3F5))

/** Text drawn on the line colour: its official text colour, or black/white by contrast. */
fun LineStyle.onTint(): Color = textColor?.let { parseHex(it, Color.White) } ?: if (tint().luminance() > 0.5f) Color.Black else Color.White

/** The line colour lightened just enough to read as text on a dark background. */
fun LineStyle.readable(): Color {
    val c = tint()
    val l = c.luminance()
    return if (l >= 0.22f) c else lerp(c, Color.White, ((0.22f - l) / 0.22f * 0.55f).coerceIn(0.2f, 0.55f))
}

/** A dark row background with a touch of the line colour. */
fun LineStyle.rowTint(amount: Float = 0.14f): Color = lerp(Live.Base, tint(), amount)

fun Color.argb(): Int = toArgb()

/** "Due", "5 minutes", "22:45" or "Wednesday 00:45": how far off a departure is, the way people read it. */
data class When(val value: String, val unit: String)

fun whenOf(dep: Departure, now: LocalDateTime): When {
    val min = Duration.between(now, dep.time).toMinutes()
    return when {
        min <= 0 -> When("Due", "")
        min < 90 -> When(min.toString(), if (min == 1L) "minute" else "minutes")
        dep.time.toLocalDate() == now.toLocalDate() -> When(hhmm(dep.time), "")
        else -> When(hhmm(dep.time), dep.time.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()).replaceFirstChar { it.uppercase() })
    }
}

/** The little radio-waves mark that says a time is live (real-time), not from the timetable. */
@Composable
fun LiveSignal(color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val stroke = w * 0.13f
        val c = Offset(0f, w)
        listOf(0.42f, 0.78f).forEach { r ->
            val radius = w * r
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(c.x - radius, c.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        drawCircle(color, radius = stroke * 0.9f, center = Offset(c.x + stroke * 0.4f, c.y - stroke * 0.4f))
    }
}
