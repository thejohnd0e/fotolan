package io.github.thejohnd0e.fotolan.discovery

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class ServerFinderTest {
    @Test
    fun serversComeSortedWithTheirNamesAndTheSearchEnds() = runTest {
        val finder = LanServerFinder(
            candidates = { listOf("10.0.0.20", "10.0.0.3", "10.0.0.7", "10.0.0.100") },
            isServer = { it != "10.0.0.7" },
            nameOf = { if (it == "10.0.0.20") "NAS" else null },
        )
        val states = finder.find().toList()
        assertTrue(states.first().searching)
        val last = states.last()
        assertFalse(last.searching)
        assertEquals(
            listOf(FoundServer("10.0.0.3"), FoundServer("10.0.0.20", "NAS"), FoundServer("10.0.0.100")),
            last.servers,
        )
    }

    @Test
    fun withoutANetworkThereIsNothingToSearch() = runTest {
        val states = LanServerFinder(candidates = { emptyList() }, isServer = { error("not asked") }).find().toList()
        assertEquals(listOf(FinderState(emptyList(), searching = false), FinderState(emptyList(), searching = false)), states)
    }

    @Test
    fun neighboursAreTheOther254AddressesOfTheSubnet() {
        val list = LanServerFinder.neighbours(InetAddress.getByName("192.168.0.57"))
        assertEquals(253, list.size)
        assertEquals("192.168.0.1", list.first())
        assertEquals("192.168.0.254", list.last())
        assertFalse("192.168.0.57" in list)
    }

    @Test
    fun theNetbiosRequestAsksForTheWildcardName() {
        val request = NetbiosName.request(0x1234)
        assertEquals(50, request.size)
        assertEquals("CKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", String(request, 13, 32, Charsets.US_ASCII))
        assertEquals(0x21, request[47].toInt())
    }

    @Test
    fun theComputerNameIsTheUniqueWorkstationName() {
        fun entry(name: String, suffix: Int, group: Boolean) =
            name.padEnd(15).toByteArray(Charsets.ISO_8859_1) + byteArrayOf(suffix.toByte(), if (group) 0x84.toByte() else 0x04, 0)
        val question = NetbiosName.request(1).copyOfRange(12, 46) // the encoded name again
        val answer = ByteArray(12) + question + byteArrayOf(0, 0x21, 0, 1, 0, 0, 0, 0, 0, 65, 3) +
            entry("WORKGROUP", 0x00, group = true) + entry("MEDIA-PC", 0x20, group = false) + entry("MEDIA-PC", 0x00, group = false)
        assertEquals("MEDIA-PC", NetbiosName.parse(answer))
        assertEquals(null, NetbiosName.parse(ByteArray(5)))
    }
}
