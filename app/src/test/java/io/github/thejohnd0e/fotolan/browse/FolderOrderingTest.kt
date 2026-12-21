package io.github.thejohnd0e.fotolan.browse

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
}
