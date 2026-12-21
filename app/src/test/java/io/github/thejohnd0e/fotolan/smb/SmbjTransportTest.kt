package io.github.thejohnd0e.fotolan.smb

import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Servers that accept a connection and then say nothing, like one that is hanging. Two addresses of this computer. */
class SmbjTransportTest {
    private val first = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    private val second = ServerSocket(first.localPort, 5, InetAddress.getByName("127.0.0.2"))
    private val accepted = CopyOnWriteArrayList<Socket>()
    private val opened = CopyOnWriteArrayList<Socket>()
    private val transport = SmbjTransport(connectTimeoutMs = 2_000, ioTimeoutSeconds = 20, port = first.localPort) { opened += it }

    @After
    fun tearDown() {
        accepted.forEach { it.close() }
        first.close()
        second.close()
    }

    private fun ServerSocket.reached() = CountDownLatch(1).also { latch ->
        thread(isDaemon = true) {
            runCatching { accepted += accept() }.onSuccess { latch.countDown() }
        }
    }

    private fun call(host: String) = thread(isDaemon = true) {
        val profile = ShareProfile(ShareId(host), host, "photos", null, null)
        runCatching { transport.withShare(ShareCredentials(profile, null)) { } }
    }

    @Test
    fun aHangingServerNeitherHoldsUpNorDisconnectsAnother() {
        val firstReached = first.reached()
        val secondReached = second.reached()
        val hanging = call("127.0.0.1")
        assertTrue(firstReached.await(5, TimeUnit.SECONDS))
        call("127.0.0.2")
        assertTrue("the second server is asked while the first one hangs", secondReached.await(5, TimeUnit.SECONDS))

        // The connection to the first one breaks: the other one is none of its business.
        accepted.single { it.localAddress.hostAddress == "127.0.0.1" }.close()
        hanging.join(10_000)
        assertFalse("the call has failed", hanging.isAlive)
        assertEquals(listOf("127.0.0.2"), opened.filter { !it.isClosed }.map { it.inetAddress.hostAddress })
    }
}
