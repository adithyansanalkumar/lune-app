package lune.core.store

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import lune.core.place.PlaceJson
import java.io.File

/** One value kept in a JSON file on the phone, published as a flow and written atomically. */
class JsonFileStore<T>(private val file: File, private val serializer: KSerializer<T>, default: () -> T) {
    private val mutex = Mutex()
    private val _value = MutableStateFlow(read() ?: default())
    val value: StateFlow<T> = _value.asStateFlow()

    private fun read(): T? = try {
        if (file.exists()) PlaceJson.decodeFromString(serializer, file.readText()) else null
    } catch (e: Exception) {
        null
    }

    suspend fun update(transform: (T) -> T) = mutex.withLock {
        val next = transform(_value.value)
        if (next == _value.value) return@withLock
        _value.value = next
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(PlaceJson.encodeToString(serializer, next))
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        }
    }
}
