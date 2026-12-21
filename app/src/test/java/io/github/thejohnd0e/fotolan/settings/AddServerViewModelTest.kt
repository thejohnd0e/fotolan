@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.thejohnd0e.fotolan.settings

import io.github.thejohnd0e.fotolan.discovery.FinderState
import io.github.thejohnd0e.fotolan.discovery.FoundServer
import io.github.thejohnd0e.fotolan.discovery.ServerFinder
import io.github.thejohnd0e.fotolan.library.LibraryException
import io.github.thejohnd0e.fotolan.library.LibraryFailure
import io.github.thejohnd0e.fotolan.smb.ShareEnumException
import io.github.thejohnd0e.fotolan.smb.FolderLister
import io.github.thejohnd0e.fotolan.smb.ShareLister
import io.github.thejohnd0e.fotolan.smb.SharedFolder
import io.github.thejohnd0e.fotolan.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AddServerViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val nas = FoundServer("192.168.1.10", "NAS")
    private val logins = mutableListOf<String>()
    private var refuseList = false
    private val lister = ShareLister { login ->
        logins += "${login.username}:${login.password?.let(::String)}"
        if (login.username != null && String(login.password!!) != "secret") throw LibraryException(LibraryFailure.AUTH)
        if (refuseList) throw ShareEnumException("refused")
        listOf(SharedFolder("Фото", 0), SharedFolder("Семья", 0), SharedFolder("C$", 0x80000000.toInt()))
    }
    private val tree = mapOf(
        listOf("Фото") to listOf("2023", "2024"),
        listOf("Фото", "2024") to listOf("Лето"),
        listOf("Фото", "2024", "Лето") to emptyList(),
    )
    private val folderLister = FolderLister { login, share, path ->
        logins += "${login.username}:${login.password?.let(::String)}"
        tree[listOf(share) + path] ?: throw LibraryException(LibraryFailure.MISSING)
    }
    private val store = ConnectionStore(InMemoryPreferencesDataStore(), FakeCipher())

    private fun viewModel() =
        AddServerViewModel(ServerFinder { flowOf(FinderState(listOf(nas), searching = false)) }, lister, folderLister, store, main.dispatcher)

    @Test
    fun anAccountSignsInChoosesFoldersAndSavesOneServerEach() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(listOf(nas), vm.state.value.finder.servers)

        vm.choose(nas)
        vm.signIn(guest = false)
        assertEquals(AddStep.PASSWORD, vm.state.value.step)
        vm.connect()
        assertTrue("both fields are needed", vm.state.value.incomplete)
        assertTrue(logins.isEmpty())

        vm.update(username = "family", password = "wrong")
        vm.connect()
        advanceUntilIdle()
        assertEquals(LibraryFailure.AUTH, vm.state.value.failure)
        assertEquals("a wrong password is never tried as a guest", listOf("family:wrong"), logins)

        vm.update(password = "secret")
        vm.connect()
        advanceUntilIdle()
        assertEquals(AddStep.SHARES, vm.state.value.step)
        assertEquals("hidden shares are left out", listOf("Фото", "Семья"), vm.state.value.shares)
        assertEquals("of several folders none is chosen for the user", emptySet<String>(), vm.state.value.chosen)
        vm.save()
        advanceUntilIdle()
        assertTrue(store.shares.first().isEmpty())

        vm.toggle("Фото")
        vm.toggle("Семья")
        vm.save()
        advanceUntilIdle()
        val saved = store.shares.first()
        assertEquals(setOf("Фото", "Семья"), saved.map { it.shareName }.toSet())
        assertTrue(saved.all { it.host == nas.address && it.username == "family" })
        assertEquals(saved.map { it.id }.toSet(), vm.state.value.saved!!.toSet())
        assertEquals("secret", String(store.credentials(saved.first().id).password!!))
        assertEquals("", vm.state.value.password)
    }

    @Test
    fun aGuestIsChosenExplicitlyAndAHiddenFolderCanBeTyped() = runTest(main.dispatcher.scheduler) {
        refuseList = true
        val vm = viewModel()
        vm.choose(FoundServer("nas.local"))
        vm.signIn(guest = true)
        advanceUntilIdle()
        assertEquals(listOf("null:null"), logins)
        assertEquals(AddStep.SHARES, vm.state.value.step)
        assertNull("the server did not list its folders", vm.state.value.shares)

        vm.updateOther("photos/../2024")
        vm.save()
        assertTrue(vm.state.value.otherInvalid)
        vm.updateOther("family-photos")
        vm.save()
        advanceUntilIdle()
        val saved = store.shares.first().single()
        assertEquals("family-photos", saved.shareName)
        assertTrue(saved.isGuest)
    }

    @Test
    fun backGoesOneStepAtATime() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.choose(nas)
        vm.signIn(guest = false)
        assertTrue(vm.back())
        assertEquals(AddStep.HOW, vm.state.value.step)
        assertTrue(vm.back())
        assertEquals(AddStep.FIND, vm.state.value.step)
        assertFalse(vm.back())
    }

    @Test
    fun aFolderInsideAShareIsPickedByGoingThroughItsFolders() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.choose(nas)
        vm.signIn(guest = false)
        vm.update(username = "family", password = "secret")
        vm.connect()
        advanceUntilIdle()

        vm.browse("Фото")
        assertEquals(AddStep.FOLDER, vm.state.value.step)
        advanceUntilIdle()
        assertEquals(listOf("2023", "2024"), vm.state.value.folders)
        vm.enter("2024")
        advanceUntilIdle()
        vm.enter("Лето")
        advanceUntilIdle()
        assertEquals(listOf("Фото", "2024", "Лето"), vm.state.value.browsing)
        assertEquals(emptyList<String>(), vm.state.value.folders)
        assertTrue("Back goes one folder up", vm.back())
        advanceUntilIdle()
        assertEquals(listOf("Фото", "2024"), vm.state.value.browsing)
        assertEquals(listOf("Лето"), vm.state.value.folders)
        assertTrue("browsing signs in with the same account", logins.drop(1).all { it == "family:secret" })

        vm.pickHere()
        assertEquals(AddStep.SHARES, vm.state.value.step)
        assertEquals(setOf("Фото/2024"), vm.state.value.chosen)
        vm.toggle("Семья")
        vm.updateOther("Фото\\2023")
        vm.save()
        advanceUntilIdle()
        val saved = store.shares.first().associateBy { it.path }
        assertEquals(setOf("Фото/2024", "Семья", "Фото/2023"), saved.keys)
        assertEquals(listOf("2024"), saved.getValue("Фото/2024").folder)
        assertEquals("Фото", saved.getValue("Фото/2024").shareName)
        assertEquals("2024", saved.getValue("Фото/2024").title)
        assertEquals("192.168.1.10 › Фото", saved.getValue("Фото/2024").place)
    }

    @Test
    fun aFolderThatCannotBeReadIsSaidAndBackLeavesThePicking() = runTest(main.dispatcher.scheduler) {
        val vm = viewModel()
        vm.choose(nas)
        vm.signIn(guest = true)
        advanceUntilIdle()
        vm.browse("Семья")
        advanceUntilIdle()
        assertEquals(LibraryFailure.MISSING, vm.state.value.browseFailure)
        assertTrue(vm.back())
        assertEquals(AddStep.SHARES, vm.state.value.step)
        assertTrue(vm.state.value.chosen.isEmpty())
    }
}
