package io.github.thejohnd0e.fotolan.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.thejohnd0e.fotolan.browse.AutoRefresh
import io.github.thejohnd0e.fotolan.browse.NameOrder
import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.frameDataStore: DataStore<Preferences> by preferencesDataStore("frame")

/**
 * Saved folders (the favourites on the home screen) and the optional startup slideshow folder (off unless
 * the user picks one). The startup folder is always one of the saved folders; every change is one atomic edit.
 */
class FrameSettingsStore(private val dataStore: DataStore<Preferences>) {
    val savedFolders: Flow<List<FolderRef>> = dataStore.data
        .map { prefs -> prefs[SAVED].orEmpty().mapNotNull(::decode).sortedWith(FOLDER_ORDER) }
        .distinctUntilChanged()

    val startupFolder: Flow<FolderRef?> = dataStore.data
        .map { prefs -> prefs[STARTUP]?.let(::decode) }
        .distinctUntilChanged()

    val slideshow: Flow<SlideshowSettings> = dataStore.data
        .map { prefs ->
            SlideshowSettings(
                shuffle = prefs[SHUFFLE] ?: true,
                seconds = prefs[SECONDS]?.takeIf { it in SlideshowSettings.CHOICES } ?: SlideshowSettings.DEFAULT_SECONDS,
            )
        }
        .distinctUntilChanged()

    /** The order of photos in every folder, in the viewer and in slideshows that are not shuffled. */
    val photoOrder: Flow<PhotoOrder> = dataStore.data
        .map { prefs -> PhotoOrder.entries.firstOrNull { it.name == prefs[ORDER] } ?: PhotoOrder.DEFAULT }
        .distinctUntilChanged()

    suspend fun setPhotoOrder(order: PhotoOrder) {
        dataStore.edit { it[ORDER] = order.name }
    }

    /** Deleting a photo also deletes its RAW and sidecar files; on unless turned off. */
    val deleteCompanions: Flow<Boolean> = dataStore.data
        .map { prefs -> prefs[COMPANIONS] ?: true }
        .distinctUntilChanged()

    suspend fun setDeleteCompanions(on: Boolean) {
        dataStore.edit { it[COMPANIONS] = on }
    }

    /** Whether a folder that has photos also shows the folders in it; one without photos always does. */
    val showFolders: Flow<Boolean> = dataStore.data
        .map { prefs -> prefs[FOLDERS] ?: true }
        .distinctUntilChanged()

    suspend fun setShowFolders(show: Boolean) {
        dataStore.edit { it[FOLDERS] = show }
    }

    /** The folders that refresh by themselves while on screen, and every how many seconds. */
    val autoRefresh: Flow<Map<FolderRef, Int>> = dataStore.data
        .map { prefs -> prefs[AUTO_REFRESH].orEmpty().mapNotNull(::decodeAutoRefresh).toMap() }
        .distinctUntilChanged()

    /** Null turns it off for [folder]. */
    suspend fun setAutoRefresh(folder: FolderRef, seconds: Int?) {
        require(seconds == null || seconds in AutoRefresh.RANGE)
        dataStore.edit { prefs ->
            val others = prefs[AUTO_REFRESH].orEmpty().filterNot { decodeAutoRefresh(it)?.first == folder }.toSet()
            prefs[AUTO_REFRESH] = if (seconds == null) others else others + "$seconds:${encode(folder)}"
        }
    }

    suspend fun setShuffle(shuffle: Boolean) {
        dataStore.edit { it[SHUFFLE] = shuffle }
    }

    suspend fun setSlideSeconds(seconds: Int) {
        require(seconds in SlideshowSettings.CHOICES)
        dataStore.edit { it[SECONDS] = seconds }
    }

    suspend fun setSaved(folder: FolderRef, saved: Boolean) {
        val key = encode(folder)
        dataStore.edit { prefs ->
            if (saved) {
                prefs[SAVED] = prefs[SAVED].orEmpty() + key
            } else {
                prefs[SAVED] = prefs[SAVED].orEmpty() - key
                if (prefs[STARTUP] == key) prefs.remove(STARTUP)
            }
        }
    }

    /** Sets (and saves) the startup folder, or turns startup off with null. */
    suspend fun setStartup(folder: FolderRef?) {
        dataStore.edit { prefs ->
            if (folder == null) {
                prefs.remove(STARTUP)
            } else {
                val key = encode(folder)
                prefs[SAVED] = prefs[SAVED].orEmpty() + key
                prefs[STARTUP] = key
            }
        }
    }

    /** Drops every saved folder of a deleted share, the startup folder if it was one of them, and what refreshes by itself. */
    suspend fun forgetShare(id: ShareId) {
        dataStore.edit { prefs ->
            prefs[SAVED] = prefs[SAVED].orEmpty().filterNot { decode(it)?.shareId == id }.toSet()
            prefs[AUTO_REFRESH]?.let { all -> prefs[AUTO_REFRESH] = all.filterNot { decodeAutoRefresh(it)?.first?.shareId == id }.toSet() }
            if (prefs[STARTUP]?.let(::decode)?.shareId == id) prefs.remove(STARTUP)
        }
    }

    companion object {
        private val SHUFFLE = booleanPreferencesKey("shuffle")
        private val SECONDS = intPreferencesKey("seconds")
        private val COMPANIONS = booleanPreferencesKey("delete-companions")
        private val FOLDERS = booleanPreferencesKey("show-folders")
        private val ORDER = stringPreferencesKey("photo-order")
        private val SAVED = stringSetPreferencesKey("saved")
        private val AUTO_REFRESH = stringSetPreferencesKey("auto-refresh")
        private val STARTUP = stringPreferencesKey("startup")
        private const val SEPARATOR = '/'

        private val FOLDER_ORDER: Comparator<FolderRef> = compareBy<FolderRef> { it.shareId.value }
            .thenComparator { x, y ->
                for (i in 0 until minOf(x.segments.size, y.segments.size)) {
                    val c = NameOrder.compare(x.segments[i], y.segments[i])
                    if (c != 0) return@thenComparator c
                }
                x.segments.size - y.segments.size
            }

        /** Share id and exact segments joined by '/', which no valid segment contains. */
        fun encode(folder: FolderRef): String {
            require(SEPARATOR !in folder.shareId.value) { "Share id contains '/'" }
            return (listOf(folder.shareId.value) + folder.segments).joinToString(SEPARATOR.toString())
        }

        /** Null for anything that is not a valid folder (never crash on stored data). */
        fun decode(value: String): FolderRef? = runCatching {
            val parts = value.split(SEPARATOR)
            FolderRef(ShareId(parts.first()), parts.drop(1))
        }.getOrNull()

        /** "30:share/folder"; null for anything else. */
        private fun decodeAutoRefresh(value: String): Pair<FolderRef, Int>? {
            val seconds = value.substringBefore(':').toIntOrNull()?.takeIf { it in AutoRefresh.RANGE } ?: return null
            return decode(value.substringAfter(':'))?.let { it to seconds }
        }

        fun create(context: Context) = FrameSettingsStore(context.applicationContext.frameDataStore)
    }
}
