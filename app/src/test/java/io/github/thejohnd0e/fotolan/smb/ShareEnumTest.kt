package io.github.thejohnd0e.fotolan.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ShareEnumTest {
    private fun le(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)

    private fun ByteBuffer.string(text: String): ByteBuffer {
        while (position() % 4 != 0) put(0)
        val chars = "$text\u0000"
        putInt(chars.length).putInt(0).putInt(chars.length).put(chars.toByteArray(Charsets.UTF_16LE))
        return this
    }

    /** NetrShareEnum's answer at level 1, as Samba sends it. */
    private fun stub(vararg shares: Triple<String, Int, String?>, status: Int = 0): ByteArray {
        val b = le(4096)
        b.putInt(1).putInt(1).putInt(0x20000).putInt(shares.size).putInt(0x20004).putInt(shares.size)
        shares.forEachIndexed { i, (_, type, remark) -> b.putInt(0x20008 + i).putInt(type).putInt(if (remark == null) 0 else 0x30000 + i) }
        shares.forEach { (name, _, remark) -> b.string(name); if (remark != null) b.string(remark) }
        while (b.position() % 4 != 0) b.put(0)
        b.putInt(shares.size).putInt(0).putInt(status)
        return b.array().copyOf(b.position())
    }

    private fun response(stub: ByteArray, first: Boolean = true, last: Boolean = true): ByteArray {
        val flags = (if (first) 1 else 0) or (if (last) 2 else 0)
        return le(24 + stub.size)
            .put(5).put(0).put(2).put(flags.toByte()).put(0x10).put(0).put(0).put(0)
            .putShort((24 + stub.size).toShort()).putShort(0).putInt(2)
            .putInt(stub.size).putShort(0).put(0).put(0)
            .put(stub).array()
    }

    @Test
    fun readsNamesTypesAndRemarks() {
        val shares = ShareEnum.parseStub(
            stub(Triple("Фото", 0, "семейный архив"), Triple("IPC$", 0x80000003.toInt(), "IPC Service"), Triple("print", 1, null)),
        )
        assertEquals(
            listOf(SharedFolder("Фото", 0, "семейный архив"), SharedFolder("IPC$", 0x80000003.toInt(), "IPC Service"), SharedFolder("print", 1, null)),
            shares,
        )
        assertEquals(listOf("Фото"), shares.filter { it.visible }.map { it.name })
    }

    @Test
    fun hiddenAdminSharesAreNotShown() {
        assertFalse(SharedFolder("C$", 0x80000000.toInt()).visible)
        assertFalse(SharedFolder("backup$", 0).visible)
        assertTrue(SharedFolder("backup", 0).visible)
    }

    @Test
    fun fragmentsAreJoined() {
        val whole = stub(Triple("one", 0, null), Triple("two", 0, "x"))
        val parts = listOf(response(whole.copyOfRange(0, 20), last = false), response(whole.copyOfRange(20, whole.size), first = false))
        assertEquals(listOf("one", "two"), ShareEnum.parseResponse(parts).map { it.name })
    }

    @Test(expected = ShareEnumException::class)
    fun anErrorStatusFails() {
        ShareEnum.parseStub(stub(status = 5))
    }

    @Test(expected = ShareEnumException::class)
    fun aFaultFails() {
        val fault = response(le(8).putInt(0x1c010003).putInt(0).array()).also { it[2] = 3 }
        ShareEnum.parseResponse(listOf(fault))
    }

    @Test
    fun requestsHaveTheirLengthInTheHeader() {
        val bind = ShareEnum.bind()
        assertEquals(72, bind.size)
        assertEquals(bind.size, ShareEnum.fragmentLength(bind))
        val request = ShareEnum.request("nas")
        assertEquals(request.size, ShareEnum.fragmentLength(request))
        assertEquals(0, request.size % 4)
    }
}
