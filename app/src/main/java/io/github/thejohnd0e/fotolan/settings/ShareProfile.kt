package io.github.thejohnd0e.fotolan.settings

import io.github.thejohnd0e.fotolan.library.PathSegments
import io.github.thejohnd0e.fotolan.library.ShareId

/**
 * Connection metadata for one share (TCP 445). A null [username] means the owner explicitly chose
 * guest access; it is never a fallback for failed authentication. A non-empty [folder] is a folder
 * inside the share that this entry shows as its top, without reaching above it.
 */
data class ShareProfile(
    val id: ShareId,
    val host: String,
    val shareName: String,
    val username: String?,
    val domain: String?,
    val folder: List<String> = emptyList(),
) {
    init {
        require(host.isNotBlank() && host.none { it.isWhitespace() || it == '/' || it == '\\' }) { "Invalid host" }
        require(shareName.isNotBlank() && shareName.none { it == '/' || it == '\\' }) { "Invalid share name" }
        require(username == null || username.isNotBlank()) { "Username must be null (guest) or not blank" }
        require(domain == null || domain.isNotBlank()) { "Domain must be null or not blank" }
        require(username != null || domain == null) { "A guest share has no domain" }
        folder.forEach(PathSegments::require)
    }

    val isGuest: Boolean get() = username == null

    /** What the entry is called: its folder, or the share itself. */
    val title: String get() = folder.lastOrNull() ?: shareName

    /** Where it is: the server, and for a folder inside a share, the folders above it. */
    val place: String get() = (listOf(host) + if (folder.isEmpty()) emptyList() else listOf(shareName) + folder.dropLast(1)).joinToString(" › ")

    /** The share and the folder in it, as typed in the form: "Photos" or "Photos/2024/Summer". */
    val path: String get() = (listOf(shareName) + folder).joinToString("/")

    companion object {
        /** A typed "share/folder/..." (either slash) as segments, the share first; null if any part is unusable. */
        fun splitPath(text: String): List<String>? {
            val parts = text.trim().split('/', '\\').map(String::trim).filter(String::isNotEmpty)
            return parts.takeIf { it.isNotEmpty() && it.all(PathSegments::isValid) }
        }
    }
}

/** A profile with its password. [toString] never reveals the password. */
class ShareCredentials(val profile: ShareProfile, val password: CharArray?) {
    override fun toString(): String =
        "ShareCredentials(profile=$profile, password=${if (password == null) "none" else "<redacted>"})"
}

/** The saved password cannot be used (missing, or its Keystore key is gone): ask the owner to re-enter it. */
class CredentialsUnavailableException(val shareId: ShareId, message: String, cause: Throwable? = null) :
    Exception(message, cause)
