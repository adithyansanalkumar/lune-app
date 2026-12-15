package lune.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Sora
import lune.core.transit.Departure
import lune.core.transit.LineStyle
import java.time.LocalDateTime

/** One line and direction with its next departure, in the line's colours: the main row of the live screens. */
@Composable
fun LineRow(line: LineStyle, direction: String, subtitle: String, departures: List<Departure>, now: LocalDateTime, onClick: () -> Unit) {
    val dep = departures.first()
    val accent = line.readable()
    val w = whenOf(dep, now)
    Row(
        Modifier.fillMaxWidth().background(line.rowTint()).clickable(onClick = onClick)
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                line.code.ifBlank { line.label },
                style = LuneType.Big.copy(color = accent, fontSize = 40.sp, lineHeight = 42.sp, fontFamily = Sora),
                maxLines = 1,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(20.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Live.Base, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(direction, style = LuneType.BodyStrong.copy(color = accent, fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                subtitle,
                style = LuneType.Small.copy(color = Live.Muted, fontSize = 14.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Top) {
                Text(w.value, style = LuneType.Big.copy(color = accent, fontSize = if (w.value.length > 3) 26.sp else 38.sp, lineHeight = 40.sp))
                if (dep.realtime) LiveSignal(accent, Modifier.padding(start = 2.dp, top = 4.dp), 13.dp)
            }
            if (w.unit.isNotEmpty()) Text(w.unit, style = LuneType.Small.copy(color = accent, fontSize = 13.sp))
            departures.getOrNull(1)?.let { next ->
                Text("then " + whenOf(next, now).let { if (it.unit == "minutes" || it.unit == "minute") "${it.value} min" else it.value }, style = LuneType.Small.copy(color = Live.Muted, fontSize = 12.sp))
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Live.Divider))
}

