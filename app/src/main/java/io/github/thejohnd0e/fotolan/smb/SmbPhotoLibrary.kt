package io.github.thejohnd0e.fotolan.smb

import io.github.thejohnd0e.fotolan.library.FileStamp
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PathSegments
import io.github.thejohnd0e.fotolan.library.PhotoLibrary
import io.github.thejohnd0e.fotolan.library.Companions
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.PhotoTrash
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.library.SupportedPhotos
import io.github.thejohnd0e.fotolan.library.TrashItem
import io.github.thejohnd0e.fotolan.library.TrashReceipt
import io.github.thejohnd0e.fotolan.settings.CredentialsUnavailableException
import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.random.Random

/**
 * [PhotoLibrary] over an SMB share, and its [PhotoTrash]: photos are only read, and deleting moves them
 * into [TRASH] in the root of the share. Blocking transport calls run on [io].
 */
class SmbPhotoLibrary(
    private val credentials: suspend (ShareId) -> ShareCredentials,
    private val transport: SmbTransport,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
) : PhotoLibrary, PhotoTrash {

    override suspend fun list(folder: FolderRef): FolderContents = onShare(folder.shareId) { share ->
        val folders = mutableListOf<FolderRef>()
        val photos = mutableListOf<PhotoRef>()
        for (entry in share.list(folder.segments)) {
            // Skips ".", "..", hidden/system entries, dot-files such as macOS "._x.jpg" and unusable names.
            if (entry.hidden || entry.name.startsWith('.') || !PathSegments.isValid(entry.name)) continue
            when {
                entry.isDirectory -> folders += folder.child(entry.name)
                SupportedPhotos.isSupported(entry.name) -> photos += folder.photo(entry.name, entry.stamp())
            }
        }
        FolderContents(folders, photos)
    }

    override suspend fun readTo(photo: PhotoRef, destination: OutputStream, maxBytes: Long) {
        require(maxBytes > 0) { "maxBytes must be positive" }
        val job = currentCoroutineContext().job
        onShare(photo.folder.shareId) { share ->
            share.open(photo.folder.segments + photo.name).use { file ->
                if ((file.size ?: 0L) > maxBytes) throw LibraryException(LibraryFailure.TOO_LARGE)
                val buffer = ByteArray(BUFFER_SIZE)
                var total = 0L
                while (true) {
                    job.ensureActive()
                    val read = file.input.read(buffer)
                    if (read < 0) break
                    if (total + read > maxBytes) throw LibraryException(LibraryFailure.TOO_LARGE)
                    destination.write(buffer, 0, read)
                    total += read
                }
            }
        }
    }

    override suspend fun readStart(photo: PhotoRef, maxBytes: Int): ByteArray {
        require(maxBytes > 0) { "maxBytes must be positive" }
        val job = currentCoroutineContext().job
        return onShare(photo.folder.shareId) { share ->
            share.open(photo.folder.segments + photo.name).use { file ->
                val buffer = ByteArray(minOf(maxBytes.toLong(), file.size ?: Long.MAX_VALUE).toInt())
                var filled = 0
                while (filled < buffer.size) {
                    job.ensureActive()
                    val read = file.readAt(filled.toLong(), buffer, filled, buffer.size - filled)
                    if (read <= 0) break
                    filled += read
                }
                if (filled == buffer.size) buffer else buffer.copyOf(filled)
            }
        }
    }

    override suspend fun trash(folder: FolderRef, names: List<String>, withCompanions: Boolean): TrashReceipt =
        onRoot(folder.shareId) { share, base ->
            require(names.isNotEmpty()) { "Nothing to delete" }
            names.forEach(PathSegments::require)
            val path = base + folder.segments
            val batch = newBatch(path.size)
            val target = listOf(TRASH, batch) + path
            val entries = if (withCompanions) share.list(path).filter { PathSegments.isValid(it.name) } else emptyList()
            val folders = entries.filter { it.isDirectory }.map { it.name }.toSet()
            makeFolders(share, target)
            val moved = mutableListOf<String>()
            var failure: Exception? = null
            for (name in names) {
                try {
                    share.move(path + name, target + name)
                } catch (e: Exception) {
                    failure = failure ?: e
                    continue
                }
                moved += name
                if (name in folders) continue
                // A companion that cannot follow its photo stays where it is.
                entries.filter { !it.isDirectory && it.name !in names && Companions.isCompanion(name, it.name) }
                    .forEach { companion -> runCatching { share.move(path + companion.name, target + companion.name) } }
            }
            if (moved.isEmpty()) {
                removeEmpty(share, target)
                throw failure!!
            }
            TrashReceipt(folder, moved, batch)
        }

    override suspend fun restore(share: ShareId, batch: String) = onRoot(share) { session, _ ->
        val depth = parseBatch(batch)?.second ?: throw LibraryException(LibraryFailure.MISSING)
        val root = listOf(TRASH, batch)
        val place = placeOf(session, root, depth)
        val from = root + place
        makeFolders(session, place)
        for (entry in session.list(from).filter { PathSegments.isValid(it.name) }) {
            session.move(from + entry.name, place + freeName(session, place, entry.name))
        }
        removeEmpty(session, from)
    }

    override suspend fun list(share: ShareId): List<TrashItem> = onRoot(share) { session, _ ->
        if (!session.exists(listOf(TRASH))) return@onRoot emptyList()
        session.list(listOf(TRASH))
            .filter { it.isDirectory && PathSegments.isValid(it.name) }
            .mapNotNull { batch ->
                val (time, depth) = parseBatch(batch.name) ?: return@mapNotNull null
                val root = listOf(TRASH, batch.name)
                runCatching {
                    val place = placeOf(session, root, depth)
                    val entries = session.list(root + place).filter { PathSegments.isValid(it.name) }
                    val bytes = entries.sumOf { if (it.isDirectory) sizeOf(session, root + place + it.name) else it.size ?: 0L }
                    TrashItem(batch.name, place, entries.map { it.name }, bytes, time)
                }.getOrNull()?.takeIf { it.names.isNotEmpty() }
            }
            .sortedByDescending { it.batch }
    }

    override suspend fun empty(share: ShareId) = onRoot(share) { session, _ ->
        if (session.exists(listOf(TRASH))) session.removeFolder(listOf(TRASH), recursive = true)
    }

    private fun makeFolders(share: SmbShareSession, path: List<String>) {
        for (i in 1..path.size) {
            val folder = path.take(i)
            if (!share.exists(folder)) share.makeFolder(folder)
        }
    }

    /** Removes [path] and the folders above it while they are empty, never the trash itself. */
    private fun removeEmpty(share: SmbShareSession, path: List<String>) {
        for (i in path.size downTo 2) {
            if (runCatching { share.removeFolder(path.take(i), recursive = false) }.isFailure) return
        }
    }

    /** The original folders of a batch: exactly one folder on each of its [depth] levels. */
    private fun placeOf(share: SmbShareSession, root: List<String>, depth: Int): List<String> {
        val place = mutableListOf<String>()
        repeat(depth) {
            val folders = share.list(root + place).filter { it.isDirectory && PathSegments.isValid(it.name) }
            place += folders.singleOrNull()?.name ?: throw LibraryException(LibraryFailure.MISSING)
        }
        return place
    }

    private fun sizeOf(share: SmbShareSession, path: List<String>): Long =
        share.list(path).filter { PathSegments.isValid(it.name) }.sumOf {
            if (it.isDirectory) sizeOf(share, path + it.name) else it.size ?: 0L
        }

    /** [name], or "name (2).ext" and so on when it is taken in [folder]. */
    private fun freeName(share: SmbShareSession, folder: List<String>, name: String): String {
        if (!share.exists(folder + name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 }
        val stem = dot?.let { name.substring(0, it) } ?: name
        val ext = dot?.let { name.substring(it) }.orEmpty()
        return generateSequence(2) { it + 1 }.map { "$stem ($it)$ext" }.first { !share.exists(folder + it) }
    }

    private fun newBatch(depth: Int): String =
        batchTime().format(clock()) + "-" + random.nextInt(0x10000).toString(16).padStart(4, '0') + "~" + depth

    /** Time of deletion and depth of the original folder, or null for a folder that is not a batch. */
    private fun parseBatch(name: String): Pair<Long?, Int>? {
        val match = BATCH.matchEntire(name) ?: return null
        val time = runCatching { batchTime().parse(match.groupValues[1])?.time }.getOrNull()
        return time to match.groupValues[2].toInt()
    }

    private fun batchTime() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)

    private fun RemoteEntry.stamp(): FileStamp? =
        if (size != null && modifiedMillis != null) FileStamp(size, modifiedMillis, createdMillis) else null

    private suspend fun <T> onShare(id: ShareId, block: (SmbShareSession) -> T): T =
        onRoot(id) { share, base -> block(share.under(base)) }

    /** Runs [block] on the whole share, with the folder the entry starts at. */
    private suspend fun <T> onRoot(id: ShareId, block: (SmbShareSession, List<String>) -> T): T {
        val credentials = try {
            credentials(id)
        } catch (e: CredentialsUnavailableException) {
            // Re-enter the password; never continue as guest.
            throw LibraryException(LibraryFailure.AUTH, e)
        }
        return withContext(io) {
            try {
                transport.withShare(credentials) { block(it, credentials.profile.folder) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LibraryException) {
                throw e
            } catch (e: Exception) {
                throw LibraryException(SmbErrorMapper.map(e), e)
            }
        }
    }

    companion object {
        private const val BUFFER_SIZE = 64 * 1024

        /** The trash in the root of every share; hidden like every name that starts with a dot. */
        const val TRASH = ".fotolan-trash"
        private val BATCH = Regex("""(\d{8}-\d{6})-[0-9a-f]{4}~(\d{1,3})""")
    }
}
