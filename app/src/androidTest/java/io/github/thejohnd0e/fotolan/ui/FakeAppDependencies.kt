package io.github.thejohnd0e.fotolan.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.thejohnd0e.fotolan.AppDependencies
import io.github.thejohnd0e.fotolan.browse.FolderListings
import io.github.thejohnd0e.fotolan.discovery.FinderState
import io.github.thejohnd0e.fotolan.discovery.FoundServer
import io.github.thejohnd0e.fotolan.discovery.ServerFinder
import io.github.thejohnd0e.fotolan.smb.ShareEnumException
import io.github.thejohnd0e.fotolan.smb.FolderLister
import io.github.thejohnd0e.fotolan.smb.ShareLister
import io.github.thejohnd0e.fotolan.smb.SharedFolder
import io.github.thejohnd0e.fotolan.browse.FolderPreviews
import io.github.thejohnd0e.fotolan.library.FileStamp
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.PhotoTrash
import io.github.thejohnd0e.fotolan.library.TrashItem
import io.github.thejohnd0e.fotolan.library.TrashReceipt
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ConnectionStore
import io.github.thejohnd0e.fotolan.settings.FrameSettingsStore
import io.github.thejohnd0e.fotolan.settings.SecretCipher
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import io.github.thejohnd0e.fotolan.thumbs.ThumbnailLoader
import io.github.thejohnd0e.fotolan.viewer.PhotoLoader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.OutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import io.github.thejohnd0e.fotolan.update.UpdateNetwork
import io.github.thejohnd0e.fotolan.update.UpdatePrefs
import io.github.thejohnd0e.fotolan.update.UpdateSources
import io.github.thejohnd0e.fotolan.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArraySet

/**
 * One guest share whose root holds folder "Sub" and photos p00.jpg..p59.jpg; any folder named "gone"
 * is missing, and every other one is empty. No network, no Keystore.
 */
class FakeAppDependencies : AppDependencies {
    val share = ShareProfile(ShareId("test-share"), "nas", "photos", null, null)
    val root = FolderRef.root(share.id)
    val loads = mutableListOf<PhotoRef>()
    val listed = CopyOnWriteArrayList<FolderRef>()

    /** While false, the server neither answers nor refuses. */
    val answering = MutableStateFlow(true)

    /** Shares whose server does not answer. */
    val offline = CopyOnWriteArraySet<ShareId>()

    override val connectionStore = ConnectionStore(InMemoryDataStore(), PlainCipher).also {
        runBlocking { it.save(share, null) }
    }

    override val frameSettings = FrameSettingsStore(InMemoryDataStore())

    /** The newest version on the fake GitHub; null: GitHub does not answer. */
    @Volatile var published: String? = "0.6.0"

    /** A download stays at 42% until this is open. */
    @Volatile var downloading = CountDownLatch(0)

    private val updateNetwork = object : UpdateNetwork {
        override fun text(url: String): String {
            val version = published ?: throw IOException("offline")
            return "${"0".repeat(64)}  FotoLAN-$version.apk\n"
        }

        override fun location(url: String): String? =
            published?.let { "${UpdateSources.REPOSITORY}/releases/tag/v$it" } ?: throw IOException("offline")

        override fun download(url: String, to: File, maxBytes: Long, onProgress: (Long, Long) -> Unit): String {
            onProgress(42, 100)
            downloading.await()
            to.writeBytes(byteArrayOf(0x50, 0x4b, 3, 4))
            return "0".repeat(64)
        }
    }

    private val updatePrefs = object : UpdatePrefs {
        override var auto = false
        override var beta = false
        override var snoozedVersion: String? = null
        override var snoozedAt = 0L
        override var pendingVersion: String? = null
        override var pendingAt = 0L
    }

    override val updater = Updater(
        network = updateNetwork,
        apkCheck = { },
        dir = Files.createTempDirectory("updates").toFile(),
        currentVersion = "0.6.0",
        prefs = updatePrefs,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        io = Dispatchers.IO,
    )

    /** The home network: a NAS that lists its folders and a PC that refuses to. */
    val nas = FoundServer("192.168.1.10", "NAS")
    val pc = FoundServer("192.168.1.31", "MEDIA-PC")

    override val serverFinder = ServerFinder { flowOf(FinderState(listOf(nas, pc), searching = false)) }

    /** Signs in "family" with "secret" or a guest; the NAS shows two folders, the PC none. */
    val shareLogins = CopyOnWriteArrayList<String>()
    /** Folders inside the NAS's shares, by share and path. */
    val nasFolders = mapOf(
        listOf("Фото") to listOf("2023", "2024"),
        listOf("Фото", "2024") to listOf("Лето"),
        listOf("Фото", "2024", "Лето") to emptyList(),
    )
    override val folderLister = FolderLister { _, share, path ->
        nasFolders[listOf(share) + path] ?: throw LibraryException(LibraryFailure.MISSING)
    }
    override val shareLister = ShareLister { login ->
        shareLogins += "${login.host}:${login.username}"
        val ok = login.username == null || (login.username == "family" && String(login.password ?: CharArray(0)) == "secret")
        if (!ok) throw LibraryException(LibraryFailure.AUTH)
        if (login.host != nas.address) throw ShareEnumException("not listed")
        listOf(SharedFolder("Фото", 0), SharedFolder("Семья", 0), SharedFolder("IPC$", 0x80000003.toInt()))
    }

    override val library = object : PhotoLibrary {
        override suspend fun list(folder: FolderRef): FolderContents {
            listed += folder
            answering.first { it }
            if (folder.shareId in offline) throw LibraryException(LibraryFailure.UNREACHABLE)
            if (folder.segments.lastOrNull() == "gone") throw LibraryException(LibraryFailure.MISSING)
            if (folder != root) return FolderContents(emptyList(), emptyList())
            return FolderContents(listOf(root.child("Sub")).filterNot { "Sub" in trashed }, (0 until 60).map { "p%02d.jpg".format(it) }.filterNot { it in trashed }.map { root.photo(it) } +
                arrived.map { root.photo(it, FileStamp(1, 1, createdMillis = 1)) })
        }

        override suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long) = error("unused")
        override suspend fun readStart(photo: PhotoRef, maxBytes: Int): ByteArray = error("unused")
    }

    /** Photos copied into the root meanwhile; the only ones with a time, so they are the newest. */
    val arrived = CopyOnWriteArrayList<String>()

    /** Names of root photos in the trash, newest last; while [deleteDenied], the server refuses. */
    val trashed = CopyOnWriteArrayList<String>()
    @Volatile var deleteDenied = false

    override val trash = object : PhotoTrash {
        override suspend fun trash(folder: FolderRef, names: List<String>, withCompanions: Boolean): TrashReceipt {
            if (deleteDenied) throw LibraryException(LibraryFailure.DENIED)
            trashed += names
            return TrashReceipt(folder, names, names.joinToString("|"))
        }
        override suspend fun restore(share: ShareId, batch: String) {
            trashed.removeAll(batch.split("|").toSet())
        }
        override suspend fun list(share: ShareId) = trashed.reversed().map { TrashItem(it, emptyList(), listOf(it), 1_000, null) }
        override suspend fun empty(share: ShareId) = trashed.clear()
    }

    override val listings = FolderListings(library)
    override val previews = FolderPreviews(listings)

    override val thumbnails = object : ThumbnailLoader {
        override fun peek(photo: PhotoRef): Bitmap? = null
        override fun load(photo: PhotoRef): Flow<Bitmap> =
            flowOf(Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) })
        override suspend fun forget(share: ShareId) = Unit
    }

    override val loader = object : PhotoLoader {
        override suspend fun load(photo: PhotoRef, targetWidth: Int, targetHeight: Int): Bitmap {
            synchronized(loads) { loads += photo }
            return Bitmap.createBitmap(16, 9, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.DKGRAY) }
        }
    }

    private object PlainCipher : SecretCipher {
        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray) = plaintext
        override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray) = ciphertext
    }

    private class InMemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: StateFlow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }
}
