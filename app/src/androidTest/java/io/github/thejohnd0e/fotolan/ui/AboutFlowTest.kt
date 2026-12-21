package io.github.thejohnd0e.fotolan.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.thejohnd0e.fotolan.ui.touch.TouchRoot
import io.github.thejohnd0e.fotolan.ui.tv.TvRoot
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AboutFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val deps = FakeAppDependencies()

    private fun pressBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
    private fun shown(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(tag: String) = compose.waitUntil(5_000) { shown(tag) }
    private fun waitFocused(tag: String) = compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(tag).assertIsFocused() }.isSuccess }
    private fun press(tag: String, key: Key) = compose.onNodeWithTag(tag).performKeyInput { pressKey(key) }

    @Test
    fun touchAboutShowsTheVersionChecksAndOffersANewerOne() {
        compose.setContent { TouchRoot(deps) }
        waitFor(TestTags.HOME_ABOUT)
        compose.onNodeWithTag(TestTags.HOME_ABOUT).performClick()
        waitFor(TestTags.ABOUT)
        compose.onNodeWithTag(TestTags.ABOUT_VERSION).assertTextContains("0.6.0", substring = true)
        compose.onNodeWithTag(TestTags.ABOUT_GITHUB).performScrollTo().assertTextContains("github.com/thejohnd0e/fotolan", substring = true)

        compose.onNodeWithTag(TestTags.ABOUT_CHECK).performScrollTo().performClick()
        waitFor(TestTags.ABOUT_STATUS)
        compose.waitUntil(5_000) { deps.updater.state.value == io.github.thejohnd0e.fotolan.update.UpdateCheck.Latest }

        // Automatic checks are off in the fake; switching them on checks at once.
        compose.onNodeWithTag(TestTags.ABOUT_AUTO).performScrollTo().assertIsOff().performClick()
        compose.onNodeWithTag(TestTags.ABOUT_AUTO).assertIsOn()

        deps.published = "0.6.1"
        compose.onNodeWithTag(TestTags.ABOUT_CHECK).performScrollTo().performClick()
        waitFor(TestTags.ABOUT_INSTALL)
        compose.onNodeWithTag(TestTags.ABOUT_INSTALL).assertTextContains("0.6.1", substring = true)

        // Back home, the offer is put to the user; Later puts it off.
        pressBack()
        waitFor(TestTags.UPDATE_OFFER)
        compose.onNodeWithTag(TestTags.UPDATE_LATER).performClick()
        compose.waitUntil(5_000) { !shown(TestTags.UPDATE_OFFER) }
    }

    @Test
    fun tvAboutIsInTheMoreRowAndTheCheckButtonHasFocus() {
        compose.setContent { TvRoot(deps) }
        // With the remote: down to the More row, then right past Add server and the settings to About.
        val rootCard = TestTags.home(HomeKeys.folder(deps.root))
        waitFocused(rootCard)
        press(rootCard, Key.DirectionDown)
        var at = TestTags.SHARES_ADD
        for (next in listOf(TestTags.SLIDE_ORDER, TestTags.SLIDE_TIME, TestTags.DELETE_COMPANIONS, TestTags.HOME_ABOUT)) {
            waitFocused(at)
            press(at, Key.DirectionRight)
            at = next
        }
        waitFocused(TestTags.HOME_ABOUT)
        press(TestTags.HOME_ABOUT, Key.DirectionCenter)
        waitFor(TestTags.ABOUT)
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(TestTags.ABOUT_CHECK).assertIsFocused() }.isSuccess }
        // Down moves through the rows with the remote.
        press(TestTags.ABOUT_CHECK, Key.DirectionDown)
        waitFocused(TestTags.ABOUT_AUTO)
        pressBack()
        waitFor(TestTags.HOME_ABOUT)
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(TestTags.HOME_ABOUT).assertIsFocused() }.isSuccess }
    }
}
