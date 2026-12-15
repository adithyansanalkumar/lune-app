package lune.core.backup

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import lune.core.store.PlacesStore

/** Where backups live (on Android: Firestore document users/{uid}/backup/main). */
interface BackupRemote {
    suspend fun read(uid: String): String?
    suspend fun write(uid: String, json: String)
}

/** Copies places to the user's backup and back. Never throws: backup must never affect trips. */
class BackupSync(
    private val store: PlacesStore,
    private val remote: BackupRemote,
    private val clock: () -> Long = System::currentTimeMillis,
    private val uid: () -> String?,
) {
    constructor(store: PlacesStore, remote: BackupRemote, uid: () -> String?) :
        this(store, remote, System::currentTimeMillis, uid)

    private val _lastBackupMs = MutableStateFlow<Long?>(null)
    val lastBackupMs: StateFlow<Long?> = _lastBackupMs.asStateFlow()

    suspend fun pushNow() {
        val id = uid() ?: return
        try {
            remote.write(id, BackupPayload.from(store.places.value, store.settings.value).toJson())
            _lastBackupMs.value = clock()
        } catch (e: Exception) {
            // Offline or not allowed: the phone's copy is still the source of truth.
        }
    }

    /** Replaces the phone's places with the backup. Returns how many were restored (0 if none). */
    suspend fun restore(): Int {
        val id = uid() ?: return 0
        return try {
            val json = remote.read(id) ?: return 0
            val payload = BackupPayload.parse(json)
            store.replaceAll(payload.places)
            payload.places.size
        } catch (e: Exception) {
            0
        }
    }
}
