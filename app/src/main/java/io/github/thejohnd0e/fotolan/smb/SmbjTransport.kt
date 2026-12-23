package io.github.thejohnd0e.fotolan.smb

import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.NamedPipe
import com.hierynomus.smbj.share.PipeShare
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.protocol.commons.EnumWithValue.EnumUtils
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.PathSegments
import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * SMB 2/3 transport on SMBJ (SMBJ has no SMB1). Opens files for reading only; the only changes it makes
 * are the folders, renames and removals of the trash. Authenticates exactly
 * as the profile says: a null username is explicit guest, anything else is never retried as guest.
 * Keep one instance per process: calls to a host running at the same time share a connection.
 */
class SmbjTransport(
    private val connectTimeoutMs: Int = 10_000,
    ioTimeoutSeconds: Long = 30,
    private val port: Int = SMB_PORT,
    /** Test hook: sees every socket the transport opens. */
    internal val onSocket: (Socket) -> Unit = {},
) : SmbTransport, ShareLister, FolderLister {

    private val config: (SocketFactory) -> SmbConfig = { sockets ->
        SmbConfig.builder()
            .withDialects(
                SMB2Dialect.SMB_3_1_1,
                SMB2Dialect.SMB_3_0_2,
                SMB2Dialect.SMB_3_0,
                SMB2Dialect.SMB_2_1,
                SMB2Dialect.SMB_2_0_2,
            )
            .withMultiProtocolNegotiate(false)
            .withSocketFactory(sockets)
            .withTimeout(ioTimeoutSeconds, TimeUnit.SECONDS)
            .withSoTimeout(ioTimeoutSeconds, TimeUnit.SECONDS)
            .build()
    }

    /** An SMBClient (which pools connections per host) and every socket it opened. */
    private inner class Pool {
        val sockets: MutableSet<Socket> = ConcurrentHashMap.newKeySet()
        val client = SMBClient(config(ConnectTimeoutSocketFactory(connectTimeoutMs) { socket ->
            sockets.removeIf { it.isClosed }
            sockets += socket
            onSocket(socket)
        }))

        fun discard() {
            sockets.forEach { runCatching { it.close() } }
            runCatching { client.close() }
        }
    }

    /**
     * One for each host: an SMBClient connects to one server at a time, so one that is switched off would
     * hold up all the others, and a failure of one must not disconnect them.
     */
    private val pools = ConcurrentHashMap<String, Pool>()

    /**
     * SMBClient keeps reusing a pooled connection while its socket merely looks connected, so after
     * the server dropped it (NAS restart, Wi-Fi change) every later call would fail as well; closing
     * the connection through SMBJ can itself fail on such a socket. Replace the whole pool instead.
     */
    private fun discard(host: String, failed: Pool) {
        if (pools.remove(host, failed)) failed.discard()
    }

    override fun <T> withShare(credentials: ShareCredentials, block: (SmbShareSession) -> T): T {
        val profile = credentials.profile
        val login = ServerLogin(profile.host, profile.username, credentials.password, profile.domain)
        return withSession(login) { session ->
            session.connectShare(profile.shareName).use {
                if (it !is DiskShare) throw LibraryException(LibraryFailure.MISSING)
                block(SmbjShareSession(it))
            }
        }
    }

    /**
     * The shares of a server, through the `srvsvc` pipe of its IPC$ share. Writing to the pipe is how
     * the request is sent; no file on the server is opened for writing.
     */
    override fun listShares(login: ServerLogin): List<SharedFolder> = withSession(login) { session ->
        val ipc = session.connectShare("IPC$")
        ipc.use {
            if (it !is PipeShare) throw ShareEnumException("IPC$ is not a pipe share")
            it.open(
                ShareEnum.PIPE,
                SMB2ImpersonationLevel.Impersonation,
                EnumSet.of(AccessMask.FILE_READ_DATA, AccessMask.FILE_WRITE_DATA, AccessMask.FILE_READ_ATTRIBUTES),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            ).use { pipe ->
                ShareEnum.checkBindAck(exchange(pipe, ShareEnum.bind()).single())
                ShareEnum.parseResponse(exchange(pipe, ShareEnum.request(login.host)))
            }
        }
    }

    override fun listFolders(login: ServerLogin, share: String, path: List<String>): List<String> =
        withSession(login) { session ->
            session.connectShare(share).use { disk ->
                if (disk !is DiskShare) throw LibraryException(LibraryFailure.MISSING)
                SmbjShareSession(disk).list(path)
                    .filter { it.isDirectory && !it.hidden && !it.name.startsWith('.') && PathSegments.isValid(it.name) }
                    .map { it.name }
                    .sortedWith(String.CASE_INSENSITIVE_ORDER)
            }
        }

    /** Sends one request and reads every fragment of the answer. */
    private fun exchange(pipe: NamedPipe, request: ByteArray): List<ByteArray> {
        val fragments = mutableListOf<ByteArray>()
        var pending = pipe.transact(request)
        while (true) {
            while (ShareEnum.fragmentLength(pending) < 0 || pending.size < ShareEnum.fragmentLength(pending)) {
                val more = ByteArray(8192)
                val read = pipe.read(more)
                if (read <= 0) throw ShareEnumException("answer cut short")
                pending += more.copyOf(read)
            }
            val length = ShareEnum.fragmentLength(pending)
            val fragment = pending.copyOf(length)
            fragments += fragment
            pending = pending.copyOfRange(length, pending.size)
            if (fragment[3].toInt() and 0x02 != 0) return fragments
            if (fragments.size > 256) throw ShareEnumException("answer too long")
        }
    }

    /**
     * Connects to [login]'s host, signs in exactly as told and runs [block]. connect() leases the
     * connection and close() releases it: it is shared by calls running at the same time and closed
     * with the last one. An idle connection is never kept, because after a minute or so of silence it
     * stops answering while still looking connected.
     */
    private fun <T> withSession(login: ServerLogin, block: (Session) -> T): T {
        val auth = if (login.username == null) {
            AuthenticationContext.guest()
        } else {
            AuthenticationContext(login.username, login.password ?: CharArray(0), login.domain)
        }
        val current = pools.getOrPut(login.host) { Pool() }
        try {
            val connection = current.client.connect(login.host, port)
            try {
                return connection.authenticate(auth).use(block)
            } finally {
                runCatching { connection.close() }
            }
        } catch (e: Exception) {
            if (SmbErrorMapper.map(e) == LibraryFailure.UNREACHABLE) discard(login.host, current)
            throw e
        }
    }

    private class SmbjShareSession(private val share: DiskShare) : SmbShareSession {
        override fun list(path: List<String>): List<RemoteEntry> =
            share.list(path.toSmbPath()).map { info ->
                val attributes = info.fileAttributes
                RemoteEntry(
                    name = info.fileName,
                    isDirectory = EnumUtils.isSet(attributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY),
                    hidden = EnumUtils.isSet(attributes, FileAttributes.FILE_ATTRIBUTE_HIDDEN) ||
                        EnumUtils.isSet(attributes, FileAttributes.FILE_ATTRIBUTE_SYSTEM),
                    size = info.endOfFile,
                    modifiedMillis = info.lastWriteTime.toEpochMillis(),
                    createdMillis = info.creationTime.takeIf { it.windowsTimeStamp > 0 }?.toEpochMillis(), // 0: not known
                )
            }

        override fun open(path: List<String>): RemoteFile {
            val file = share.openFile(
                path.toSmbPath(),
                EnumSet.of(AccessMask.GENERIC_READ),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
            )
            return try {
                val size = file.fileInformation.standardInformation.endOfFile
                object : RemoteFile {
                    override val size: Long = size
                    override val input: InputStream by lazy { file.inputStream }
                    override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int =
                        file.read(buffer, position, offset, length)
                    override fun close() = file.close()
                }
            } catch (e: Exception) {
                file.close()
                throw e
            }
        }

        override fun exists(path: List<String>): Boolean {
            val p = path.toSmbPath()
            return share.fileExists(p) || share.folderExists(p)
        }

        override fun makeFolder(path: List<String>) = share.mkdir(path.toSmbPath())

        override fun move(from: List<String>, to: List<String>) {
            share.open(
                from.toSmbPath(),
                EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            ).use { it.rename(to.toSmbPath(), false) }
        }

        override fun removeFolder(path: List<String>, recursive: Boolean) = share.rmdir(path.toSmbPath(), recursive)

        private fun List<String>.toSmbPath(): String = joinToString("\\")
    }

    /** SMBJ's default factory connects without a timeout; an offline NAS would hang for minutes. */
    private class ConnectTimeoutSocketFactory(
        private val timeoutMs: Int,
        private val onSocket: (Socket) -> Unit,
    ) : SocketFactory() {
        override fun createSocket(): Socket = Socket()

        override fun createSocket(host: String, port: Int): Socket =
            Socket().apply { connectOrClose(InetSocketAddress(host, port)) }

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            Socket().apply {
                bind(InetSocketAddress(localHost, localPort))
                connectOrClose(InetSocketAddress(host, port))
            }

        override fun createSocket(host: InetAddress, port: Int): Socket =
            Socket().apply { connectOrClose(InetSocketAddress(host, port)) }

        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket =
            Socket().apply {
                bind(InetSocketAddress(localAddress, localPort))
                connectOrClose(InetSocketAddress(address, port))
            }

        private fun Socket.connectOrClose(address: InetSocketAddress) {
            try {
                connect(address, timeoutMs)
                onSocket(this)
            } catch (e: Exception) {
                close()
                throw e
            }
        }
    }

    companion object {
        const val SMB_PORT = 445
    }
}
