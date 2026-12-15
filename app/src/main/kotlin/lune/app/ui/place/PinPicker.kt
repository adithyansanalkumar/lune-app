package lune.app.ui.place

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import lune.app.ui.map.LuneMap
import lune.app.ui.map.MapDot
import lune.app.ui.map.MapScene
import lune.app.ui.map.PARIS_CENTER
import lune.core.geo.LatLon

/** Map where a tap drops the pin. */
@Composable
fun PinPicker(pin: LatLon?, onPick: (LatLon) -> Unit, modifier: Modifier = Modifier) {
    val pick by rememberUpdatedState(onPick)
    var scene by remember { mutableStateOf<MapScene?>(null) }
    val start = remember { pin }
    LuneMap(modifier, center = start ?: PARIS_CENTER, zoom = if (start == null) 11.0 else 15.0, compassTopDp = 12) { m ->
        m.dots("pin", emptyList(), radius = 9f, stroke = 3f)
        m.onTap = { pick(it) }
        scene = m
    }
    LaunchedEffect(scene, pin) {
        scene?.dots("pin", listOfNotNull(pin?.let { MapDot(it, "pin", color = 0xFFB8A3F5.toInt()) }), radius = 9f)
    }
}
