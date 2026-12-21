package io.github.thejohnd0e.fotolan.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Buffer

/**
 * DataStore for JVM tests. The Android file storage replaces files with renameTo, which fails on a
 * Windows JVM. [serialized] yields the exact bytes DataStore would write to disk.
 */
class InMemoryPreferencesDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val mutex = Mutex()

    override val data: StateFlow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        mutex.withLock { transform(state.value).also { state.value = it } }

    suspend fun serialized(): ByteArray {
        val buffer = Buffer()
        PreferencesSerializer.writeTo(state.value, buffer)
        return buffer.readByteArray()
    }
}
