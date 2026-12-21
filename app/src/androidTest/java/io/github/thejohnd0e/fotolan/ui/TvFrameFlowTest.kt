package io.github.thejohnd0e.fotolan.ui

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.thejohnd0e.fotolan.ui.tv.TvRoot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** TV photo frame driven by the remote only: D-pad, OK (center) and Back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TvFrameFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val deps = FakeAppDependencies()

    /** The share has photos of its own, so its first card is the share itself. */
    private val rootCard = TestTags.home(HomeKeys.folder(deps.root))

    private fun pressBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun node(tag: String) = compose.onNodeWithTag(tag)

    private fun waitFocused(tag: String) {
        try {
            compose.waitUntil(5_000) { runCatching { node(tag).assertIsFocused() }.isSuccess }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            val focused = compose.onAllNodes(androidx.compose.ui.test.isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
                .map { node -> node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null } to node.id }
            throw AssertionError("$tag not focused; focused nodes: $focused", e)
        }
    }

    private fun waitExists(tag: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun SemanticsNodeInteraction.press(key: Key) = performKeyInput { pressKey(key) }

    private fun keepsScreenOn(): Boolean {
        fun View.any(): Boolean = keepScreenOn || (this is ViewGroup && (0 until childCount).any { getChildAt(it).any() })
        var result = false
        compose.runOnUiThread { result = compose.activity.window.decorView.any() }
        return result
    }

    private fun openShareOnTv() {
        waitFocused(rootCard)
        node(rootCard).press(Key.DirectionCenter)
        waitFocused(TestTags.entry("d:Sub"))
    }

    /** Up from the first entry lands on the action row's first button. */
    private fun goToStartAction() {
        node(TestTags.entry("d:Sub")).press(Key.DirectionUp)
        waitFocused(TestTags.FRAME_START)
    }

    @Test
    fun slideshowFromFolderKeepsScreenOnAndBackReturnsToTheStartAction() {
        compose.setContent { TvRoot(deps) }
        openShareOnTv()

        goToStartAction()
        node(TestTags.FRAME_START).press(Key.DirectionCenter)
        waitExists(TestTags.FRAME)
        compose.waitUntil(5_000) { synchronized(deps.loads) { deps.loads.isNotEmpty() } }
        assertTrue("only the root folder's photos", synchronized(deps.loads) { deps.loads.all { it.folder == deps.root } })
        compose.waitUntil(5_000) { keepsScreenOn() }

        // OK pauses and says so; the screen may turn off. OK again goes on.
        node(TestTags.FRAME).press(Key.DirectionCenter)
        waitExists(TestTags.FRAME_PAUSED)
        compose.waitUntil(5_000) { !keepsScreenOn() }
        node(TestTags.FRAME).press(Key.DirectionCenter)
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(TestTags.FRAME_PAUSED)).fetchSemanticsNodes().isEmpty() && keepsScreenOn() }

        pressBack()
        waitFocused(TestTags.FRAME_START)
        compose.waitUntil(5_000) { !keepsScreenOn() }
        val loads = synchronized(deps.loads) { deps.loads.size }
        Thread.sleep(6_000)
        assertEquals("playback stopped on Back", loads, synchronized(deps.loads) { deps.loads.size })
    }

    @Test
    fun aFolderBecomesAFavouriteByItsButton() {
        compose.setContent { TvRoot(deps) }
        openShareOnTv()
        goToStartAction()
        node(TestTags.FRAME_START).press(Key.DirectionRight)
        waitFocused(TestTags.FOLDER_FAVORITE)
        node(TestTags.FOLDER_FAVORITE).press(Key.DirectionCenter)
        compose.waitUntil(5_000) { runBlocking { deps.frameSettings.savedFolders.first() } == listOf(deps.root) }
        waitFocused(TestTags.FOLDER_FAVORITE)

        // Back returns to the card that was opened, although there is a new row above it now.
        pressBack()
        waitFocused(rootCard)
        node(TestTags.home(HomeKeys.favorite(deps.root))).assertIsDisplayed()
    }

    @Test
    fun startupIsOffByDefault() {
        compose.setContent { TvRoot(deps, freshLaunch = true) }
        waitFocused(rootCard)
        assertTrue(compose.onAllNodes(hasTestTag(TestTags.FRAME)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun startupFolderPlaysOnAFreshLaunchOnly() {
        runBlocking { deps.frameSettings.setStartup(deps.root) }
        compose.setContent { TvRoot(deps, freshLaunch = true) }
        waitExists(TestTags.FRAME)
        compose.waitUntil(5_000) { synchronized(deps.loads) { deps.loads.isNotEmpty() } }

        pressBack()
        // It is a favourite, and those come first on the home screen.
        waitFocused(TestTags.home(HomeKeys.favorite(deps.root)))
    }

    @Test
    fun startupWithoutFreshLaunchStaysHome() {
        runBlocking { deps.frameSettings.setStartup(deps.root) }
        compose.setContent { TvRoot(deps, freshLaunch = false) }
        waitFocused(TestTags.home(HomeKeys.favorite(deps.root)))
        Thread.sleep(1_000)
        assertTrue(compose.onAllNodes(hasTestTag(TestTags.FRAME)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun missingStartupFolderReturnsHomeWithAnExplanation() {
        val gone = deps.root.child("gone")
        runBlocking { deps.frameSettings.setStartup(gone) }
        compose.setContent { TvRoot(deps, freshLaunch = true) }
        waitExists(TestTags.STARTUP_NOTICE)
        node(TestTags.STARTUP_NOTICE).assertIsDisplayed()
        waitFocused(TestTags.home(HomeKeys.favorite(gone)))
        assertTrue(compose.onAllNodes(hasTestTag(TestTags.FRAME)).fetchSemanticsNodes().isEmpty())
        assertFalse(keepsScreenOn())
    }

    @Test
    fun slideshowSettingsAreChangedWithTheRemote() {
        compose.setContent { TvRoot(deps) }
        waitFocused(rootCard)
        node(rootCard).press(Key.DirectionDown)
        waitFocused(TestTags.SHARES_ADD)
        node(TestTags.SHARES_ADD).press(Key.DirectionRight)
        waitFocused(TestTags.SLIDE_ORDER)
        node(TestTags.SLIDE_ORDER).press(Key.DirectionCenter)
        compose.waitUntil(5_000) { runBlocking { !deps.frameSettings.slideshow.first().shuffle } }
        node(TestTags.SLIDE_ORDER).press(Key.DirectionRight)
        waitFocused(TestTags.SLIDE_TIME)
        node(TestTags.SLIDE_TIME).press(Key.DirectionCenter)
        compose.waitUntil(5_000) { runBlocking { deps.frameSettings.slideshow.first().seconds == 10 } }
        waitFocused(TestTags.SLIDE_TIME)
    }
}
