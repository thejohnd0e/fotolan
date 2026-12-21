package io.github.thejohnd0e.fotolan.ui

import androidx.compose.ui.test.onNodeWithText
import io.github.thejohnd0e.fotolan.ui.touch.TouchRoot
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasTestTag
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsProperties
import android.view.KeyEvent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.thejohnd0e.fotolan.ui.tv.TvRoot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Adding a server step by step: on TV with the remote only (D-pad moves, OK selects), and on touch. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AddServerFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val deps = FakeAppDependencies()

    private fun node(tag: String) = compose.onNodeWithTag(tag)

    private fun keyboardVisible(): Boolean {
        var visible = false
        compose.runOnUiThread {
            visible = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) ?: false
        }
        return visible
    }

    /**
     * What Back does on a TV while the keyboard is up: hide it and keep focus in the field. A focused
     * field raises the keyboard late (slowly on a cold emulator), so give it time to appear first.
     */
    private fun hideKeyboard() {
        runCatching { compose.waitUntil(5_000) { keyboardVisible() } }
        compose.runOnUiThread {
            val window = compose.activity.window
            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
        }
        compose.waitUntil(5_000) { !keyboardVisible() }
    }

    /** A real key event through the window, as a remote sends it (this also leaves touch mode). */
    private fun press(@Suppress("UNUSED_PARAMETER") tag: String, key: Key) {
        val code = when (key) {
            Key.DirectionDown -> KeyEvent.KEYCODE_DPAD_DOWN
            Key.DirectionUp -> KeyEvent.KEYCODE_DPAD_UP
            Key.DirectionCenter -> KeyEvent.KEYCODE_DPAD_CENTER
            Key.DirectionRight -> KeyEvent.KEYCODE_DPAD_RIGHT
            Key.Back -> KeyEvent.KEYCODE_BACK
            else -> error("unmapped $key")
        }
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        compose.waitForIdle()
    }

    private fun waitFocused(tag: String) {
        try {
            compose.waitUntil(5_000) { runCatching { node(tag).assertIsFocused() }.isSuccess }
        } catch (e: ComposeTimeoutException) {
            val focused = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
                .map { "${it.config.getOrElseNullable(SemanticsProperties.TestTag) { null }} ${it.config.getOrElseNullable(SemanticsProperties.Text) { null }} ${it.boundsInRoot}" }
            android.util.Log.e("FotoLANTest", compose.onRoot(useUnmergedTree = true).printToString())
            throw AssertionError("$tag not focused; focused: $focused", e)
        }
    }

    /**
     * Down from a text field to [to]. A field that got focus raises the keyboard, sometimes late, and
     * Down then goes to the keyboard: like a person with a remote, hide it (Back) and press again.
     */
    private fun downFromField(from: String, to: String) {
        repeat(3) {
            hideKeyboard()
            press(from, Key.DirectionDown)
            if (runCatching { compose.waitUntil(1_500) { runCatching { node(to).assertIsFocused() }.isSuccess } }.isSuccess) return
        }
        waitFocused(to)
    }

    private fun added(host: String) = runBlocking { deps.connectionStore.shares.first() }.filter { it.host == host }

    private fun openAddServer() {
        compose.setContent { TvRoot(deps) }
        waitFocused(TestTags.home(HomeKeys.folder(deps.root)))
        press(TestTags.home(HomeKeys.folder(deps.root)), Key.DirectionDown)
        waitFocused(TestTags.SHARES_ADD)
        press(TestTags.SHARES_ADD, Key.DirectionCenter)
    }

    @Test
    fun aFoundNasIsAddedAsAGuestWithTheRemoteOnly() {
        openAddServer()
        // The servers found come first, and focus is on the first.
        waitFocused(TestTags.found(deps.nas.address))
        press(TestTags.found(deps.nas.address), Key.DirectionCenter)
        waitFocused(TestTags.ADD_WITH_PASSWORD)
        press(TestTags.ADD_WITH_PASSWORD, Key.DirectionDown)
        waitFocused(TestTags.ADD_GUEST)
        press(TestTags.ADD_GUEST, Key.DirectionCenter)

        // Its folders, none chosen yet; OK chooses one.
        waitFocused(TestTags.addShare("Фото"))
        press(TestTags.addShare("Фото"), Key.DirectionCenter)
        press(TestTags.addShare("Фото"), Key.DirectionDown)
        waitFocused(TestTags.addShare("Семья"))
        press(TestTags.addShare("Семья"), Key.DirectionCenter)
        press(TestTags.addShare("Семья"), Key.DirectionDown)
        waitFocused(TestTags.ADD_OTHER)
        downFromField(TestTags.ADD_OTHER, TestTags.ADD_DONE)
        press(TestTags.ADD_DONE, Key.DirectionCenter)

        compose.waitUntil(5_000) { added(deps.nas.address).size == 2 }
        assertEquals(setOf("Фото", "Семья"), added(deps.nas.address).map { it.shareName }.toSet())
        assertTrue(added(deps.nas.address).all { it.isGuest })
        assertEquals(listOf("${deps.nas.address}:null"), deps.shareLogins)
        compose.waitUntil(5_000) { runCatching { node(TestTags.HOME).assertExists() }.isSuccess }
    }

    @Test
    fun aTypedAddressWithAPasswordAndAFolderTheServerDoesNotList() {
        openAddServer()
        waitFocused(TestTags.found(deps.nas.address))
        press(TestTags.found(deps.nas.address), Key.DirectionDown)
        press(TestTags.found(deps.pc.address), Key.DirectionDown)
        waitFocused(TestTags.ADD_MANUAL)
        press(TestTags.ADD_MANUAL, Key.DirectionCenter)

        // The address field opens focused, and Down/Up leave a text field.
        waitFocused(TestTags.FORM_HOST)
        node(TestTags.FORM_HOST).performTextInput(deps.pc.address)
        downFromField(TestTags.FORM_HOST, TestTags.ADD_NEXT)
        press(TestTags.ADD_NEXT, Key.DirectionCenter)

        waitFocused(TestTags.ADD_WITH_PASSWORD)
        press(TestTags.ADD_WITH_PASSWORD, Key.DirectionCenter)
        waitFocused(TestTags.ADD_USERNAME)
        node(TestTags.ADD_USERNAME).performTextInput("family")
        downFromField(TestTags.ADD_USERNAME, TestTags.ADD_PASSWORD)
        node(TestTags.ADD_PASSWORD).performTextInput("secret")
        downFromField(TestTags.ADD_PASSWORD, TestTags.ADD_CONNECT)
        press(TestTags.ADD_CONNECT, Key.DirectionCenter)

        // The PC signs in but does not list its folders: the name is typed.
        waitFocused(TestTags.ADD_OTHER)
        node(TestTags.ADD_OTHER).performTextInput("pictures")
        downFromField(TestTags.ADD_OTHER, TestTags.ADD_DONE)
        press(TestTags.ADD_DONE, Key.DirectionCenter)

        compose.waitUntil(5_000) { added(deps.pc.address).isNotEmpty() }
        val profile = added(deps.pc.address).single()
        assertEquals("pictures", profile.shareName)
        assertEquals("family", profile.username)
        assertEquals("secret", runBlocking { String(deps.connectionStore.credentials(profile.id).password!!) })
        // Focus goes to the new server. It is empty, so all there is are its settings.
        waitFocused(TestTags.home(HomeKeys.settings(profile.id)))
    }

    private fun waitExists(tag: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun touchAWrongPasswordIsSaidAndTheRightOneShowsTheFolders() {
        runBlocking { deps.connectionStore.remove(deps.share.id) }
        compose.setContent { TouchRoot(deps) }
        waitExists(TestTags.SHARES_ADD)
        node(TestTags.SHARES_ADD).performClick()
        waitExists(TestTags.found(deps.nas.address))
        node(TestTags.found(deps.nas.address)).performClick()
        node(TestTags.ADD_WITH_PASSWORD).performClick()

        node(TestTags.ADD_USERNAME).performTextInput("family")
        node(TestTags.ADD_PASSWORD).performTextInput("wrong")
        node(TestTags.ADD_CONNECT).performClick()
        waitExists(TestTags.ADD_FAILURE)
        assertEquals("never tried as a guest", listOf("${deps.nas.address}:family"), deps.shareLogins)

        node(TestTags.ADD_PASSWORD).performTextReplacement("secret")
        node(TestTags.ADD_CONNECT).performClick()
        waitExists(TestTags.addShare("Фото"))
        node(TestTags.addShare("Фото")).assertIsOff()
        node(TestTags.addShare("Фото")).performClick()
        node(TestTags.addShare("Фото")).assertIsOn()
        node(TestTags.addShare("Семья")).assertIsOff()
        node(TestTags.ADD_DONE).performClick()

        compose.waitUntil(5_000) { added(deps.nas.address).isNotEmpty() }
        assertEquals("Фото", added(deps.nas.address).single().shareName)
        waitExists(TestTags.HOME)
    }

    @Test
    fun aFolderInsideAShareIsPickedWithTheRemote() {
        openAddServer()
        waitFocused(TestTags.found(deps.nas.address))
        press(TestTags.found(deps.nas.address), Key.DirectionCenter)
        waitFocused(TestTags.ADD_WITH_PASSWORD)
        press(TestTags.ADD_WITH_PASSWORD, Key.DirectionDown)
        waitFocused(TestTags.ADD_GUEST)
        press(TestTags.ADD_GUEST, Key.DirectionCenter)

        // Right of a share is the way into it.
        waitFocused(TestTags.addShare("Фото"))
        press(TestTags.addShare("Фото"), Key.DirectionRight)
        waitFocused(TestTags.addBrowse("Фото"))
        press(TestTags.addBrowse("Фото"), Key.DirectionCenter)
        waitFocused(TestTags.ADD_PICK)
        press(TestTags.ADD_PICK, Key.DirectionDown)
        waitFocused(TestTags.addFolder("2023"))
        press(TestTags.addFolder("2023"), Key.DirectionDown)
        waitFocused(TestTags.addFolder("2024"))
        press(TestTags.addFolder("2024"), Key.DirectionCenter)
        waitExists(TestTags.addFolder("Лето"))
        // Back is one folder up, not out of the steps.
        press(TestTags.ADD_PICK, Key.Back)
        waitExists(TestTags.addFolder("2023"))
        waitFocused(TestTags.ADD_PICK)
        press(TestTags.ADD_PICK, Key.DirectionDown)
        press(TestTags.addFolder("2023"), Key.DirectionDown)
        waitFocused(TestTags.addFolder("2024"))
        press(TestTags.addFolder("2024"), Key.DirectionCenter)
        waitExists(TestTags.addFolder("Лето"))
        waitFocused(TestTags.ADD_PICK)
        press(TestTags.ADD_PICK, Key.DirectionCenter)

        // Back on the list: the folder stands chosen under its share.
        waitFocused(TestTags.addShare("Фото"))
        node(TestTags.addShare("Фото/2024")).assertIsOn()
        node(TestTags.addShare("Фото")).assertIsOff()
        press(TestTags.addShare("Фото"), Key.DirectionDown)
        waitFocused(TestTags.addShare("Фото/2024"))
        press(TestTags.addShare("Фото/2024"), Key.DirectionDown)
        waitFocused(TestTags.addShare("Семья"))
        press(TestTags.addShare("Семья"), Key.DirectionDown)
        waitFocused(TestTags.ADD_OTHER)
        downFromField(TestTags.ADD_OTHER, TestTags.ADD_DONE)
        press(TestTags.ADD_DONE, Key.DirectionCenter)

        compose.waitUntil(5_000) { added(deps.nas.address).isNotEmpty() }
        val profile = added(deps.nas.address).single()
        assertEquals("Фото", profile.shareName)
        assertEquals(listOf("2024"), profile.folder)
        // Focus goes to the new entry, called by its folder. It is empty, so all there is are its settings.
        waitFocused(TestTags.home(HomeKeys.settings(profile.id)))
        compose.onNodeWithText("2024").assertExists()
    }

    @Test
    fun touchAWholeShareAndAFolderInsideAnotherAreAddedTogether() {
        runBlocking { deps.connectionStore.remove(deps.share.id) }
        compose.setContent { TouchRoot(deps) }
        waitExists(TestTags.SHARES_ADD)
        node(TestTags.SHARES_ADD).performClick()
        waitExists(TestTags.found(deps.nas.address))
        node(TestTags.found(deps.nas.address)).performClick()
        node(TestTags.ADD_GUEST).performClick()

        waitExists(TestTags.addBrowse("Фото"))
        node(TestTags.addShare("Семья")).performClick()
        node(TestTags.addBrowse("Фото")).performClick()
        waitExists(TestTags.addFolder("2024"))
        node(TestTags.addFolder("2024")).performClick()
        waitExists(TestTags.addFolder("Лето"))
        node(TestTags.addFolder("Лето")).performClick()
        waitExists(TestTags.ADD_PICK)
        node(TestTags.ADD_PICK).performClick()

        waitExists(TestTags.addShare("Фото/2024/Лето"))
        node(TestTags.addShare("Фото/2024/Лето")).assertIsOn()
        node(TestTags.addShare("Семья")).assertIsOn()
        node(TestTags.ADD_DONE).performClick()

        compose.waitUntil(5_000) { added(deps.nas.address).size == 2 }
        assertEquals(setOf("Семья", "Фото/2024/Лето"), added(deps.nas.address).map { it.path }.toSet())
        waitExists(TestTags.HOME)
        compose.onNodeWithText("Лето").assertExists()
    }
}

