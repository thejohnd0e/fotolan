package io.github.thejohnd0e.fotolan.discovery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import android.net.Network
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** A computer or NAS that answers on the SMB port. [name] is null when it does not say. */
data class FoundServer(val address: String, val name: String? = null) {
    val label: String get() = name ?: address
}

/** Servers found so far; [searching] until every address has answered or timed out. */
data class FinderState(val servers: List<FoundServer> = emptyList(), val searching: Boolean = true)

/** Looks for SMB servers on the home network. */
fun interface ServerFinder {
    fun find(): Flow<FinderState>
}

/**
 * Tries every address of [candidates] on the SMB port, a few at a time, and asks the ones that answer
 * for their name. Servers come in as they answer, sorted by address.
 */
class LanServerFinder(
    private val candidates: suspend () -> List<String>,
    private val isServer: suspend (String) -> Boolean = { address -> smbPortOpen(address) },
    private val nameOf: suspend (String) -> String? = { address -> NetbiosName.query(address) ?: reverseName(address) },
    private val parallel: Int = 48,
) : ServerFinder {
    override fun find(): Flow<FinderState> = channelFlow {
        val addresses = candidates()
        val found = sortedMapOf<Long, FoundServer>()
        val lock = Mutex()
        send(FinderState(searching = addresses.isNotEmpty()))
        val gate = Semaphore(parallel)
        val jobs = addresses.map { address ->
            launch {
                gate.withPermit {
                    if (!isServer(address)) return@launch
                    lock.withLock {
                        found[order(address)] = FoundServer(address)
                        send(FinderState(found.values.toList()))
                    }
                }
                val name = nameOf(address) ?: return@launch
                lock.withLock {
                    found[order(address)] = FoundServer(address, name)
                    send(FinderState(found.values.toList()))
                }
            }
        }
        jobs.forEach { it.join() }
        lock.withLock { send(FinderState(found.values.toList(), searching = false)) }
    }

    companion object {
        const val SMB_PORT = 445

        /** The other addresses of the /24 around [own] (a larger network is searched only near the device). */
        fun neighbours(own: InetAddress): List<String> {
            val b = own.address
            if (b.size != 4) return emptyList()
            val prefix = "${b[0].toInt() and 0xFF}.${b[1].toInt() and 0xFF}.${b[2].toInt() and 0xFF}."
            val self = b[3].toInt() and 0xFF
            return (1..254).filter { it != self }.map { prefix + it }
        }

        /** Whether [address] answers on the SMB port; through [network] if given, past a VPN. */
        suspend fun smbPortOpen(address: String, timeoutMs: Int = 500, network: Network? = null): Boolean = withContext(Dispatchers.IO) {
            try {
                Socket().use {
                    network?.bindSocket(it)
                    it.connect(InetSocketAddress(address, SMB_PORT), timeoutMs)
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        /** The host name the local DNS (usually the router) gives the address, without its domain. */
        suspend fun reverseName(address: String): String? = withContext(Dispatchers.IO) {
            runCatching { InetAddress.getByName(address).canonicalHostName }.getOrNull()
                ?.takeIf { it != address && it.any(Char::isLetter) }
                ?.substringBefore('.')
                ?.ifEmpty { null }
        }

        private fun order(address: String): Long =
            address.split('.').fold(0L) { acc, part -> acc * 256 + (part.toLongOrNull() ?: 0) }
    }
}

/** Asks a Windows computer or Samba server for its NetBIOS name (node status, RFC 1002 4.2.17). */
object NetbiosName {
    suspend fun query(address: String, timeoutMs: Int = 700, network: Network? = null): String? = withContext(Dispatchers.IO) {
        try {
            DatagramSocket().use { socket ->
                network?.bindSocket(socket)
                socket.soTimeout = timeoutMs
                val request = request(id = (System.nanoTime() and 0x7FFF).toInt())
                socket.send(DatagramPacket(request, request.size, InetSocketAddress(address, 137)))
                val buffer = ByteArray(1024)
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                parse(buffer.copyOf(packet.length))
            }
        } catch (_: SocketTimeoutException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /** A node status request for the wildcard name "*". */
    fun request(id: Int): ByteArray {
        val name = ByteArray(16).also { it[0] = '*'.code.toByte() }
        val encoded = ByteArray(32)
        name.forEachIndexed { i, byte ->
            val v = byte.toInt() and 0xFF
            encoded[i * 2] = ('A'.code + (v shr 4)).toByte()
            encoded[i * 2 + 1] = ('A'.code + (v and 0x0F)).toByte()
        }
        return byteArrayOf((id shr 8).toByte(), id.toByte(), 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0x20) +
            encoded + byteArrayOf(0, 0, 0x21, 0, 1)
    }

    /** The computer's own name (a unique name with suffix 0x00 or 0x20) from a node status answer. */
    fun parse(answer: ByteArray): String? {
        if (answer.size < 12) return null
        var at = 12
        // The answer's name: labels, or a pointer.
        while (at < answer.size) {
            val length = answer[at].toInt() and 0xFF
            if (length == 0) { at += 1; break }
            if (length and 0xC0 == 0xC0) { at += 2; break }
            at += 1 + length
        }
        at += 2 + 2 + 4 + 2 // type, class, TTL, data length
        if (at >= answer.size) return null
        val count = answer[at].toInt() and 0xFF
        at += 1
        val names = (0 until count).mapNotNull { i ->
            val start = at + i * 18
            if (start + 18 > answer.size) return@mapNotNull null
            val name = String(answer, start, 15, Charsets.ISO_8859_1).trimEnd(' ', '\u0000')
            val suffix = answer[start + 15].toInt() and 0xFF
            val group = answer[start + 16].toInt() and 0x80 != 0
            if (!group && (suffix == 0x00 || suffix == 0x20) && name.isNotEmpty()) name else null
        }
        return names.firstOrNull()
    }
}
