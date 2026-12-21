package io.github.thejohnd0e.fotolan.smb

import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import io.github.thejohnd0e.fotolan.library.Companions
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ShareCredentials
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

class SmbPhotoTrashTest {
    private val shareId = ShareId("share-1")
    private val fake = FakeSmbTransport()
    private val trash = SmbPhotoLibrary.TRASH
    private var profile = ShareProfile(shareId, "nas", "photos", "anna", null)
    private var now = 1_766_300_000_000L

    private fun TestScope.library() = SmbPhotoLibrary(
        { ShareCredentials(profile, "pw".toCharArray()) },
        fake,
        UnconfinedTestDispatcher(testScheduler),
        clock = { now },
        random = Random(1),
    )

    private fun folder(vararg path: String, files: List<String> = emptyList(), folders: List<String> = emptyList()) {
        val p = path.toList()
        fake.directories[p] = folders.map { RemoteEntry(it, isDirectory = true) } +
            files.map { RemoteEntry(it, isDirectory = false, size = 100L, modifiedMillis = 1L) }
        files.forEach { fake.files[p + it] = ByteArray(100) }
    }

    /** Share root with "2024/Wedding": a photo with its RAW and XMP, and a different photo. */
    private fun wedding() {
        folder(folders = listOf("2024"))
        folder("2024", folders = listOf("Wedding"))
        folder("2024", "Wedding", files = listOf("IMG_1.jpg", "IMG_1.CR3", "IMG_1.xmp", "IMG_10.jpg", "IMG_10.CR3"))
    }

    private val wedding get() = FolderRef(shareId, listOf("2024", "Wedding"))

    private fun names(vararg path: String) = fake.directories[path.toList()]!!.map { it.name }.toSet()

    @Test
    fun deletingMovesThePhotoAndItsCompanionsIntoTheTrashOfTheShare() = runTest {
        wedding()
        val receipt = library().trash(wedding.photo("IMG_1.jpg"), withCompanions = true)

        assertEquals(setOf("IMG_10.jpg", "IMG_10.CR3"), names("2024", "Wedding"))
        assertTrue(receipt.batch.endsWith("~2"))
        assertEquals(setOf("IMG_1.jpg", "IMG_1.CR3", "IMG_1.xmp"), names(trash, receipt.batch, "2024", "Wedding"))
        assertTrue("nothing is erased", fake.changes.none { it.startsWith("rm") })
        assertEquals("contents are never opened", 0, fake.openedFiles.size)
    }

    @Test
    fun withoutCompanionsOnlyThePhotoGoes() = runTest {
        wedding()
        val receipt = library().trash(wedding.photo("IMG_1.jpg"), withCompanions = false)

        assertEquals(setOf("IMG_1.CR3", "IMG_1.xmp", "IMG_10.jpg", "IMG_10.CR3"), names("2024", "Wedding"))
        assertEquals(setOf("IMG_1.jpg"), names(trash, receipt.batch, "2024", "Wedding"))
    }

    @Test
    fun restorePutsEverythingBackAndLeavesNoEmptyFolders() = runTest {
        wedding()
        val lib = library()
        val receipt = lib.trash(wedding.photo("IMG_1.jpg"), withCompanions = true)
        lib.restore(receipt)

        assertEquals(setOf("IMG_1.jpg", "IMG_1.CR3", "IMG_1.xmp", "IMG_10.jpg", "IMG_10.CR3"), names("2024", "Wedding"))
        assertEquals(emptySet<String>(), names(trash))
        assertTrue(lib.list(shareId).isEmpty())
    }

    @Test
    fun aNameTakenMeanwhileGetsANumber() = runTest {
        wedding()
        val lib = library()
        val receipt = lib.trash(wedding.photo("IMG_1.jpg"), withCompanions = false)
        fake.directories[listOf("2024", "Wedding")] = fake.directories[listOf("2024", "Wedding")]!! + RemoteEntry("IMG_1.jpg", false)
        fake.files[listOf("2024", "Wedding", "IMG_1.jpg")] = ByteArray(1)
        lib.restore(receipt)

        assertTrue("IMG_1 (2).jpg" in names("2024", "Wedding"))
    }

    @Test
    fun anEntryForAFolderInsideTheShareUsesTheTrashInTheShareRoot() = runTest {
        wedding()
        profile = profile.copy(folder = listOf("2024"))
        val lib = library()
        val inEntry = FolderRef(shareId, listOf("Wedding"))
        val receipt = lib.trash(inEntry.photo("IMG_10.jpg"), withCompanions = true)

        assertEquals(setOf("IMG_10.jpg", "IMG_10.CR3"), names(trash, receipt.batch, "2024", "Wedding"))
        val item = lib.list(shareId).single()
        assertEquals(listOf("2024", "Wedding"), item.place)
        assertEquals(200L, item.bytes)
        lib.restore(receipt)
        assertTrue("IMG_10.jpg" in names("2024", "Wedding"))
    }

    @Test
    fun theTrashListsEachDeletionNewestFirstAndEmptyErasesIt() = runTest {
        wedding()
        val lib = library()
        lib.trash(wedding.photo("IMG_1.jpg"), withCompanions = true)
        now += 60_000
        lib.trash(wedding.photo("IMG_10.jpg"), withCompanions = false)

        val items = lib.list(shareId)
        assertEquals(listOf(listOf("IMG_10.jpg"), listOf("IMG_1.CR3", "IMG_1.jpg", "IMG_1.xmp")), items.map { it.names.sorted() })
        assertEquals(listOf(100L, 300L), items.map { it.bytes })
        assertEquals(now / 1000 * 1000, items.first().deletedAt)

        lib.empty(shareId)
        assertFalse(listOf(trash) in fake.directories)
        assertEquals("rm -r $trash", fake.changes.last())
        assertTrue(lib.list(shareId).isEmpty())
    }

    @Test
    fun aServerThatDoesNotAllowDeletingSaysSoAndKeepsThePhoto() = runTest {
        wedding()
        fake.writeFailure = SMBApiException(0xC0000022L, SMB2MessageCommandCode.SMB2_CREATE, null)
        try {
            library().trash(wedding.photo("IMG_1.jpg"), withCompanions = true)
            fail("expected DENIED")
        } catch (e: LibraryException) {
            assertEquals(LibraryFailure.DENIED, e.failure)
        }
        assertEquals(5, names("2024", "Wedding").size)
    }

    @Test
    fun aPhotoThatCannotMoveLeavesNoEmptyBatchBehind() = runTest {
        wedding()
        fake.files.remove(listOf("2024", "Wedding", "IMG_1.jpg")) // gone meanwhile
        fake.directories[listOf("2024", "Wedding")] = fake.directories[listOf("2024", "Wedding")]!!.filterNot { it.name == "IMG_1.jpg" }
        try {
            library().trash(wedding.photo("IMG_1.jpg"), withCompanions = true)
            fail("expected a failure")
        } catch (e: LibraryException) {
            // expected
        }
        assertEquals(emptySet<String>(), names(trash))
        assertEquals(setOf("IMG_1.CR3", "IMG_1.xmp", "IMG_10.jpg", "IMG_10.CR3"), names("2024", "Wedding"))
    }

    @Test
    fun severalPhotosGoAsOneDeletionWithTheirCompanions() = runTest {
        wedding()
        val lib = library()
        val receipt = lib.trash(wedding, listOf("IMG_1.jpg", "IMG_10.jpg"), withCompanions = true)

        assertEquals(listOf("IMG_1.jpg", "IMG_10.jpg"), receipt.names)
        assertEquals(emptySet<String>(), names("2024", "Wedding"))
        assertEquals(5, names(trash, receipt.batch, "2024", "Wedding").size)
        assertEquals(listOf("IMG_1.CR3", "IMG_1.jpg", "IMG_1.xmp", "IMG_10.CR3", "IMG_10.jpg"), lib.list(shareId).single().names.sorted())
        lib.restore(receipt)
        assertEquals(5, names("2024", "Wedding").size)
    }

    @Test
    fun aFolderGoesWholeAndComesBack() = runTest {
        wedding()
        val lib = library()
        val receipt = lib.trash(FolderRef(shareId, listOf("2024")), listOf("Wedding"), withCompanions = true)

        assertEquals(emptySet<String>(), names("2024"))
        assertEquals(5, names(trash, receipt.batch, "2024", "Wedding").size)
        val item = lib.list(shareId).single()
        assertEquals(listOf("2024"), item.place)
        assertEquals(listOf("Wedding"), item.names)
        assertEquals(500L, item.bytes)
        assertTrue("contents are never opened", fake.openedFiles.isEmpty())

        lib.restore(receipt)
        assertEquals(setOf("Wedding"), names("2024"))
        assertEquals(5, names("2024", "Wedding").size)
    }

    @Test
    fun whatCannotMoveStaysAndTheRestGoes() = runTest {
        wedding()
        val receipt = library().trash(wedding, listOf("gone.jpg", "IMG_10.jpg"), withCompanions = false)
        assertEquals(listOf("IMG_10.jpg"), receipt.names)
        assertEquals(setOf("IMG_10.jpg"), names(trash, receipt.batch, "2024", "Wedding"))
    }

    @Test
    fun companionsAreFoundByName() {
        val yes = listOf("IMG_1.CR3", "img_1.nef", "IMG_1.xmp", "IMG_1.CR3.xmp", "IMG_1.jpg.xmp", "IMG_1.ARW", "IMG_1.dng")
        val no = listOf("IMG_1.jpg", "IMG_10.CR3", "IMG_1.png", "IMG_1.txt", "IMG_1", "IMG_1 copy.CR3", "XIMG_1.CR3")
        yes.forEach { assertTrue(it, Companions.isCompanion("IMG_1.jpg", it)) }
        no.forEach { assertFalse(it, Companions.isCompanion("IMG_1.jpg", it)) }
    }
}
