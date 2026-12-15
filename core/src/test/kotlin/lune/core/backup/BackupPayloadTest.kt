package lune.core.backup

import lune.core.place.Settings
import lune.core.place.StationPlace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class BackupPayloadTest {
    private val places = listOf(StationPlace("1", "School", "S3"))

    @Test
    fun roundTripKeepsPlaces() {
        val json = BackupPayload.from(places, Settings(backupEnabled = true)).toJson()
        val back = BackupPayload.parse(json)
        assertEquals(places, back.places)
        assertEquals(true, back.settings.backupEnabled)
    }

    @Test
    fun neverContainsApiKey() {
        val json = BackupPayload.from(places, Settings(primApiKey = "secret")).toJson()
        assertFalse("secret" in json)
    }

    @Test
    fun neverContainsGithubToken() {
        val json = BackupPayload.from(places, Settings(githubToken = "ghtoken")).toJson()
        assertFalse("ghtoken" in json)
    }

    @Test
    fun rejectsNewerSchema() {
        assertFailsWith<IllegalArgumentException> {
            BackupPayload.parse("""{"schema":2,"places":[],"settings":{"backupEnabled":false}}""")
        }
    }
}
