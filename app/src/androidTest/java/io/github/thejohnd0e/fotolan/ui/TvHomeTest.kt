package io.github.thejohnd0e.fotolan.ui

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.library.ShareId
import io.github.thejohnd0e.fotolan.settings.ShareProfile
import io.github.thejohnd0e.fotolan.ui.tv.TvRoot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The home screen and the folder menu with real key events, as a remote sends them: a held OK repeats until released. */
@RunWith(AndroidJUnit4::class)
class TvHomeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val deps = FakeAppDependencies()
    private val sub = deps.root.child("Sub")
    private val rootCard = TestTags.home(HomeKeys.folder(deps.root))
    private val subCard = TestTags.home(HomeKeys.folder(sub))

    private fun favoriteCard(folder: FolderRef) = TestTags.home(HomeKeys.favorite(folder))
    private fun favorites() = runBlocking { deps.frameSettings.savedFolders.first() }
    private fun startup() = runBlocking { deps.frameSettings.startupFolder.first() }
    private fun exists(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    /** Key and the card focused after it, for a failure message. */
    private val trail = mutableListOf<String>()

    private fun focusedTag() = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
        .joinToString { it.config.getOrElseNullable(SemanticsProperties.TestTag) { null }.toString() }

    private fun press(code: Int) {
        instrumentation.sendKeyDownUpSync(code)
        compose.waitForIdle()
        trail += "${KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")} -> ${focusedTag()}"
    }

    private fun hold(code: Int) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, repeat: Int) =
            instrumentation.sendKeySync(KeyEvent(start, SystemClock.uptimeMillis(), action, code, repeat))
        send(KeyEvent.ACTION_DOWN, 0)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        repeat(3) { send(KeyEvent.ACTION_DOWN, it + 1) }
        send(KeyEvent.ACTION_UP, 0)
        compose.waitForIdle()
    }

    private fun waitFocused(tag: String) {
        try {
            compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(tag).assertIsFocused() }.isSuccess }
        } catch (e: ComposeTimeoutException) {
            fun places(matcher: SemanticsMatcher) = compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes()
                .map { "${it.config.getOrElseNullable(SemanticsProperties.TestTag) { null }} ${it.boundsInRoot}" }
            throw AssertionError("$tag not focused; focused: ${places(isFocused())}, all cards: ${places(isFocusable())}, keys: $trail", e)
        }
    }

    @Test
    fun holdingOkOpensTheMenuAndLettingGoChoosesNothing() {
        compose.setContent { TvRoot(deps) }
        waitFocused(rootCard)

        hold(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(TestTags.MENU_SLIDESHOW)
        assertFalse("the folder did not open", exists(TestTags.ENTRIES))
        assertFalse("the slideshow did not start", exists(TestTags.FRAME))

        // Focus stays in the menu.
        press(KeyEvent.KEYCODE_DPAD_UP)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitFocused(TestTags.MENU_SLIDESHOW)
        repeat(4) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        waitFocused(TestTags.MENU_STARTUP)

        // Back closes only the menu, and the card works at the first press.
        press(KeyEvent.KEYCODE_BACK)
        waitFocused(rootCard)
        assertFalse(exists(TestTags.MENU_SLIDESHOW))
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(TestTags.entry("d:Sub"))
        press(KeyEvent.KEYCODE_BACK)
        waitFocused(rootCard)
    }

    @Test
    fun favouritesComeAndGoAndFocusFollows() {
        compose.setContent { TvRoot(deps) }
        waitFocused(rootCard)

        // The Menu key opens the same menu. "Add to favourites" is below "Slideshow".
        press(KeyEvent.KEYCODE_MENU)
        waitFocused(TestTags.MENU_SLIDESHOW)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitFocused(TestTags.MENU_FAVORITE)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { favorites() == listOf(deps.root) }
        waitFocused(rootCard)

        // "Sub" is empty: there is nothing to play, so the menu offers only to make it a favourite.
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFocused(subCard)
        hold(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(TestTags.MENU_FAVORITE)
        assertFalse(exists(TestTags.MENU_SLIDESHOW))
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { favorites() == listOf(deps.root, sub) }
        waitFocused(subCard)

        // A favourite opens like any folder, and Back returns to it.
        press(KeyEvent.KEYCODE_DPAD_UP) // to whichever is right above: on a narrow screen the row has scrolled
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitFocused(favoriteCard(deps.root))
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(TestTags.entry("d:Sub"))
        press(KeyEvent.KEYCODE_BACK)
        waitFocused(favoriteCard(deps.root))

        // Removing it passes focus to its neighbour, and removing the last one to the server below.
        hold(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(TestTags.MENU_SLIDESHOW)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(favoriteCard(sub))
        compose.waitUntil(5_000) { favorites() == listOf(sub) }
        hold(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(TestTags.MENU_FAVORITE)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { favorites().isEmpty() }
        waitFocused(rootCard)
    }

    @Test
    fun slideshowFromTheMenuReturnsToTheCard() {
        compose.setContent { TvRoot(deps) }
        waitFocused(rootCard)
        hold(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(TestTags.MENU_SLIDESHOW)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { exists(TestTags.FRAME) }
        press(KeyEvent.KEYCODE_BACK)
        waitFocused(rootCard)
    }

    @Test
    fun theStartupSlideshowIsSwitchedInTheMenu() {
        compose.setContent { TvRoot(deps) }
        waitFocused(rootCard)
        hold(KeyEvent.KEYCODE_DPAD_CENTER)
        repeat(2) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        waitFocused(TestTags.MENU_STARTUP)

        press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { startup() == deps.root }
        assertEquals("it is a favourite, too", listOf(deps.root), favorites())
        waitFocused(TestTags.MENU_STARTUP)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) { startup() == null }
        press(KeyEvent.KEYCODE_BACK)
        waitFocused(rootCard)
    }

    @Test
    fun aServerThatIsSwitchedOffCanBeTriedAgain() {
        deps.offline += deps.share.id
        compose.setContent { TvRoot(deps) }
        val retry = TestTags.home(HomeKeys.retry(deps.share.id))
        waitFocused(retry)

        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(retry) // still off

        deps.offline.clear()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(rootCard)
        assertFalse(exists(retry))
    }

    @Test
    fun focusIsVisibleWhileAServerIsBeingAsked() {
        deps.answering.value = false
        compose.setContent { TvRoot(deps) }
        waitFocused(TestTags.home(HomeKeys.server(deps.share.id)))
        press(KeyEvent.KEYCODE_DPAD_CENTER) // nothing to open yet
        deps.answering.value = true
        waitFocused(rootCard)
    }

    @Test
    fun focusThatMovedOnStaysWhenTheServerAnswers() {
        deps.answering.value = false
        compose.setContent { TvRoot(deps) }
        waitFocused(TestTags.home(HomeKeys.server(deps.share.id)))
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitFocused(TestTags.SHARES_ADD)
        deps.answering.value = true
        compose.waitUntil(5_000) { exists(rootCard) }
        compose.waitForIdle()
        waitFocused(TestTags.SHARES_ADD)
    }

    @Test
    fun oneServerIsOnAndTheOtherOff() {
        val off = ShareProfile(ShareId("off"), "old-nas", "zoo", null, null)
        deps.offline += off.id
        runBlocking {
            deps.connectionStore.save(off, null)
            deps.frameSettings.setSaved(deps.root, true)
        }
        compose.setContent { TvRoot(deps) }
        waitFocused(favoriteCard(deps.root))
        val retry = TestTags.home(HomeKeys.retry(off.id))
        repeat(2) {
            // Down to the last row and back; which button it is there depends on the screen.
            repeat(3) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
            press(KeyEvent.KEYCODE_DPAD_UP)
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            waitFocused(retry)
            press(KeyEvent.KEYCODE_DPAD_CENTER) // the row turns into cards and back into buttons
            waitFocused(retry)
            repeat(2) { press(KeyEvent.KEYCODE_DPAD_UP) }
            waitFocused(favoriteCard(deps.root))
        }
    }

    @Test
    fun withoutServersThereIsOneThingToDo() {
        runBlocking { deps.connectionStore.remove(deps.share.id) }
        compose.setContent { TvRoot(deps) }
        waitFocused(TestTags.SHARES_ADD)
        assertFalse(exists(TestTags.HOME))
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFocused(TestTags.found(deps.nas.address))
        assertTrue(deps.listed.isEmpty())
    }
}
