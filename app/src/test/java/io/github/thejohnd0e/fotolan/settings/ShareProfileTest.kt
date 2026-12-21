package io.github.thejohnd0e.fotolan.settings

import io.github.thejohnd0e.fotolan.library.ShareId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ShareProfileTest {
    @Test
    fun aTypedPathIsTheShareAndTheFoldersInIt() {
        assertEquals(listOf("Фото"), ShareProfile.splitPath(" Фото "))
        assertEquals(listOf("Фото", "2024", "Лето"), ShareProfile.splitPath("/Фото/2024\\Лето/"))
        assertEquals(listOf("My Photos", "Day 1"), ShareProfile.splitPath("My Photos / Day 1"))
        assertNull(ShareProfile.splitPath(""))
        assertNull(ShareProfile.splitPath(" / "))
        assertNull("no way up", ShareProfile.splitPath("Фото/../C$"))
        assertNull(ShareProfile.splitPath("Фото/a:b"))
    }

    @Test
    fun anEntryIsCalledByItsFolderAndSaysWhereItIs() {
        val share = ShareProfile(ShareId("a"), "nas", "Фото", null, null)
        assertEquals("Фото", share.title)
        assertEquals("nas", share.place)
        assertEquals("Фото", share.path)
        val summer = share.copy(folder = listOf("2024", "Лето"))
        assertEquals("Лето", summer.title)
        assertEquals("nas › Фото › 2024", summer.place)
        assertEquals("Фото/2024/Лето", summer.path)
        assertThrows(IllegalArgumentException::class.java) { share.copy(folder = listOf("..")) }
    }
}
