package lune.core.store

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import lune.core.place.Place
import lune.core.place.PlaceJson
import lune.core.place.Settings
import java.io.File

@Serializable
private data class StoreFile(val places: List<Place> = emptyList(), val settings: Settings = Settings())

/** Saved places and settings, kept in one JSON file on the phone and written atomically. */
class PlacesStore(private val file: File) {
    private val mutex = Mutex()
    private val initial: StoreFile = read()

    private val _places = MutableStateFlow(initial.places)
    private val _settings = MutableStateFlow(initial.settings)
    val places: StateFlow<List<Place>> = _places.asStateFlow()
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun read(): StoreFile = try {
        if (file.exists()) PlaceJson.decodeFromString(StoreFile.serializer(), file.readText()) else StoreFile()
    } catch (e: Exception) {
        StoreFile()
    }

    suspend fun upsert(place: Place) = mutate { list ->
        val i = list.indexOfFirst { it.id == place.id }
        if (i < 0) list + place else list.toMutableList().also { it[i] = place }
    }

    suspend fun delete(id: String) = mutate { list -> list.filterNot { it.id == id } }

    suspend fun replaceAll(places: List<Place>) = mutate { places }

    suspend fun updateSettings(transform: (Settings) -> Settings) = mutex.withLock {
        _settings.value = transform(_settings.value)
        write()
    }

    private suspend fun mutate(transform: (List<Place>) -> List<Place>) = mutex.withLock {
        _places.value = transform(_places.value)
        write()
    }

    private suspend fun write() = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(PlaceJson.encodeToString(StoreFile.serializer(), StoreFile(_places.value, _settings.value)))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
