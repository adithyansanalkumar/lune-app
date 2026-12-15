package lune.core.backup

import kotlinx.serialization.Serializable
import lune.core.place.Place
import lune.core.place.PlaceJson
import lune.core.place.Settings

@Serializable
data class BackupSettings(val backupEnabled: Boolean)

/** What goes to the cloud backup. The PRIM API key and the GitHub token are deliberately not part of it. */
@Serializable
data class BackupPayload(val schema: Int = SCHEMA, val places: List<Place>, val settings: BackupSettings) {

    fun toJson(): String = PlaceJson.encodeToString(serializer(), this)

    companion object {
        const val SCHEMA = 1

        fun from(places: List<Place>, settings: Settings): BackupPayload =
            BackupPayload(places = places, settings = BackupSettings(settings.backupEnabled))

        fun parse(json: String): BackupPayload {
            val payload = PlaceJson.decodeFromString(serializer(), json)
            require(payload.schema <= SCHEMA) { "Backup schema ${payload.schema} is newer than this app supports" }
            return payload
        }
    }
}
