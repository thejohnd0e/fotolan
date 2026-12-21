package io.github.thejohnd0e.fotolan.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.thejohnd0e.fotolan.library.ShareId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.util.Base64

/**
 * Saved share profiles. Metadata is stored in plain DataStore preferences; passwords are stored only
 * as [SecretCipher] output bound to their share id.
 */
class ConnectionStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SecretCipher,
) {
    val shares: Flow<List<ShareProfile>> = dataStore.data.map { prefs ->
        prefs[SHARE_IDS].orEmpty()
            .mapNotNull { readProfile(prefs, ShareId(it)) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, ShareProfile::title).thenBy { it.host }.thenBy { it.path })
    }

    /**
     * Saves [profile]. A guest profile takes no password. For an authenticated profile, a null
     * [password] keeps the stored one. The caller may wipe [password] afterwards.
     */
    suspend fun save(profile: ShareProfile, password: CharArray?) {
        require(!(profile.isGuest && password != null)) { "A guest share has no password" }
        val encrypted = password?.let { chars ->
            val plain = chars.toUtf8()
            try {
                Base64.getEncoder().encodeToString(cipher.encrypt(plain, profile.id.associatedData()))
            } finally {
                plain.fill(0)
            }
        }
        dataStore.edit { prefs ->
            prefs[SHARE_IDS] = prefs[SHARE_IDS].orEmpty() + profile.id.value
            val keys = Keys(profile.id)
            prefs[keys.host] = profile.host
            prefs[keys.shareName] = profile.shareName
            prefs.setOrRemove(keys.username, profile.username)
            prefs.setOrRemove(keys.domain, profile.domain)
            prefs.setOrRemove(keys.folder, profile.folder.joinToString("/").ifEmpty { null })
            when {
                profile.isGuest -> prefs.remove(keys.password)
                encrypted != null -> prefs[keys.password] = encrypted
            }
        }
    }

    /** Forgets the profile and its encrypted password. */
    suspend fun remove(id: ShareId) {
        dataStore.edit { prefs ->
            prefs[SHARE_IDS] = prefs[SHARE_IDS].orEmpty() - id.value
            val keys = Keys(id)
            listOf(keys.host, keys.shareName, keys.username, keys.domain, keys.folder, keys.password).forEach { prefs.remove(it) }
        }
    }

    /**
     * Credentials to connect with. Throws [CredentialsUnavailableException] if the share is unknown
     * or its password cannot be decrypted: callers ask for the password again instead of using guest.
     */
    suspend fun credentials(id: ShareId): ShareCredentials {
        val prefs = dataStore.data.first()
        val profile = readProfile(prefs, id) ?: throw CredentialsUnavailableException(id, "Unknown share")
        if (profile.isGuest) return ShareCredentials(profile, null)
        val stored = prefs[Keys(id).password]
            ?: throw CredentialsUnavailableException(id, "No saved password")
        val plain = try {
            cipher.decrypt(Base64.getDecoder().decode(stored), id.associatedData())
        } catch (e: Exception) {
            throw CredentialsUnavailableException(id, "Saved password cannot be decrypted", e)
        }
        return try {
            ShareCredentials(profile, plain.utf8ToChars())
        } finally {
            plain.fill(0)
        }
    }

    private fun readProfile(prefs: Preferences, id: ShareId): ShareProfile? {
        val keys = Keys(id)
        return ShareProfile(
            id = id,
            host = prefs[keys.host] ?: return null,
            shareName = prefs[keys.shareName] ?: return null,
            username = prefs[keys.username],
            domain = prefs[keys.domain],
            folder = prefs[keys.folder]?.split('/').orEmpty(),
        )
    }

    private class Keys(id: ShareId) {
        private val prefix = "share.${id.value}."
        val host = stringPreferencesKey(prefix + "host")
        val shareName = stringPreferencesKey(prefix + "shareName")
        val username = stringPreferencesKey(prefix + "username")
        val domain = stringPreferencesKey(prefix + "domain")
        val password = stringPreferencesKey(prefix + "password")
        /** Segments joined with "/", which no segment contains. Absent for the share itself. */
        val folder = stringPreferencesKey(prefix + "folder")
    }

    companion object {
        private val SHARE_IDS = stringSetPreferencesKey("share.ids")

        /** The app's store: DataStore file `connections` and the Android Keystore cipher. */
        fun create(context: Context): ConnectionStore =
            ConnectionStore(context.applicationContext.connectionsDataStore, KeystoreCipher())
    }
}

private val Context.connectionsDataStore: DataStore<Preferences> by preferencesDataStore(name = "connections")

private fun ShareId.associatedData(): ByteArray = value.toByteArray(Charsets.UTF_8)

private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
    if (value == null) remove(key) else this[key] = value
}

private fun CharArray.toUtf8(): ByteArray {
    val buffer = Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(this))
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    if (buffer.hasArray()) buffer.array().fill(0)
    return bytes
}

private fun ByteArray.utf8ToChars(): CharArray {
    val buffer = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(this))
    val chars = CharArray(buffer.remaining())
    buffer.get(chars)
    if (buffer.hasArray()) buffer.array().fill('\u0000')
    return chars
}
