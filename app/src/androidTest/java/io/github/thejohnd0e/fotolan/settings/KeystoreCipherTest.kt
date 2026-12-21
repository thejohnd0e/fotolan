package io.github.thejohnd0e.fotolan.settings

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class KeystoreCipherTest {
    private val alias = "fotolan.test.${System.nanoTime()}"
    private val cipher = KeystoreCipher(alias)

    @After
    fun deleteKey() {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
    }

    @Test
    fun keystoreRoundTrip() {
        val secret = "s3cret-пароль".toByteArray()
        val aad = "share-1".toByteArray()

        val first = cipher.encrypt(secret, aad)
        val second = cipher.encrypt(secret, aad)

        assertArrayEquals(secret, cipher.decrypt(first, aad))
        assertFalse("random IV per encryption", first.contentEquals(second))
        assertFalse(String(first, Charsets.ISO_8859_1).contains("s3cret"))
        assertFails { cipher.decrypt(first, "share-2".toByteArray()) }
        assertFails { cipher.decrypt(first.copyOf().also { it[it.size - 1] = (it.last() + 1).toByte() }, aad) }
    }

    @Test
    fun missingKeyFailsInsteadOfCreatingOne() {
        val ciphertext = cipher.encrypt(byteArrayOf(1, 2, 3), byteArrayOf())
        deleteKey()
        assertFails { cipher.decrypt(ciphertext, byteArrayOf()) }
    }

    private fun assertFails(block: () -> Unit) {
        try {
            block()
            fail("expected decryption to fail")
        } catch (_: Exception) {
        }
    }
}
