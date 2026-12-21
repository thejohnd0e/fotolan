package io.github.thejohnd0e.fotolan.thumbs

import io.github.thejohnd0e.fotolan.library.FileStamp
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.PhotoRef
import io.github.thejohnd0e.fotolan.library.ShareId
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ThumbnailStoreTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val directory by lazy { File(temporary.root, "thumbnails") }
    private var now = 1_700_000_000_000L
    private val root = FolderRef.root(ShareId("s"))
    private val stamp = FileStamp(size = 10, modifiedMillis = 20)
    private fun photo(name: String, folder: FolderRef = root, stamp: FileStamp? = this.stamp) = PhotoRef(folder, name, stamp)
    private fun store(maxBytes: Long = 1_000) = ThumbnailStore(directory, maxBytes) { now }
    private fun stored() = directory.walkTopDown().filter { it.isFile }.toList()

    @Test
    fun aThumbnailBelongsToOneVersionOfOneFile() {
        val bytes = byteArrayOf(1, 2, 3)
        store().write(photo("a.jpg"), bytes)

        assertArrayEquals("also after a restart", bytes, store().read(photo("a.jpg")))
        assertNull("the file was changed", store().read(photo("a.jpg", stamp = stamp.copy(size = 11))))
        assertNull("the file was changed", store().read(photo("a.jpg", stamp = stamp.copy(modifiedMillis = 21))))
        assertNull(store().read(photo("A.jpg")))
        assertNull(store().read(photo("a.jpg", root.child("Sub"))))
        assertNull(store().read(photo("a.jpg", FolderRef.root(ShareId("other")))))

        store().write(photo("a.jpg"), byteArrayOf(4))
        assertArrayEquals(byteArrayOf(4), store().read(photo("a.jpg")))
        assertEquals("no leftovers", 1, stored().size)
    }

    @Test
    fun androidMayEmptyTheCacheAtAnyTime() {
        val store = store()
        store.write(photo("a.jpg"), byteArrayOf(1))
        directory.deleteRecursively() // what Android does when storage runs low

        assertNull(store.read(photo("a.jpg")))
        store.write(photo("b.jpg"), byteArrayOf(2))
        assertArrayEquals(byteArrayOf(2), store.read(photo("b.jpg")))
    }

    @Test
    fun withoutAVersionNothingIsStored() {
        store().write(photo("a.jpg", stamp = null), byteArrayOf(1))
        assertNull(store().read(photo("a.jpg", stamp = null)))
        assertEquals(emptyList<File>(), stored())
    }

    @Test
    fun theLongestUnusedGoFirstWhenThereIsTooMuch() {
        val store = store(maxBytes = 1_000)
        for (i in 0 until 10) {
            store.write(photo("$i.jpg"), ByteArray(100))
            now += 24 * 60 * 60_000
        }
        assertEquals("exactly at the limit", 10, stored().size)

        store.read(photo("0.jpg")) // used again
        now += 1_000
        store.write(photo("new.jpg"), ByteArray(100))

        assertTrue("${stored().sumOf { it.length() }} bytes", stored().sumOf { it.length() } <= 800)
        assertNotNull(store.read(photo("0.jpg")))
        assertNotNull(store.read(photo("new.jpg")))
        assertNotNull(store.read(photo("9.jpg")))
        assertNull(store.read(photo("1.jpg")))
        assertNull(store.read(photo("2.jpg")))
    }

    @Test
    fun theLimitCountsWhatIsThereFromBefore() {
        store().write(photo("old.jpg"), ByteArray(900))
        now += 1_000
        store().write(photo("new.jpg"), ByteArray(200))
        assertNull(store().read(photo("old.jpg")))
        assertNotNull(store().read(photo("new.jpg")))
    }

    @Test
    fun aRemovedShareLeavesNothingBehind() {
        val store = store()
        val kept = photo("a.jpg", FolderRef.root(ShareId("other")))
        store.write(photo("a.jpg"), ByteArray(5))
        store.write(photo("b.jpg", root.child("Sub")), ByteArray(5))
        store.write(kept, ByteArray(5))

        store.forget(root.shareId)

        assertNull(store.read(photo("a.jpg")))
        assertNull(store.read(photo("b.jpg", root.child("Sub"))))
        assertNotNull(store.read(kept))
        assertEquals(1, stored().size)
    }

    @Test
    fun namesOnDiskSayNothingAboutThePhotos() {
        store().write(photo("Паспорт.jpg", root.child("Документы")), ByteArray(5))
        val path = stored().single().relativeTo(directory).path
        assertTrue(path, path.matches(Regex("[0-9a-f]{40}[/\\\\][0-9a-f]{40}")))
    }

    @Test
    fun aDirectoryThatCannotBeWrittenIsNotAnError() {
        directory.writeText("a file in the way")
        store().write(photo("a.jpg"), ByteArray(5))
        assertNull(store().read(photo("a.jpg")))
    }
}
