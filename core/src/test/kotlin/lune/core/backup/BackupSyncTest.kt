package lune.core.backup

import kotlinx.coroutines.test.runTest
import lune.core.place.PinPlace
import lune.core.place.StationPlace
import lune.core.store.PlacesStore
import lune.core.geo.LatLon
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeRemote(var stored: String? = null, val failing: Boolean = false) : BackupRemote {
    val writes = mutableListOf<Pair<String, String>>()
    override suspend fun read(uid: String): String? = stored
    override suspend fun write(uid: String, json: String) {
        if (failing) error("network down")
        writes += uid to json
        stored = json
    }
}

class BackupSyncTest {
    private val store = PlacesStore(File(Files.createTempDirectory("lune").toFile(), "places.json"))

    @Test
    fun signedOutWritesNothing() = runTest {
        val remote = FakeRemote()
        BackupSync(store, remote) { null }.pushNow()
        assertTrue(remote.writes.isEmpty())
    }

    @Test
    fun signedInWritesWithoutApiKey() = runTest {
        store.upsert(StationPlace("1", "School", "S3"))
        store.updateSettings { it.copy(primApiKey = "secret-key") }
        val remote = FakeRemote()
        BackupSync(store, remote) { "uid1" }.pushNow()
        val (uid, json) = remote.writes.single()
        assertEquals("uid1", uid)
        assertFalse("secret-key" in json)
        assertEquals(listOf("1"), BackupPayload.parse(json).places.map { it.id })
    }

    @Test
    fun failingRemoteDoesNotThrow() = runTest {
        BackupSync(store, FakeRemote(failing = true)) { "uid1" }.pushNow()
    }

    @Test
    fun restoreReplacesLocalPlaces() = runTest {
        store.upsert(StationPlace("old", "Old", "S1"))
        val payload = BackupPayload.from(listOf(PinPlace("2", "Gym", LatLon(1.0, 2.0)), StationPlace("3", "Work", "S5")), lune.core.place.Settings())
        val count = BackupSync(store, FakeRemote(payload.toJson())) { "uid1" }.restore()
        assertEquals(2, count)
        assertEquals(listOf("2", "3"), store.places.value.map { it.id })
    }

    @Test
    fun restoreWithNothingKeepsLocal() = runTest {
        store.upsert(StationPlace("old", "Old", "S1"))
        assertEquals(0, BackupSync(store, FakeRemote(null)) { "uid1" }.restore())
        assertEquals(listOf("old"), store.places.value.map { it.id })
    }

    @Test
    fun lastBackupTimeRecorded() = runTest {
        val sync = BackupSync(store, FakeRemote(), uid = { "u" }, clock = { 42L })
        assertNull(sync.lastBackupMs.value)
        sync.pushNow()
        assertEquals(42L, sync.lastBackupMs.value)
    }
}
