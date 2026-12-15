package lune.core.store

import kotlinx.coroutines.test.runTest
import lune.core.geo.LatLon
import lune.core.place.PinPlace
import lune.core.place.StationPlace
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlacesStoreTest {
    private val dir: File = Files.createTempDirectory("lune").toFile()
    private val file = File(dir, "places.json")

    @Test
    fun upsertSurvivesReload() = runTest {
        PlacesStore(file).upsert(StationPlace("1", "School", "S3"))
        assertEquals(listOf(StationPlace("1", "School", "S3")), PlacesStore(file).places.value)
    }

    @Test
    fun upsertReplacesSameId() = runTest {
        val store = PlacesStore(file)
        store.upsert(StationPlace("1", "School", "S3"))
        store.upsert(StationPlace("1", "School", "S3", wakeMinutes = 5))
        assertEquals(5, (store.places.value.single() as StationPlace).wakeMinutes)
    }

    @Test
    fun deleteRemoves() = runTest {
        val store = PlacesStore(file)
        store.upsert(StationPlace("1", "School", "S3"))
        store.delete("1")
        assertTrue(PlacesStore(file).places.value.isEmpty())
    }

    @Test
    fun corruptFileGivesEmpty() {
        file.writeText("{{{ not json")
        val store = PlacesStore(file)
        assertTrue(store.places.value.isEmpty())
        assertEquals(null, store.settings.value.primApiKey)
    }

    @Test
    fun replaceAllReplaces() = runTest {
        val store = PlacesStore(file)
        store.upsert(StationPlace("1", "School", "S3"))
        store.replaceAll(listOf(PinPlace("2", "Gym", LatLon(1.0, 2.0))))
        assertEquals(listOf("2"), PlacesStore(file).places.value.map { it.id })
    }

    @Test
    fun settingsPersist() = runTest {
        PlacesStore(file).updateSettings { it.copy(primApiKey = "k") }
        assertEquals("k", PlacesStore(file).settings.value.primApiKey)
    }
}
