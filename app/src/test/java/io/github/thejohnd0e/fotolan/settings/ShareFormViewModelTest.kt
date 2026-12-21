@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.settings

import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ShareFormViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val store = ConnectionStore(InMemoryPreferencesDataStore(), FakeCipher())



    @Test
    fun newAccountShareNeedsHostShareUserAndPassword() = runTest(main.dispatcher.scheduler) {
        val vm = ShareFormViewModel(store)
        vm.start(null)
        advanceUntilIdle()

        vm.update { it.copy(host = "nas local", shareName = "a/../b") }
        vm.save()
        advanceUntilIdle()
        assertEquals(setOf(FormError.HOST, FormError.SHARE, FormError.USERNAME, FormError.PASSWORD), vm.state.value.errors)
        assertTrue(store.shares.first().isEmpty())

        vm.update { it.copy(host = "192.168.1.20", shareName = "photos", username = "anna", password = "pw") }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        val saved = store.shares.first().single()
        assertEquals(saved.id, vm.state.value.saved)
        assertEquals(ShareProfile(saved.id, "192.168.1.20", "photos", "anna", null), saved)
        assertArrayEquals("pw".toCharArray(), store.credentials(saved.id).password)
    }

    @Test
    fun guestShareStoresNoPasswordEvenIfOneWasTyped() = runTest(main.dispatcher.scheduler) {
        val vm = ShareFormViewModel(store)
        vm.start(null)
        advanceUntilIdle()
        vm.update { ShareForm(host = "nas", shareName = "public", guest = true, username = "ignored", password = "ignored") }
        vm.save()
        advanceUntilIdle()

        val saved = store.shares.first().single()
        assertTrue(saved.isGuest)
        assertNull(store.credentials(saved.id).password)
    }

    @Test
    fun editingKeepsTheSavedPasswordWhenTheFieldIsEmpty() = runTest(main.dispatcher.scheduler) {
        val id = ShareId("one")
        store.save(ShareProfile(id, "nas", "photos", "anna", "HOME"), "secret".toCharArray())
        val vm = ShareFormViewModel(store)
        vm.start(id)
        advanceUntilIdle()

        val state = vm.state.value
        assertTrue(state.editing && state.hasSavedPassword)
        assertEquals(ShareForm(host = "nas", shareName = "photos", username = "anna", domain = "HOME"), state.form)

        vm.update { it.copy(host = "nas.home") }
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertEquals("nas.home", store.credentials(id).profile.host)
        assertArrayEquals("secret".toCharArray(), store.credentials(id).password)
    }

    @Test
    fun deleteNeedsASecondPress() = runTest(main.dispatcher.scheduler) {
        val id = ShareId("one")
        store.save(ShareProfile(id, "nas", "photos", null, null), null)
        val forgotten = mutableListOf<ShareId>()
        val vm = ShareFormViewModel(store) { forgotten += it }
        vm.start(id)
        advanceUntilIdle()

        vm.delete()
        advanceUntilIdle()
        assertTrue(vm.state.value.deleteArmed)
        assertFalse(vm.state.value.done)
        assertEquals(1, store.shares.first().size)

        vm.delete()
        advanceUntilIdle()
        assertTrue(vm.state.value.done)
        assertNull("nothing was saved", vm.state.value.saved)
        assertTrue(store.shares.first().isEmpty())
        assertEquals("saved folders of the share are forgotten too", listOf(id), forgotten)
    }

    @Test
    fun theFormShowsAndSavesAFolderInsideAShareAsAPath() = runTest(main.dispatcher.scheduler) {
        val id = ShareId("summer")
        store.save(ShareProfile(id, "nas", "photos", null, null, folder = listOf("2024", "Лето")), null)
        val vm = ShareFormViewModel(store)
        vm.start(id)
        advanceUntilIdle()
        assertEquals("photos/2024/Лето", vm.state.value.form.shareName)

        vm.update { it.copy(shareName = "photos\\2023") }
        vm.save()
        advanceUntilIdle()
        val saved = store.credentials(id).profile
        assertEquals("photos", saved.shareName)
        assertEquals(listOf("2023"), saved.folder)
    }
}
