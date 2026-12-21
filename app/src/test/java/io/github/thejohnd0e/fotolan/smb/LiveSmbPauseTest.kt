package io.github.thejohnd0e.fotolan.smb

import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

/** Takes over a minute, so it has a class of its own and runs beside the other tests. See [LiveSmbSettings]. */
class LiveSmbPauseTest {
    /** Regression: with the app's real timeouts, the next request after a pause must just work. */
    @Test
    fun requestAfterALongPauseWorks() {
        val profile = ShareProfile(ShareId("live-guest"), LiveSmbSettings["host"], LiveSmbSettings["guestShare"], null, null)
        val library = SmbPhotoLibrary({ ShareCredentials(profile, null) }, SmbjTransport())
        runBlocking { library.list(FolderRef.root(profile.id)) }
        Thread.sleep(75_000)
        assertTrue(runBlocking { library.list(FolderRef.root(profile.id)) }.photos.isNotEmpty())
    }
}
