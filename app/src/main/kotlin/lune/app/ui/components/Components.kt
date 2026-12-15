package lune.app.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import lune.app.ui.theme.LuneType
import lune.app.ui.theme.Night
import lune.core.transit.LineStyle
import lune.core.transit.Mode
import lune.core.transit.Modes
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Accent colours used next to the night palette for live status. */
object Tone {
    val Good = Color(0xFF7FE0B5)
    val Amber = Color(0xFFFFC870)
    val Bad = Color(0xFFFF8A9A)
    val Surface = Color(0xFF1A1436)
    val SurfaceHigh = Color(0xFF241C4A)
}

fun parseHex(hex: String?, fallback: Color): Color = try {
    if (hex == null || hex.length != 6) fallback else Color(0xFF000000 or hex.toLong(16))
} catch (e: NumberFormatException) {
    fallback
}

private val HHMM = DateTimeFormatter.ofPattern("HH:mm")
fun hhmm(t: LocalDateTime): String = HHMM.format(t)

fun durationText(seconds: Int): String {
    val m = (seconds + 59) / 60
    return if (m < 60) "$m min" else "${m / 60} h ${"%02d".format(m % 60)}"
}

/** Official line pictogram look: circle for métro, rounded square for RER/train, rectangle for bus/tram. */
@Composable
fun LineBadge(line: LineStyle, modifier: Modifier = Modifier, height: Dp = 26.dp) {
    val bg = parseHex(line.color, Night.Lavender)
    val fg = line.textColor?.let { parseHex(it, Color.White) } ?: if (bg.luminance() > 0.5f) Color.Black else Color.White
    val mode = Modes.of(line.mode)
    val shape = when (mode) {
        Mode.METRO -> CircleShape
        Mode.RER, Mode.TRAIN -> RoundedCornerShape(7.dp)
        else -> RoundedCornerShape(4.dp)
    }
    val prefix = when (mode) {
        Mode.TRAM -> if (line.code.startsWith("T", true)) "" else "T"
        else -> ""
    }
    Box(
        modifier
            .defaultMinSize(minWidth = height)
            .height(height)
            .clip(shape)
            .background(bg)
            .padding(horizontal = if (mode == Mode.METRO) 0.dp else 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            prefix + line.code.ifBlank { mode.title },
            style = LuneType.BodyStrong.copy(color = fg, fontSize = (height.value * 0.52f).sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
    }
}

/** Small mode label shown before a badge, e.g. "RER" or "BUS". */
@Composable
fun ModeTag(line: LineStyle) {
    Text(Modes.of(line.mode).title.uppercase(), style = LuneType.Label.copy(fontSize = 9.sp))
}

@Composable
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Night.Text)
            }
        }
        Column(Modifier.weight(1f).padding(start = if (onBack == null) 0.dp else 4.dp)) {
            subtitle?.let { Text(it.uppercase(), style = LuneType.Label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(title, style = if (onBack == null) LuneType.Headline else LuneType.Title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = LuneType.Label, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Text(action, style = LuneType.Small.copy(color = Night.Lilac), modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(6.dp))
        }
    }
}

/** Flat card used across the new screens: quieter than the glowing orb cards. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    highlight: Boolean = false,
    padding: PaddingValues = PaddingValues(14.dp),
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (highlight) Tone.SurfaceHigh else Tone.Surface.copy(alpha = 0.92f))
            .border(BorderStroke(1.dp, Night.Lavender.copy(alpha = if (highlight) 0.45f else 0.14f)), shape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(padding),
    ) { content() }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .clip(shape)
            .background(if (enabled) Night.Lavender else Night.Lavender.copy(alpha = 0.3f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Night.Background, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = LuneType.BodyStrong.copy(color = Night.Background))
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = Night.Lilac) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .clip(shape)
            .border(1.dp, color.copy(alpha = 0.5f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = LuneType.Small.copy(color = color, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
fun FilterChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) Night.Lavender else Color.Transparent)
            .border(1.dp, Night.Lavender.copy(alpha = if (selected) 1f else 0.35f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(text, style = LuneType.Small.copy(color = if (selected) Night.Background else Night.Text, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
fun SearchBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leading: ImageVector = Icons.Filled.Search,
    onSearch: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .clip(shape)
            .background(Tone.Surface)
            .border(1.dp, Night.Lavender.copy(alpha = 0.25f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(leading, null, tint = Night.Muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = LuneType.Body.copy(color = Night.Muted))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = LuneType.Body,
                cursorBrush = SolidColor(Night.Lilac),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Icon(
                Icons.Filled.Close, "Clear", tint = Night.Muted,
                modifier = Modifier.size(20.dp).clip(CircleShape).clickable { onValueChange("") },
            )
        }
    }
}

enum class BannerTone { INFO, WARNING, ERROR }

@Composable
fun Banner(text: String, tone: BannerTone = BannerTone.INFO, action: String? = null, modifier: Modifier = Modifier, onAction: (() -> Unit)? = null) {
    val color = when (tone) {
        BannerTone.INFO -> Night.Lilac
        BannerTone.WARNING -> Tone.Amber
        BannerTone.ERROR -> Tone.Bad
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.35f), shape)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (tone == BannerTone.INFO) Icons.Filled.Info else Icons.Filled.Warning, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = LuneType.Small.copy(color = Night.Text), modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            Spacer(Modifier.width(8.dp))
            Text(action, style = LuneType.Small.copy(color = color, fontWeight = FontWeight.SemiBold), modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(6.dp))
        }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier, text: String = "Loading live data…") {
    Row(modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), color = Night.Lavender, strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, style = LuneType.Small)
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = LuneType.BodyStrong)
        Spacer(Modifier.height(4.dp))
        Text(body, style = LuneType.Small, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** "+3 min" in amber/red, "On time" in green, or "Scheduled" when there's no real-time data. */
@Composable
fun DelayTag(delayMinutes: Int, realtime: Boolean) {
    val (text, color) = when {
        !realtime -> "Scheduled" to Night.Muted
        delayMinutes >= 5 -> "+$delayMinutes min" to Tone.Bad
        delayMinutes > 0 -> "+$delayMinutes min" to Tone.Amber
        delayMinutes < 0 -> "${delayMinutes} min" to Tone.Good
        else -> "On time" to Tone.Good
    }
    Text(text, style = LuneType.Small.copy(color = color, fontWeight = FontWeight.SemiBold, fontSize = 12.sp))
}

/** Big "4 min" / "now" countdown used on departure rows. */
@Composable
fun Countdown(minutes: Long, realtime: Boolean) {
    Row(verticalAlignment = Alignment.Bottom) {
        if (minutes <= 0) {
            Text("now", style = LuneType.Title.copy(color = if (realtime) Tone.Good else Night.Text))
        } else {
            Text(minutes.toString(), style = LuneType.Title.copy(color = if (realtime) Tone.Good else Night.Text))
            Text(" min", style = LuneType.Small.copy(fontSize = 11.sp), modifier = Modifier.padding(bottom = 3.dp))
        }
    }
}

/** Runs [block] every [intervalMs] while the screen is visible (started), and never in the background. */
@Composable
fun RepeatWhileVisible(intervalMs: Long, vararg keys: Any?, block: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current by rememberUpdatedState(block)
    LaunchedEffect(owner, *keys) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                current()
                delay(intervalMs)
            }
        }
    }
}

/** Asks for location (approximate is enough here) and reports whether it was granted. */
@Composable
fun rememberLocationRequest(onResult: (Boolean) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        onResult(result.values.any { it })
    }
    return {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) onResult(true)
        else launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
}

/** A round icon button with a soft fill, used for map controls and favourites. */
@Composable
fun RoundIcon(icon: ImageVector, description: String, onClick: () -> Unit, tint: Color = Night.Text, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Tone.Surface)
            .border(1.dp, Night.Lavender.copy(alpha = 0.3f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = tint, modifier = Modifier.size(20.dp)) }
}
