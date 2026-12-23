package io.github.thejohnd0e.fotolan.smb

import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import java.io.Closeable
import java.io.InputStream

/** One directory entry as the server reports it; size and time are null when unknown. */
data class RemoteEntry(
    val name: String,
    val isDirectory: Boolean,
    val hidden: Boolean = false,
    val size: Long? = null,
    val modifiedMillis: Long? = null,
    val createdMillis: Long? = null,
)

/** An open remote file. Closing it releases the remote handle. */
interface RemoteFile : Closeable {
    /** Size reported by the server, or null if unknown. */
    val size: Long?

    /** The whole file from its beginning. May read ahead of what the caller takes. */
    val input: InputStream

    /** Reads up to [length] bytes at [position] and nothing more; returns the count, or -1 at the end. */
    fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int
}

/**
 * Blocking operations on one connected share; paths are exact name segments relative to its root.
 * Writing is limited to what the trash needs: making a folder, moving, and removing folders.
 */
interface SmbShareSession {
    fun list(path: List<String>): List<RemoteEntry>
    fun open(path: List<String>): RemoteFile

    /** True when a file or folder [path] exists. */
    fun exists(path: List<String>): Boolean

    /** Makes the folder [path]; its parent must exist. */
    fun makeFolder(path: List<String>)

    /** Renames the file or folder [from] to [to] on the server; [to] must not exist, its parent must. */
    fun move(from: List<String>, to: List<String>)

    /** Removes the folder [path], with everything in it when [recursive], otherwise only when it is empty. */
    fun removeFolder(path: List<String>, recursive: Boolean)
}

/** The same share seen from [folder] down: paths are relative to it and cannot leave it. */
fun SmbShareSession.under(folder: List<String>): SmbShareSession {
    if (folder.isEmpty()) return this
    val share = this
    return object : SmbShareSession {
        override fun list(path: List<String>) = share.list(folder + path)
        override fun open(path: List<String>) = share.open(folder + path)
        override fun exists(path: List<String>) = share.exists(folder + path)
        override fun makeFolder(path: List<String>) = share.makeFolder(folder + path)
        override fun move(from: List<String>, to: List<String>) = share.move(folder + from, folder + to)
        override fun removeFolder(path: List<String>, recursive: Boolean) = share.removeFolder(folder + path, recursive)
    }
}

/**
 * Connects to the share described by [ShareCredentials] and runs [block] on it. Blocking: callers
 * switch to an I/O dispatcher. Implementations authenticate exactly as told and never retry as guest.
 */
interface SmbTransport {
    fun <T> withShare(credentials: ShareCredentials, block: (SmbShareSession) -> T): T
}

/** How to sign in to a server before any share is chosen. A null [username] is explicit guest. */
class ServerLogin(val host: String, val username: String?, val password: CharArray?, val domain: String? = null) {
    override fun toString(): String = "ServerLogin(host=$host, username=$username, password=${if (password == null) "none" else "<redacted>"})"
}

/** Asks a server which shares it offers. Blocking, like [SmbTransport]; failures are SMB or [ShareEnumException]. */
fun interface ShareLister {
    fun listShares(login: ServerLogin): List<SharedFolder>
}

/** The folders inside [path] of [share], to pick one before the server is saved. Blocking, like [SmbTransport]. */
fun interface FolderLister {
    fun listFolders(login: ServerLogin, share: String, path: List<String>): List<String>
}
