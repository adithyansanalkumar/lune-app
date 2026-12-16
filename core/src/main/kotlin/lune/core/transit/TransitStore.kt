package lune.core.transit

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import lune.core.store.JsonFileStore
import java.io.File

@Serializable
data class TransitPrefs(
    val favoriteStops: List<StopRef> = emptyList(),
    val favoriteLines: List<LineStyle> = emptyList(),
    /** Most recent first. */
    val recentPlaces: List<PlaceHit> = emptyList(),
    /** Notify about problems on [favoriteLines] at [alertTimes]. */
    val lineAlerts: Boolean = true,
    /** Minutes after midnight, sorted. Default 07:00 and 17:00. */
    val alertTimes: List<Int> = LineAlerts.DEFAULT_TIMES,
    /** Disruptions already notified, so each one is sent once. */
    val notifiedDisruptions: List<String> = emptyList(),
)

/** Favourite stops and lines, and recent journey searches. Kept on the phone only. */
class TransitStore(file: File) {
    private val store = JsonFileStore(file, TransitPrefs.serializer()) { TransitPrefs() }
    val prefs: StateFlow<TransitPrefs> = store.value

    fun isFavoriteStop(id: String) = prefs.value.favoriteStops.any { it.id == id }
    fun isFavoriteLine(line: LineStyle) = prefs.value.favoriteLines.any { it.sameLine(line) }

    suspend fun toggleFavoriteStop(stop: StopRef) = store.update { p ->
        if (p.favoriteStops.any { it.id == stop.id }) p.copy(favoriteStops = p.favoriteStops.filterNot { it.id == stop.id })
        else p.copy(favoriteStops = p.favoriteStops + stop.copy(distanceM = null))
    }

    suspend fun toggleFavoriteLine(line: LineStyle) = store.update { p ->
        if (p.favoriteLines.any { it.sameLine(line) }) p.copy(favoriteLines = p.favoriteLines.filterNot { it.sameLine(line) })
        else p.copy(favoriteLines = p.favoriteLines + line)
    }

    suspend fun setFavoriteLines(lines: List<LineStyle>) = store.update { p ->
        p.copy(favoriteLines = lines.fold(emptyList()) { acc, l -> if (acc.any { it.sameLine(l) }) acc else acc + l })
    }

    suspend fun setLineAlerts(on: Boolean) = store.update { it.copy(lineAlerts = on) }

    suspend fun setAlertTimes(times: List<Int>) = store.update { it.copy(alertTimes = LineAlerts.cleanTimes(times)) }

    /** Remembers what was notified; ids of disruptions that are over are dropped so the list stays short. */
    suspend fun markNotified(sent: Collection<String>, stillActive: Collection<String>) = store.update { p ->
        p.copy(notifiedDisruptions = (p.notifiedDisruptions.filter { it in stillActive } + sent).distinct())
    }

    suspend fun addRecent(place: PlaceHit) = store.update { p ->
        p.copy(recentPlaces = (listOf(place) + p.recentPlaces.filterNot { it.id == place.id }).take(MAX_RECENTS))
    }

    suspend fun clearRecents() = store.update { it.copy(recentPlaces = emptyList()) }

    companion object {
        const val MAX_RECENTS = 8
    }
}

/** Same line: same Navitia id when both have one, otherwise same mode and code. */
fun LineStyle.sameLine(other: LineStyle): Boolean =
    if (lineId != null && other.lineId != null) lineId == other.lineId
    else Modes.of(mode) == Modes.of(other.mode) && code.equals(other.code, ignoreCase = true)
