package io.github.thejohnd0e.fotolan.smb

import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import java.io.ByteArrayInputStream
import java.io.InputStream

/** In-memory share. Records every connection attempt, listed path and opened file. */
class FakeSmbTransport : SmbTransport {
    val attempts = mutableListOf<ShareCredentials>()
    val listedPaths = mutableListOf<List<String>>()
    val openedFiles = mutableListOf<FakeFile>()
    val directories = mutableMapOf<List<String>, List<RemoteEntry>>()
    val files = mutableMapOf<List<String>, ByteArray>()

    /** Thrown when connecting, before any share operation. */
    var connectFailure: Throwable? = null

    /** Thrown by the file stream on the first read, simulating a dropped connection. */
    var readFailure: Throwable? = null

    /** Thrown by every change (folder, move, removal), e.g. a share that may only be read. */
    var writeFailure: Throwable? = null

    /** Every change made, in order: "mkdir a/b", "move a -> b", "rmdir a" or "rm -r a". */
    val changes = mutableListOf<String>()

    /** Called before each read of an opened file. */
    var onRead: () -> Unit = {}
    var reportSize = true

    override fun <T> withShare(credentials: ShareCredentials, block: (SmbShareSession) -> T): T {
        attempts += credentials
        connectFailure?.let { throw it }
        return block(Session())
    }

    private inner class Session : SmbShareSession {
        override fun list(path: List<String>): List<RemoteEntry> {
            listedPaths += path
            return directories[path] ?: throw IllegalStateException("no such directory in fake: $path")
        }

        override fun open(path: List<String>): RemoteFile {
            val bytes = files[path] ?: throw IllegalStateException("no such file in fake: $path")
            return FakeFile(path, bytes).also { openedFiles += it }
        }

        override fun exists(path: List<String>): Boolean = path in files || path in directories

        override fun makeFolder(path: List<String>) {
            writeFailure?.let { throw it }
            check(path.dropLast(1) in directories && !exists(path)) { "cannot make $path" }
            directories[path] = emptyList()
            addEntry(path, RemoteEntry(path.last(), isDirectory = true))
            changes += "mkdir ${path.joinToString("/")}"
        }

        override fun move(from: List<String>, to: List<String>) {
            writeFailure?.let { throw it }
            check(exists(from)) { "no $from" }
            check(to.dropLast(1) in directories && !exists(to)) { "cannot move to $to" }
            val entry = directories.getValue(from.dropLast(1)).first { it.name == from.last() }
            removeEntry(from)
            addEntry(to, entry.copy(name = to.last()))
            fun moved(path: List<String>) = to + path.drop(from.size)
            files.keys.filter { it.startsWith(from) }.forEach { files[moved(it)] = files.remove(it)!! }
            directories.keys.filter { it.startsWith(from) }.forEach { directories[moved(it)] = directories.remove(it)!! }
            changes += "move ${from.joinToString("/")} -> ${to.joinToString("/")}"
        }

        override fun removeFolder(path: List<String>, recursive: Boolean) {
            writeFailure?.let { throw it }
            check(path in directories) { "no folder $path" }
            check(recursive || directories.getValue(path).isEmpty()) { "not empty: $path" }
            files.keys.filter { it.startsWith(path) }.forEach { files.remove(it) }
            directories.keys.filter { it.startsWith(path) }.forEach { directories.remove(it) }
            removeEntry(path)
            changes += (if (recursive) "rm -r " else "rmdir ") + path.joinToString("/")
        }

        private fun addEntry(path: List<String>, entry: RemoteEntry) {
            val parent = path.dropLast(1)
            directories[parent] = directories.getValue(parent) + entry
        }

        private fun removeEntry(path: List<String>) {
            val parent = path.dropLast(1)
            directories[parent] = directories.getValue(parent).filterNot { it.name == path.last() }
        }

        private fun List<String>.startsWith(prefix: List<String>) = size >= prefix.size && take(prefix.size) == prefix
    }

    inner class FakeFile(val path: List<String>, private val bytes: ByteArray) : RemoteFile {
        var closed = false
            private set
        var bytesRead = 0
            private set
        override val size: Long? get() = if (reportSize) bytes.size.toLong() else null
        override val input: InputStream = object : InputStream() {
            private val data = ByteArrayInputStream(bytes)
            override fun read(): Int = throw UnsupportedOperationException("byte reads are not expected")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                onRead()
                readFailure?.let { throw it }
                return data.read(b, off, len).also { if (it > 0) bytesRead += it }
            }
        }

        /** Like a real server, answers with no more than [MAX_READ] bytes at a time. */
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            onRead()
            readFailure?.let { throw it }
            val count = minOf(length, MAX_READ, bytes.size - position.toInt())
            if (count <= 0) return -1
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            bytesRead += count
            return count
        }

        override fun close() {
            closed = true
        }
    }

    companion object {
        const val MAX_READ = 1_000
    }
}
