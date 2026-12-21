package io.github.thejohnd0e.fotolan.settings

import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class ConnectionStoreTest {
    private val dataStore = InMemoryPreferencesDataStore()
    private val cipher = FakeCipher()
    private val store = ConnectionStore(dataStore, cipher)

    private val password = "s3cret-пароль"
    private val anna = ShareProfile(ShareId("one"), "192.168.1.10", "Photos", "anna", "HOME")
    private val guest = ShareProfile(ShareId("two"), "nas.local", "public", null, null)

    @Test
    fun passwordNeverAppearsInStoredMetadata() = runTest {
        store.save(anna, password.toCharArray())

        val raw = dataStore.serialized()
        for (needle in listOf(
            password.toByteArray(Charsets.UTF_8),
            password.toByteArray(Charsets.UTF_16LE),
            Base64.getEncoder().encode(password.toByteArray(Charsets.UTF_8)),
        )) {
            assertFalse("plaintext password found in the stored bytes", raw.containsSequence(needle))
        }
        dataStore.data.first().asMap().values.forEach {
            assertFalse(it.toString().contains(password))
        }

        assertEquals(listOf(anna), store.shares.first())
        val credentials = store.credentials(anna.id)
        assertArrayEquals(password.toCharArray(), credentials.password)
        assertFalse(credentials.toString().contains(password))
    }

    @Test
    fun guestIsExplicitAndHasNoPassword() = runTest {
        try {
            store.save(guest, "x".toCharArray())
            fail("a guest profile must not accept a password")
        } catch (_: IllegalArgumentException) {
        }
        store.save(guest, null)

        val credentials = store.credentials(guest.id)
        assertNull(credentials.password)
        assertEquals(guest, credentials.profile)
    }

    @Test
    fun unreadableStoredPasswordIsNotTreatedAsGuest() = runTest {
        store.save(anna, password.toCharArray())
        cipher.keyAvailable = false

        try {
            store.credentials(anna.id)
            fail("expected CredentialsUnavailableException")
        } catch (e: CredentialsUnavailableException) {
            assertEquals(anna.id, e.shareId)
        }
    }

    @Test
    fun savingWithoutPasswordKeepsTheStoredOne() = runTest {
        store.save(anna, password.toCharArray())
        val renamed = anna.copy(host = "nas.home")
        store.save(renamed, null)

        val credentials = store.credentials(anna.id)
        assertEquals(renamed, credentials.profile)
        assertArrayEquals(password.toCharArray(), credentials.password)
    }

    @Test
    fun switchingToGuestDropsThePassword() = runTest {
        store.save(anna, password.toCharArray())
        store.save(anna.copy(username = null, domain = null), null)

        assertNull(store.credentials(anna.id).password)
        assertFalse(dataStore.data.first().asMap().keys.any { it.name.contains("password") })
    }

    @Test
    fun authenticatedProfileWithoutPasswordIsUnavailable() = runTest {
        store.save(anna, null)
        try {
            store.credentials(anna.id)
            fail("expected CredentialsUnavailableException")
        } catch (_: CredentialsUnavailableException) {
        }
    }

    @Test
    fun removeDeletesProfileAndPassword() = runTest {
        store.save(anna, password.toCharArray())
        store.save(guest, null)
        store.remove(anna.id)

        assertEquals(listOf(guest), store.shares.first())
        assertFalse(dataStore.data.first().asMap().keys.any { it.name.contains(anna.id.value) })
        try {
            store.credentials(anna.id)
            fail("expected CredentialsUnavailableException")
        } catch (_: CredentialsUnavailableException) {
        }
    }

    @Test
    fun ciphertextIsBoundToItsShare() = runTest {
        store.save(anna, password.toCharArray())
        assertArrayEquals("one".toByteArray(), cipher.lastAssociatedData)
    }

    @Test
    fun aFolderInsideAShareIsKeptAndForgotten() = runTest {
        val summer = ShareProfile(ShareId("three"), "nas.local", "public", null, null, folder = listOf("2024", "Лето"))
        store.save(summer, null)
        assertEquals(listOf(summer), store.shares.first())
        assertEquals("public/2024/Лето", store.shares.first().single().path)
        store.remove(summer.id)
        assertEquals(emptySet<String>(), dataStore.data.first().asMap().keys.map { it.name }.filter { "three" in it }.toSet())
    }
}

/** Reversible, obviously-not-plaintext cipher that checks associated data like AES-GCM would. */
class FakeCipher : SecretCipher {
    var keyAvailable = true
    var lastAssociatedData: ByteArray? = null

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        lastAssociatedData = associatedData
        return associatedData.size.toByte().let { byteArrayOf(it) } + associatedData +
            plaintext.map { (it.toInt() xor 0x5A).toByte() }
    }

    override fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray {
        check(keyAvailable) { "key unavailable" }
        val aadSize = ciphertext[0].toInt()
        check(ciphertext.copyOfRange(1, 1 + aadSize).contentEquals(associatedData)) { "wrong associated data" }
        return ciphertext.copyOfRange(1 + aadSize, ciphertext.size).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
    }
}

private fun ByteArray.containsSequence(needle: ByteArray): Boolean =
    (0..size - needle.size).any { start -> needle.indices.all { this[start + it] == needle[it] }
}
