package io.github.thejohnd0e.fotolan.ui

import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.semantics.getOrNull
import io.github.thejohnd0e.fotolan.browse.AutoRefresh
import io.github.thejohnd0e.fotolan.browse.PhotoOrder
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.thejohnd0e.fotolan.ui.touch.TouchRoot
import io.github.thejohnd0e.fotolan.ui.tv.TvRoot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class BrowseFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val deps = FakeAppDependencies()

    private fun pressBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun entry(key: String) = compose.onNodeWithTag(TestTags.entry(key))

    /** The share has photos of its own, so its first card is the share itself. */
    private val rootCard = TestTags.home(HomeKeys.folder(deps.root))

    private fun openShare() {
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(rootCard)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(rootCard).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(TestTags.ENTRIES)).fetchSemanticsNodes().isNotEmpty() }
    }

    /** "n / total" of the photo on screen, also while the caption is hidden. */
    private fun viewerPosition(): String =
        compose.onNodeWithTag(TestTags.VIEWER).fetchSemanticsNode().config[SemanticsProperties.StateDescription]

    /** No slideshow: longer than the time per photo later, the viewer shows the same photo and loaded nothing else. */
    private fun assertNoAutoAdvance(position: String) {
        val loadsBefore = synchronized(deps.loads) { deps.loads.size }
        compose.mainClock.advanceTimeBy(60_000)
        Thread.sleep(6_000)
        compose.waitForIdle()
        assertEquals(position, viewerPosition())
        assertEquals(loadsBefore, synchronized(deps.loads) { deps.loads.size })
    }

    @Test
    fun tapOnThePhotoHidesAndShowsTheCaption() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p00.jpg")
        entry("p:p00.jpg").performClick()
        compose.onNodeWithTag(TestTags.VIEWER_POSITION).assertIsDisplayed()

        // A tap counts once it is clear that no second tap (zoom) follows.
        compose.onNodeWithTag(TestTags.VIEWER).performTouchInput { click(center) }
        compose.waitUntil(5_000) { gone(TestTags.VIEWER_POSITION) }
        compose.onNodeWithTag(TestTags.VIEWER).performTouchInput { click(center) }
        waitFor(TestTags.VIEWER_POSITION)
        compose.onNodeWithTag(TestTags.VIEWER_POSITION).assertIsDisplayed()
    }

    @Test
    fun touchBackRestoresScrollAndOriginPhoto() {
        compose.setContent { TouchRoot(deps) }
        openShare()

        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p45.jpg")
        entry("p:p45.jpg").performClick()
        compose.onNodeWithTag(TestTags.VIEWER).assertIsDisplayed()
        compose.onNodeWithTag(TestTags.VIEWER_POSITION).assertTextEquals("46 / 60")
        assertNoAutoAdvance("46 / 60")

        pressBack()
        entry("p:p45.jpg").assertIsDisplayed()

        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("d:Sub")
        entry("d:Sub").performClick()
        pressBack()
        entry("d:Sub").assertIsDisplayed()

        pressBack()
        compose.onNodeWithTag(rootCard).assertIsDisplayed()
    }

    @Test
    fun touchFavouritesAreSetByTheStarAndByHoldingACard() {
        fun favorites() = runBlocking { deps.frameSettings.savedFolders.first() }
        val sub = deps.root.child("Sub")
        compose.setContent { TouchRoot(deps) }
        openShare()
        compose.onNodeWithTag(TestTags.FOLDER_FAVORITE).performClick()
        compose.waitUntil(5_000) { favorites() == listOf(deps.root) }
        entry("d:Sub").performTouchInput { longClick() }
        compose.onNodeWithTag(TestTags.MENU_FAVORITE).performClick()
        compose.waitUntil(5_000) { favorites() == listOf(deps.root, sub) }

        pressBack()
        compose.onNodeWithTag(TestTags.home(HomeKeys.favorite(sub))).performTouchInput { longClick() }
        compose.onNodeWithTag(TestTags.MENU_FAVORITE).performClick()
        compose.waitUntil(5_000) { favorites() == listOf(deps.root) }
        compose.onNodeWithTag(TestTags.home(HomeKeys.favorite(deps.root))).performClick()
        entry("d:Sub").assertIsDisplayed()
    }

    private fun waitFor(tag: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun gone(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()

    @Test
    fun touchSlideshowStartsFromTheFolderAndATapPausesIt() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        compose.onNodeWithTag(TestTags.FRAME_START).assertIsDisplayed().performClick()
        waitFor(TestTags.FRAME)
        compose.waitUntil(5_000) { synchronized(deps.loads) { deps.loads.isNotEmpty() } }
        compose.waitForIdle()
        assertTrue("nothing over the photo", gone(TestTags.FRAME_PLAY))

        compose.onNodeWithTag(TestTags.FRAME).performTouchInput { click() }
        waitFor(TestTags.FRAME_PLAY)
        compose.onNodeWithTag(TestTags.FRAME_PLAY).performClick()
        compose.waitUntil(5_000) { gone(TestTags.FRAME_PLAY) }

        // A tap pauses again, and the next one goes on.
        compose.onNodeWithTag(TestTags.FRAME).performTouchInput { click() }
        waitFor(TestTags.FRAME_PLAY)
        compose.onNodeWithTag(TestTags.FRAME).performTouchInput { click(Offset(centerX, bottom - 50f)) }
        compose.waitUntil(5_000) { gone(TestTags.FRAME_PLAY) }

        pressBack()
        entry("d:Sub").assertIsDisplayed()
        assertTrue(gone(TestTags.FRAME))
    }

    @Test
    fun touchSlideshowFromTheMenuOfACard() {
        compose.setContent { TouchRoot(deps) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(rootCard)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(rootCard).performTouchInput { longClick() }
        compose.onNodeWithTag(TestTags.MENU_SLIDESHOW).performClick()
        waitFor(TestTags.FRAME)
        pressBack()
        compose.onNodeWithTag(rootCard).assertIsDisplayed()
    }

    @Test
    fun touchAFolderWithoutPhotosOffersNoSlideshow() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        entry("d:Sub").performClick()
        compose.waitUntil(5_000) { gone(TestTags.ENTRIES) }
        assertTrue(gone(TestTags.FRAME_START))

        // Even an empty folder can be pulled down to look for new photos.
        waitFor(TestTags.FOLDER_EMPTY)
        val listed = deps.listed.size
        compose.onNodeWithTag(TestTags.FOLDER_EMPTY).performTouchInput { swipeDown(startY = top + 5f, endY = bottom - 5f) }
        compose.waitUntil(5_000) { deps.listed.size > listed }
        assertEquals(deps.root.child("Sub"), deps.listed.last())
        pressBack()

        compose.waitUntil(5_000) { deps.listed.contains(deps.root.child("Sub")) } // its cover was looked for
        compose.waitForIdle()
        entry("d:Sub").performTouchInput { longClick() }
        waitFor(TestTags.MENU_FAVORITE)
        assertTrue(gone(TestTags.MENU_SLIDESHOW))
    }

    @Test
    fun touchFolderFitsEveryWidth() {
        var width by mutableStateOf(320.dp)
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(width, 800.dp))) { TouchRoot(deps) }
        }
        openShare()
        for (next in 320..1920 step 80) {
            width = next.dp
            compose.waitForIdle()
            entry("d:Sub").assertIsDisplayed()
            entry("p:p00.jpg").assertIsDisplayed()
        }
    }

    @Test
    fun touchPullingDownAsksTheServerAgain() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        fun timesListed() = deps.listed.count { it == deps.root }
        val inFolder = timesListed()
        compose.onNodeWithTag(TestTags.ENTRIES).performTouchInput { swipeDown() }
        compose.waitUntil(5_000) { timesListed() == inFolder + 1 }
        entry("d:Sub").assertIsDisplayed()

        pressBack()
        deps.offline += deps.share.id
        compose.onNodeWithTag(TestTags.HOME).performTouchInput { swipeDown() }
        val retry = TestTags.home(HomeKeys.retry(deps.share.id))
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(retry)).fetchSemanticsNodes().isNotEmpty() }
        deps.offline.clear()
        compose.onNodeWithTag(retry).performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(rootCard)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun tvRemoteBrowsesPagesAndBackRestoresFocus() {
        compose.setContent { TvRoot(deps) }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(rootCard).assertIsFocused() }.isSuccess }
        compose.onNodeWithTag(rootCard).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { runCatching { entry("d:Sub").assertIsFocused() }.isSuccess }

        // Photos start on a line of their own, five in each: six lines down is the 31st, OK opens it.
        entry("d:Sub").performKeyInput { pressKey(Key.DirectionDown) }
        entry("p:p00.jpg").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        entry("p:p01.jpg").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        repeat(6) { line -> entry("p:p%02d.jpg".format(line * 5)).performKeyInput { pressKey(Key.DirectionDown) } }
        entry("p:p30.jpg").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(TestTags.VIEWER).assertIsFocused() }.isSuccess }
        compose.onNodeWithTag(TestTags.VIEWER_POSITION).assertTextEquals("31 / 60")
        assertNoAutoAdvance("31 / 60")

        // Right pages forward, left back, and the ends stop.
        compose.onNodeWithTag(TestTags.VIEWER).performKeyInput { pressKey(Key.DirectionRight); pressKey(Key.DirectionRight) }
        compose.onNodeWithTag(TestTags.VIEWER_POSITION).assertTextEquals("33 / 60")
        compose.onNodeWithTag(TestTags.VIEWER).performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithTag(TestTags.VIEWER_POSITION).assertTextEquals("32 / 60")

        // OK starts the slideshow from this photo, the photos change by themselves, OK pauses.
        val viewer = compose.onNodeWithTag(TestTags.VIEWER)
        viewer.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(10_000) { viewerPosition() != "32 / 60" }
        viewer.performKeyInput { pressKey(Key.DirectionCenter) }
        val paused = viewerPosition()
        assertNoAutoAdvance(paused)

        // Down opens the slideshow settings: OK on the time changes it, Up closes them.
        viewer.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(TestTags.VIEWER_PLAY).assertIsFocused() }.isSuccess }
        compose.onNodeWithTag(TestTags.VIEWER_PLAY).performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag(TestTags.SLIDE_TIME).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { runBlocking { deps.frameSettings.slideshow.first().seconds == 10 } }
        compose.onNodeWithTag(TestTags.SLIDE_TIME).performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitUntil(5_000) { runCatching { viewer.assertIsFocused() }.isSuccess }
        assertTrue(gone(TestTags.VIEWER_PLAY))

        // Back returns to the folder with focus on the photo last shown.
        val last = "p:p%02d.jpg".format(paused.substringBefore(" ").toInt() - 1)
        pressBack()
        compose.waitUntil(5_000) { runCatching { entry(last).assertIsFocused() }.isSuccess }
        entry(last).assertIsDisplayed()

        pressBack()
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(rootCard).assertIsFocused() }.isSuccess }
    }

    @Test
    fun touchViewerPlaysPausesAndSetsTheTime() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p00.jpg")
        entry("p:p00.jpg").performClick()
        assertNoAutoAdvance("1 / 60")

        // Playing hides the buttons; the photos change by themselves.
        compose.onNodeWithTag(TestTags.VIEWER_PLAY).performClick()
        compose.waitUntil(5_000) { gone(TestTags.VIEWER_PLAY) }
        compose.waitUntil(10_000) { viewerPosition() != "1 / 60" }

        // A tap brings the buttons back without pausing; Pause holds the photo.
        compose.onNodeWithTag(TestTags.VIEWER).performTouchInput { click(center) }
        waitFor(TestTags.VIEWER_PLAY)
        compose.onNodeWithTag(TestTags.VIEWER_PLAY).performClick()
        assertNoAutoAdvance(viewerPosition())

        // The settings button: time per photo and order.
        compose.onNodeWithTag(TestTags.VIEWER_SETTINGS).performClick()
        waitFor(TestTags.slideSeconds(30))
        compose.onNodeWithTag(TestTags.slideSeconds(30)).performClick()
        compose.waitUntil(5_000) { runBlocking { deps.frameSettings.slideshow.first().seconds == 30 } }
        compose.onNodeWithTag(TestTags.SLIDE_SHUFFLE_OFF).performClick()
        compose.waitUntil(5_000) { runBlocking { !deps.frameSettings.slideshow.first().shuffle } }
        compose.onNodeWithTag(TestTags.slideSeconds(30)).assertIsSelected()
    }

    @Test
    fun touchHomeHasTheSlideshowSettings() {
        compose.setContent { TouchRoot(deps) }
        waitFor(TestTags.HOME_SETTINGS)
        compose.onNodeWithTag(TestTags.HOME_SETTINGS).performClick()
        waitFor(TestTags.slideSeconds(5))
        compose.onNodeWithTag(TestTags.slideSeconds(5)).assertIsSelected()
        compose.onNodeWithTag(TestTags.slideSeconds(15)).performClick()
        compose.waitUntil(5_000) { runBlocking { deps.frameSettings.slideshow.first().seconds == 15 } }
    }

    @Test
    fun touchPinchZoomsAndAZoomedPhotoDoesNotPage() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p10.jpg")
        entry("p:p10.jpg").performClick()
        compose.waitUntil(5_000) { viewerPosition() == "11 / 60" }

        val viewer = compose.onNodeWithTag(TestTags.VIEWER)
        viewer.performTouchInput {
            pinch(center - Offset(40f, 0f), center - Offset(300f, 0f), center + Offset(40f, 0f), center + Offset(300f, 0f))
        }
        viewer.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals("a zoomed photo moves instead of paging", "11 / 60", viewerPosition())

        viewer.performTouchInput { doubleClick(center) }
        viewer.performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { viewerPosition() == "12 / 60" }
    }

    @Test
    fun pullingDownBringsNewPhotosToTheTopAlsoAfterViewingAnOldOne() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p45.jpg")
        entry("p:p45.jpg").performClick()
        pressBack()
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("d:Sub")

        deps.arrived += "z-new.jpg"
        compose.onNodeWithTag(TestTags.ENTRIES).performTouchInput { swipeDown(startY = top + 5f, endY = bottom - 5f) }
        waitFor(TestTags.entry("p:z-new.jpg"))
        entry("p:z-new.jpg").assertIsDisplayed()
        entry("d:Sub").assertIsDisplayed()
        entry("p:z-new.jpg").performClick()
        compose.onNodeWithTag(TestTags.VIEWER_POSITION).assertTextEquals("1 / 61")
    }

    @Test
    fun touchOrderIsChosenInTheFolderAndInTheViewer() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        compose.onNodeWithTag(TestTags.PHOTO_ORDER).performClick()
        waitFor(TestTags.photoOrder(PhotoOrder.NAME_REVERSED))
        compose.onNodeWithTag(TestTags.photoOrder(PhotoOrder.NAME_REVERSED)).performClick()
        waitFor(TestTags.entry("p:p59.jpg"))
        entry("p:p59.jpg").assertIsDisplayed().performClick()
        assertEquals("1 / 60", viewerPosition())

        // The photo stays on screen and moves to its place in the new order.
        compose.onNodeWithTag(TestTags.PHOTO_ORDER).performClick()
        waitFor(TestTags.photoOrder(PhotoOrder.NAME))
        compose.onNodeWithTag(TestTags.photoOrder(PhotoOrder.NAME)).performClick()
        compose.waitUntil(5_000) { viewerPosition() == "60 / 60" }
        compose.waitForIdle()
        assertEquals("60 / 60", viewerPosition())
        compose.onNodeWithTag(TestTags.VIEWER).performTouchInput { swipeRight() }
        compose.waitUntil(5_000) { viewerPosition() == "59 / 60" }
        pressBack()
        waitFor(TestTags.entry("p:p58.jpg"))
        entry("p:p58.jpg").assertIsDisplayed()
    }

    @Test
    fun tvRefreshesAndSortsWithTheRemote() {
        // The size of a TV: the buttons above the photos need its width.
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(960.dp, 540.dp))) { TvRoot(deps) }
        }
        openShare()
        compose.waitUntil(5_000) { focused(TestTags.entry("d:Sub")) }
        entry("d:Sub").performKeyInput { pressKey(Key.DirectionUp) }
        listOf(TestTags.FRAME_START, TestTags.FOLDER_FAVORITE, TestTags.PHOTO_ORDER).forEach {
            compose.waitUntil(5_000) { focused(it) }
            compose.onNodeWithTag(it).performKeyInput { pressKey(Key.DirectionRight) }
        }
        compose.waitUntil(5_000) { focused(TestTags.FOLDER_REFRESH) }

        deps.arrived += "z-new.jpg"
        compose.onNodeWithTag(TestTags.FOLDER_REFRESH).performKeyInput { pressKey(Key.DirectionCenter) }
        waitFor(TestTags.entry("p:z-new.jpg"))
        entry("p:z-new.jpg").assertIsDisplayed()
        compose.onNodeWithTag(TestTags.FOLDER_REFRESH).assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }

        // Newest, oldest, by name, by name backwards.
        compose.waitUntil(5_000) { focused(TestTags.PHOTO_ORDER) }
        repeat(3) { compose.onNodeWithTag(TestTags.PHOTO_ORDER).performKeyInput { pressKey(Key.DirectionCenter) }; compose.waitForIdle() }
        waitFor(TestTags.entry("p:p59.jpg"))
        assertEquals(PhotoOrder.NAME_REVERSED, runBlocking { deps.frameSettings.photoOrder.first() })
        compose.onNodeWithTag(TestTags.PHOTO_ORDER).assertIsFocused()
    }

    private fun autoRefresh() = runBlocking { deps.frameSettings.autoRefresh.first()[deps.root] }

    @Test
    fun touchAutoRefreshBringsNewPhotosByItselfAndTakesATimeOfOnesOwn() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        // A time of one's own; out of range it is refused.
        compose.onNodeWithTag(TestTags.AUTO_REFRESH).performTapInBar()
        waitFor(TestTags.AUTO_REFRESH_CUSTOM)
        compose.onNodeWithTag(TestTags.AUTO_REFRESH_CUSTOM).performClick()
        waitFor(TestTags.AUTO_REFRESH_NUMBER)
        compose.onNodeWithTag(TestTags.AUTO_REFRESH_SECONDS).performClick()
        compose.onNodeWithTag(TestTags.AUTO_REFRESH_NUMBER).performTextReplacement("2")
        compose.onNodeWithTag(TestTags.AUTO_REFRESH_SAVE).performClick()
        compose.waitForIdle()
        assertEquals(null, autoRefresh())
        compose.onNodeWithTag(TestTags.AUTO_REFRESH_NUMBER).performTextReplacement("4")
        compose.onNodeWithTag(TestTags.AUTO_REFRESH_SAVE).performClick()
        compose.waitUntil(5_000) { autoRefresh() == 4 }
        compose.waitUntil(5_000) { gone(TestTags.AUTO_REFRESH_NUMBER) }

        deps.arrived += "z-new.jpg"
        compose.waitUntil(20_000) { !gone(TestTags.entry("p:z-new.jpg")) }
        entry("p:z-new.jpg").assertIsDisplayed()

        // The server goes away: the photos stay.
        deps.offline += deps.root.shareId
        val asked = deps.listed.size
        compose.waitUntil(20_000) { deps.listed.size > asked }
        compose.waitForIdle()
        entry("p:z-new.jpg").assertIsDisplayed()
        deps.offline.clear()

        // While photos are picked the list holds still.
        compose.onNodeWithTag(TestTags.SELECT).performTapInBar()
        waitFor(TestTags.SELECTION_CLEAR)
        deps.arrived += "z-newer.jpg"
        val before = deps.listed.size
        compose.mainClock.advanceTimeBy(30_000)
        Thread.sleep(13_000)
        compose.waitForIdle()
        assertEquals(before, deps.listed.size)
        compose.onNodeWithTag(TestTags.SELECTION_CLEAR).performClick()
        compose.waitUntil(5_000) { !gone(TestTags.entry("p:z-newer.jpg")) }

        compose.onNodeWithTag(TestTags.AUTO_REFRESH).performTapInBar()
        waitFor(TestTags.autoRefresh(null))
        compose.onNodeWithTag(TestTags.AUTO_REFRESH_CUSTOM).assertIsSelected()
        compose.onNodeWithTag(TestTags.autoRefresh(null)).performClick()
        compose.waitUntil(5_000) { autoRefresh() == null }
    }

    @Test
    fun tvAutoRefreshIsSetWithTheRemoteAndKeepsTheFocusedPhotoOnScreen() {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(960.dp, 540.dp))) { TvRoot(deps) }
        }
        openShare()
        compose.waitUntil(5_000) { focused(TestTags.entry("d:Sub")) }
        entry("d:Sub").performKeyInput { pressKey(Key.DirectionUp) }
        listOf(TestTags.FRAME_START, TestTags.FOLDER_FAVORITE, TestTags.PHOTO_ORDER, TestTags.FOLDER_REFRESH).forEach {
            compose.waitUntil(5_000) { focused(it) }
            compose.onNodeWithTag(it).performKeyInput { pressKey(Key.DirectionRight) }
        }
        compose.waitUntil(5_000) { focused(TestTags.AUTO_REFRESH) }
        compose.onNodeWithTag(TestTags.AUTO_REFRESH).performKeyInput { pressKey(Key.DirectionCenter) }

        // Off is chosen; the last item is a time of one's own, set with Left and Right.
        val items = listOf(TestTags.autoRefresh(null)) + AutoRefresh.CHOICES.map { TestTags.autoRefresh(it) }
        items.forEach {
            compose.waitUntil(5_000) { focused(it) }
            compose.onNodeWithTag(it).performKeyInput { pressKey(Key.DirectionDown) }
        }
        compose.waitUntil(5_000) { focused(TestTags.AUTO_REFRESH_CUSTOM) }
        compose.onNodeWithTag(TestTags.AUTO_REFRESH_CUSTOM).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { focused(TestTags.AUTO_REFRESH_NUMBER) }
        compose.onNodeWithTag(TestTags.AUTO_REFRESH_NUMBER).performKeyInput {
            repeat(10) { pressKey(Key.DirectionLeft) } // 2 min, 1 min, 55 s … 15 s
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionLeft)
            pressKey(Key.DirectionCenter)
        }
        compose.waitUntil(5_000) { autoRefresh() == 15 }
        compose.waitUntil(5_000) { focused(TestTags.AUTO_REFRESH) }

        // Many new photos come before the focused one; it stays in sight.
        compose.onNodeWithTag(TestTags.AUTO_REFRESH).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitUntil(5_000) { focused(TestTags.entry("d:Sub")) }
        entry("d:Sub").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitUntil(5_000) { focused(TestTags.entry("p:p00.jpg")) }
        val asked = deps.listed.size
        deps.arrived += (0 until 40).map { "new%02d.jpg".format(it) }
        compose.waitUntil(25_000) { deps.listed.size > asked }
        compose.waitForIdle()
        compose.waitUntil(5_000) { !gone(TestTags.entry("p:p00.jpg")) }
        entry("p:p00.jpg").assertIsDisplayed().assertIsFocused()
    }

    private fun viewerWaitsFor(position: String, name: String) {
        compose.waitUntil(25_000) { viewerPosition() == position }
        compose.onNodeWithText(name).assertIsDisplayed()
    }

    @Test
    fun touchTheNewestPhotoOnScreenGivesWayToANewerOne() {
        runBlocking { deps.frameSettings.setAutoRefresh(deps.root, 10) }
        deps.arrived += "z3.jpg" // of those that arrived the first by name counts as the newest
        compose.setContent { TouchRoot(deps) }
        openShare()
        waitFor(TestTags.entry("p:z3.jpg"))
        entry("p:z3.jpg").performClick()
        viewerWaitsFor("1 / 61", "z3.jpg")
        deps.arrived += "z2.jpg"
        viewerWaitsFor("1 / 62", "z2.jpg")

        // Zoomed in it stays, and gives way afterwards.
        compose.onNodeWithTag(TestTags.VIEWER).performTouchInput { doubleClick(center) }
        compose.waitForIdle()
        deps.arrived += "z1.jpg"
        val asked = deps.listed.size
        Thread.sleep(12_000)
        compose.waitForIdle()
        assertEquals("1 / 62", viewerPosition())
        assertEquals(asked, deps.listed.size)
        compose.onNodeWithTag(TestTags.VIEWER).performTouchInput { doubleClick(center) }
        viewerWaitsFor("1 / 63", "z1.jpg")

        // An older photo stays on screen; only its number changes.
        compose.onNodeWithTag(TestTags.VIEWER).performTouchInput { swipeLeft() }
        viewerWaitsFor("2 / 63", "z2.jpg")
        deps.arrived += "z0.jpg"
        viewerWaitsFor("3 / 64", "z2.jpg")
    }

    @Test
    fun touchTheScreenStaysOnOnlyWhileTheFolderRefreshesByItself() {
        fun screenOn() = compose.runOnUiThread { compose.activity.keepsScreenOn() }
        compose.setContent { TouchRoot(deps) }
        openShare()
        entry("p:p00.jpg").performClick()
        waitFor(TestTags.VIEWER)
        compose.waitForIdle()
        assertEquals("a photo alone goes dark as the tablet is set", false, screenOn())
        pressBack()

        runBlocking { deps.frameSettings.setAutoRefresh(deps.root, 60) }
        compose.waitUntil(5_000) { screenOn() }
        waitFor(TestTags.entry("p:p00.jpg"))
        entry("p:p00.jpg").performClick()
        waitFor(TestTags.VIEWER)
        compose.waitForIdle()
        assertEquals(true, screenOn())
        pressBack()
        waitFor(TestTags.ENTRIES)
        compose.waitForIdle()
        assertEquals(true, screenOn())
        pressBack()
        compose.waitUntil(5_000) { !screenOn() }
    }

    @Test
    fun tvTheNewestPhotoOnScreenGivesWayToANewerOne() {
        runBlocking { deps.frameSettings.setAutoRefresh(deps.root, 10) }
        deps.arrived += "z3.jpg"
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(960.dp, 540.dp))) { TvRoot(deps) }
        }
        openShare()
        waitFor(TestTags.entry("p:z3.jpg"))
        entry("p:z3.jpg").performClick()
        compose.waitUntil(5_000) { viewerPosition() == "1 / 61" }
        deps.arrived += "z2.jpg"
        compose.waitUntil(25_000) { viewerPosition() == "1 / 62" }

        // The panel with Delete is about the photo on screen.
        compose.onNodeWithTag(TestTags.VIEWER).performKeyInput { pressKey(Key.DirectionDown) }
        waitFor(TestTags.VIEWER_DELETE)
        deps.arrived += "z1.jpg"
        Thread.sleep(12_000)
        compose.waitForIdle()
        assertEquals("1 / 62", viewerPosition())
        pressBack()
        compose.waitUntil(25_000) { viewerPosition() == "1 / 63" }
    }

    @Test
    fun touchFoldersBesidePhotosAreHiddenAndShown() {
        compose.setContent { TouchRoot(deps) }
        openShare()
        entry("d:Sub").assertIsDisplayed()
        compose.onNodeWithTag(TestTags.FOLDERS_TOGGLE).performClick()
        compose.waitUntil(5_000) { gone(TestTags.entry("d:Sub")) }
        assertEquals(false, runBlocking { deps.frameSettings.showFolders.first() })
        entry("p:p00.jpg").assertIsDisplayed()

        // A far photo is still found on the way back from the viewer.
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p45.jpg")
        entry("p:p45.jpg").performClick()
        waitFor(TestTags.VIEWER)
        assertEquals("46 / 60", viewerPosition())
        pressBack()
        waitFor(TestTags.entry("p:p45.jpg"))
        entry("p:p45.jpg").assertIsDisplayed()

        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("folders")
        compose.onNodeWithTag(TestTags.FOLDERS_TOGGLE).performClick()
        waitFor(TestTags.entry("d:Sub"))
        pressBack()

        // The same in the settings.
        waitFor(TestTags.HOME_SETTINGS)
        compose.onNodeWithTag(TestTags.HOME_SETTINGS).performClick()
        waitFor(TestTags.SHOW_FOLDERS)
        compose.onNodeWithTag(TestTags.SHOW_FOLDERS).performScrollTo().performClick()
        compose.waitUntil(5_000) { runBlocking { !deps.frameSettings.showFolders.first() } }
    }

    @Test
    fun tvFoldersBesidePhotosAreHiddenAndShownWithTheRemote() {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(960.dp, 540.dp))) { TvRoot(deps) }
        }
        openShare()
        compose.waitUntil(5_000) { focused(TestTags.entry("d:Sub")) }
        entry("d:Sub").performKeyInput { pressKey(Key.DirectionUp) }
        listOf(TestTags.FRAME_START, TestTags.FOLDER_FAVORITE, TestTags.PHOTO_ORDER, TestTags.FOLDER_REFRESH, TestTags.AUTO_REFRESH, TestTags.FOLDER_TRASH).forEach {
            compose.waitUntil(5_000) { focused(it) }
            compose.onNodeWithTag(it).performKeyInput { pressKey(Key.DirectionRight) }
        }
        compose.waitUntil(5_000) { focused(TestTags.FOLDERS_TOGGLE) }
        compose.onNodeWithTag(TestTags.FOLDERS_TOGGLE).assertIsDisplayed().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { gone(TestTags.entry("d:Sub")) }
        compose.onNodeWithTag(TestTags.FOLDERS_TOGGLE).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        waitFor(TestTags.entry("d:Sub"))

        // Hidden, and entered anew: focus goes to the first photo.
        compose.onNodeWithTag(TestTags.FOLDERS_TOGGLE).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { gone(TestTags.entry("d:Sub")) }
        compose.onNodeWithTag(TestTags.FOLDERS_TOGGLE).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitUntil(5_000) { !focused(TestTags.FOLDERS_TOGGLE) }
    }

    private fun focused(tag: String) =
        compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().singleOrNull()?.config?.getOrNull(SemanticsProperties.Focused) == true
}
