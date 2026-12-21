package io.github.thejohnd0e.fotolan.settings

/** Authenticated encryption for small secrets; [associatedData] binds a ciphertext to its owner. */
interface SecretCipher {
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray

    /** Throws if the key is unavailable or the data was tampered with or belongs to someone else. */
    fun decrypt(ciphertext: ByteArray, associatedData: ByteArray): ByteArray
}
