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
