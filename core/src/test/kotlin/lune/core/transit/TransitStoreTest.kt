package lune.core.transit

import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TransitStoreTest {
    private val file = Files.createTempDirectory("lune").resolve("transit.json").toFile()

    @Test
    fun favouritesToggleAndPersist() = runTest {
        val store = TransitStore(file)
        store.toggleFavoriteStop(StopRef("s1", "Châtelet", distanceM = 40))
        store.toggleFavoriteLine(LineStyle("B", "RER", lineId = "line:B"))
        assertTrue(store.isFavoriteStop("s1"))
        assertTrue(store.isFavoriteLine(LineStyle("B", "RER")))

        val reopened = TransitStore(file)
        assertEquals(null, reopened.prefs.value.favoriteStops.single().distanceM)
        reopened.toggleFavoriteStop(StopRef("s1", "Châtelet"))
        assertFalse(reopened.isFavoriteStop("s1"))
    }

    @Test
    fun recentsAreDedupedAndCapped() = runTest {
        val store = TransitStore(file)
        repeat(12) { store.addRecent(PlaceHit("p$it", "P$it", PlaceKind.ADDRESS, null)) }
        store.addRecent(PlaceHit("p5", "P5", PlaceKind.ADDRESS, null))
        val ids = store.prefs.value.recentPlaces.map { it.id }
        assertEquals(TransitStore.MAX_RECENTS, ids.size)
        assertEquals("p5", ids.first())
        assertEquals(1, ids.count { it == "p5" })
    }
}
