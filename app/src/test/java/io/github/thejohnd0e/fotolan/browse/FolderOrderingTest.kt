package io.github.thejohnd0e.fotolan.browse

import io.github.thejohnd0e.fotolan.library.FileStamp
import io.github.thejohnd0e.fotolan.library.FolderContents
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.library.SupportedPhotos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderOrderingTest {
    private val root = FolderRef.root(ShareId("s"))

    @Test
    fun foldersComeFirstAndPhotoOrderIsStable() {
        val folders = listOf("zeta", "Alpha", "beta", "Ёлка", "ёж").map(root::child)
        val photos = listOf("b.jpg", "a.jpg", "A.jpg", "C.png", "a.JPG", "Б.webp").map(root::photo)
        val expectedFolders = listOf("Alpha", "beta", "zeta", "ёж", "Ёлка")
        val expectedPhotos = listOf("A.jpg", "a.JPG", "a.jpg", "b.jpg", "C.png", "Б.webp")

        repeat(20) { seed ->
            val shuffled = FolderContents(folders.shuffled(java.util.Random(seed.toLong())), photos.shuffled(java.util.Random(seed + 99L)))
            val ordered = orderFolder(shuffled)
            assertEquals(expectedFolders, ordered.folders.map { it.segments.last() })
            assertEquals(expectedPhotos, ordered.photos.map { it.name })
        }

        val entries = orderFolder(FolderContents(folders, photos)).entries()
        assertTrue(entries.take(folders.size).all { it is FolderEntry.Folder })
        assertEquals("keys are unique", entries.size, entries.map { it.key }.toSet().size)
        assertNotEquals(FolderEntry.Photo(root.photo("A.jpg")).key, FolderEntry.Photo(root.photo("a.jpg")).key)
        assertNotEquals("a folder and a photo with the same name differ", FolderEntry.Folder(root.child("x")).key, FolderEntry.Photo(root.photo("x")).key)
    }

    @Test
    fun jpegPngWebpOnly() {
        for (name in listOf("a.jpg", "b.JPEG", "c.jpeg", "d.png", "e.WebP", "f.Jpg", "имя.jpg")) {
            assertTrue(name, SupportedPhotos.isSupported(name))
        }
        for (name in listOf("a.heic", "b.gif", "c.txt", "jpg", "d.jpg.txt", "e.", "f.raw", "g.mp4", "h.bmp")) {
            assertFalse(name, SupportedPhotos.isSupported(name))
        }
    }

    @Test
    fun photosCanBeOrderedByTheTimeTheyAppearedOrByName() {
        val root = FolderRef.root(ShareId("s"))
        // Copied last, though taken long ago: that is what "new" means in a folder.
        val copied = root.photo("b.jpg", FileStamp(1, modifiedMillis = 10, createdMillis = 300))
        val older = root.photo("a.jpg", FileStamp(1, modifiedMillis = 200, createdMillis = 100))
        val sameTime = root.photo("C.jpg", FileStamp(1, modifiedMillis = 200, createdMillis = 100))
        val onlyModified = root.photo("d.jpg", FileStamp(1, modifiedMillis = 150))
        val unknown = root.photo("0.jpg")
        val photos = listOf(unknown, sameTime, copied, older, onlyModified)

        assertEquals(listOf(copied, onlyModified, older, sameTime, unknown), PhotoOrder.NEWEST.sort(photos))
        assertEquals(listOf(older, sameTime, onlyModified, copied, unknown), PhotoOrder.OLDEST.sort(photos))
        assertEquals(listOf(unknown, older, copied, sameTime, onlyModified), PhotoOrder.NAME.sort(photos))
        assertEquals(PhotoOrder.NAME.sort(photos).reversed(), PhotoOrder.NAME_REVERSED.sort(photos))
        assertEquals(PhotoOrder.entries.toSet(), generateSequence(PhotoOrder.NAME) { it.next() }.take(4).toSet())
    }

    @Test
    fun foldersAreHiddenOnlyBesidePhotos() {
        val root = FolderRef.root(ShareId("s"))
        val both = FolderContents(listOf(root.child("A")), listOf(root.photo("a.jpg")))
        assertTrue(both.canHideFolders)
        assertEquals(both, both.visible(showFolders = true))
        assertEquals(FolderContents(emptyList(), both.photos), both.visible(showFolders = false))

        // Without photos the folders are all there is, and the only way further.
        val foldersOnly = FolderContents(both.folders, emptyList())
        assertFalse(foldersOnly.canHideFolders)
        assertEquals(foldersOnly, foldersOnly.visible(showFolders = false))
        assertFalse(FolderContents(emptyList(), both.photos).canHideFolders)
    }
}
