package io.github.thejohnd0e.fotolan.smb

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A share a server offers; [type] is its SHARE_INFO_1 type (MS-SRVS 2.2.2.4). */
data class SharedFolder(val name: String, val type: Int, val remark: String? = null) {
    /** A folder people browse: a disk share that is not hidden (no ADMIN$, C$, IPC$, printers). */
    val visible: Boolean
        get() = type and 0x0FFFFFFF == STYPE_DISKTREE && type and STYPE_SPECIAL == 0 && !name.endsWith("$")

    private companion object {
        const val STYPE_DISKTREE = 0
        const val STYPE_SPECIAL = 0x80000000.toInt()
    }
}

/** The server answered the share list request with an error, or with something that is not an answer. */
class ShareEnumException(message: String) : IOException(message)

/**
 * The minimum of DCE/RPC over a named pipe (MS-RPCE, connection-oriented, NDR) and of MS-SRVS needed
 * to ask a server for its shares: bind to `srvsvc`, then NetrShareEnum at level 1. Builds requests and
 * reads answers; sending them is up to the caller.
 */
internal object ShareEnum {
    const val PIPE = "srvsvc"
    private const val PTYPE_REQUEST = 0
    private const val PTYPE_RESPONSE = 2
    private const val PTYPE_FAULT = 3
    private const val PTYPE_BIND = 11
    private const val PTYPE_BIND_ACK = 12
    private const val FLAG_FIRST = 0x01
    private const val FLAG_LAST = 0x02
    private const val HEADER = 16
    private const val MAX_FRAGMENT = 4280
    private const val OPNUM_NETR_SHARE_ENUM = 15

    private val SRVSVC = uuid("4b324fc8-1670-01d3-1278-5a47bf6ee188")
    private val NDR = uuid("8a885d04-1ceb-11c9-9fe8-08002b104860")

    fun bind(callId: Int = 1): ByteArray {
        val body = buffer(56)
            .putShort(MAX_FRAGMENT.toShort()).putShort(MAX_FRAGMENT.toShort()).putInt(0) // max xmit, max recv, assoc group
            .put(1).put(0).putShort(0) // one context item
            .putShort(0).put(1).put(0) // context id 0, one transfer syntax
            .put(SRVSVC).putShort(3).putShort(0)
            .put(NDR).putInt(2)
        return pdu(PTYPE_BIND, callId, body.array())
    }

    /** NetrShareEnum(\\[server], level 1, all entries, no resume handle). */
    fun request(server: String, callId: Int = 2): ByteArray {
        val name = "\\\\$server\u0000"
        val chars = name.toByteArray(Charsets.UTF_16LE)
        val stub = buffer(4 + 12 + align4(chars.size) + 28)
            .putInt(0x00020000) // ServerName: unique pointer
            .putInt(name.length).putInt(0).putInt(name.length).put(chars)
        while (stub.position() % 4 != 0) stub.put(0)
        stub.putInt(1) // Level
            .putInt(1).putInt(0x00020004) // union switch, pointer to SHARE_INFO_1_CONTAINER
            .putInt(0).putInt(0) // EntriesRead 0, Buffer null
            .putInt(-1) // PreferedMaximumLength: all
            .putInt(0) // ResumeHandle: null
        val body = buffer(8 + stub.position())
            .putInt(stub.position()).putShort(0).putShort(OPNUM_NETR_SHARE_ENUM.toShort())
            .put(stub.array(), 0, stub.position())
        return pdu(PTYPE_REQUEST, callId, body.array())
    }

    /** The length of the fragment whose header starts [bytes], or -1 while the header is incomplete. */
    fun fragmentLength(bytes: ByteArray, offset: Int = 0): Int =
        if (bytes.size - offset < HEADER) -1 else le(bytes, offset + 8).toInt() and 0xFFFF

    /** Throws unless [ack] accepts the bind. */
    fun checkBindAck(ack: ByteArray) {
        if (ack.size < HEADER || ack[2].toInt() != PTYPE_BIND_ACK) throw ShareEnumException("bind refused (type ${ack.getOrNull(2)})")
        val r = ByteBuffer.wrap(ack).order(ByteOrder.LITTLE_ENDIAN)
        r.position(HEADER + 8)
        val portLength = r.short.toInt() and 0xFFFF
        r.position(r.position() + portLength)
        while (r.position() % 4 != 0) r.get()
        val results = r.get().toInt() and 0xFF
        r.position(r.position() + 3)
        if (results < 1 || r.short.toInt() != 0) throw ShareEnumException("srvsvc not accepted")
    }

    /**
     * Reads the shares from the response [fragments] (each a whole PDU, the last one flagged last).
     */
    fun parseResponse(fragments: List<ByteArray>): List<SharedFolder> {
        val stub = java.io.ByteArrayOutputStream()
        for (pdu in fragments) {
            if (pdu.size < HEADER + 8) throw ShareEnumException("short answer")
            when (pdu[2].toInt()) {
                PTYPE_RESPONSE -> Unit
                PTYPE_FAULT -> throw ShareEnumException("fault 0x%08x".format(le(pdu, HEADER + 8)))
                else -> throw ShareEnumException("unexpected type ${pdu[2]}")
            }
            val length = fragmentLength(pdu)
            val authLength = le(pdu, 10).toInt() and 0xFFFF
            val authTrailer = if (authLength > 0) authLength + 8 else 0
            stub.write(pdu, HEADER + 8, length - HEADER - 8 - authTrailer)
        }
        if (fragments.isEmpty() || fragments.last()[3].toInt() and FLAG_LAST == 0) throw ShareEnumException("answer incomplete")
        return parseStub(stub.toByteArray())
    }

    /** The NDR body of NetrShareEnum's answer at level 1. */
    fun parseStub(stub: ByteArray): List<SharedFolder> {
        if (stub.size < 4) throw ShareEnumException("short answer")
        val status = le(stub, stub.size - 4).toInt()
        if (status != 0) throw ShareEnumException("NetrShareEnum failed: 0x%08x".format(status))
        val r = ByteBuffer.wrap(stub).order(ByteOrder.LITTLE_ENDIAN)
        if (r.int != 1 || r.int != 1) throw ShareEnumException("not level 1")
        if (r.int == 0) return emptyList() // no container
        r.int // EntriesRead
        if (r.int == 0) return emptyList() // no array
        val count = r.int
        if (count < 0 || count > 10_000) throw ShareEnumException("bad count $count")
        val headers = List(count) { Triple(r.int, r.int, r.int) } // name pointer, type, remark pointer
        return headers.map { (namePointer, type, remarkPointer) ->
            val name = if (namePointer != 0) r.string() else ""
            val remark = if (remarkPointer != 0) r.string() else null
            SharedFolder(name, type, remark?.ifEmpty { null })
        }
    }

    private fun ByteBuffer.string(): String {
        while (position() % 4 != 0) get()
        int // max count
        int // offset
        val actual = int
        if (actual < 0 || actual * 2 > remaining()) throw ShareEnumException("bad string")
        val bytes = ByteArray(actual * 2).also { get(it) }
        return String(bytes, Charsets.UTF_16LE).trimEnd('\u0000')
    }

    private fun pdu(type: Int, callId: Int, body: ByteArray): ByteArray =
        buffer(HEADER + body.size)
            .put(5).put(0).put(type.toByte()).put((FLAG_FIRST or FLAG_LAST).toByte())
            .put(0x10).put(0).put(0).put(0) // little-endian, ASCII, IEEE floats
            .putShort((HEADER + body.size).toShort()).putShort(0).putInt(callId)
            .put(body)
            .array()

    private fun buffer(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun align4(n: Int) = (n + 3) and 3.inv()

    private fun le(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xFF) or ((bytes[at + 1].toLong() and 0xFF) shl 8) or
            ((bytes[at + 2].toLong() and 0xFF) shl 16) or ((bytes[at + 3].toLong() and 0xFF) shl 24)

    /** A UUID as DCE/RPC sends it: the first three fields little-endian, the rest as written. */
    private fun uuid(text: String): ByteArray {
        val hex = text.replace("-", "")
        val bytes = ByteArray(16) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        fun swap(from: Int, length: Int) = bytes.copyOfRange(from, from + length).reversed().forEachIndexed { i, b -> bytes[from + i] = b }
        swap(0, 4)
        swap(4, 2)
        swap(6, 2)
        return bytes
    }
}
