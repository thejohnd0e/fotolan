package io.github.thejohnd0e.fotolan.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.thejohnd0e.fotolan.ui.touch.TouchRoot
import io.github.thejohnd0e.fotolan.ui.tv.TvRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DeleteFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val deps = FakeAppDependencies()
    private val rootCard = TestTags.home(HomeKeys.folder(deps.root))

    private fun pressBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
    private fun entry(key: String) = compose.onNodeWithTag(TestTags.entry(key))
    private fun shown(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(tag: String) = compose.waitUntil(5_000) { shown(tag) }
    private fun focusedTag(): String? = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes()
        .firstNotNullOfOrNull { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.TestTag) { null } }

    private fun viewerPosition(): String =
        compose.onNodeWithTag(TestTags.VIEWER).fetchSemanticsNode().config[SemanticsProperties.StateDescription]

    private fun openTouchPhoto(name: String) {
        waitFor(rootCard)
        compose.onNodeWithTag(rootCard).performClick()
        waitFor(TestTags.ENTRIES)
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:$name")
        entry("p:$name").performClick()
        waitFor(TestTags.VIEWER_DELETE)
    }

    /** The trash is next to the server on the home screen; on a phone, in the server's menu. */
    private fun openServerTrash() {
        val trash = TestTags.home(HomeKeys.trash(deps.share.id))
        val menu = TestTags.serverMenu(deps.share.id)
        compose.waitUntil(5_000) { shown(trash) || shown(menu) }
        if (!shown(trash)) compose.onNodeWithTag(menu).performClick()
        waitFor(trash)
        compose.onNodeWithTag(trash).performClick()
    }

    @Test
    fun touchDeleteShowsTheNextPhotoAndUndoBringsItBack() {
        compose.setContent { TouchRoot(deps) }
        openTouchPhoto("p05.jpg")
        compose.onNodeWithTag(TestTags.VIEWER_DELETE).performClick()
        waitFor(TestTags.VIEWER_UNDO)
        assertEquals(listOf("p05.jpg"), deps.trashed.toList())
        assertEquals("the next photo, in its place", "6 / 59", viewerPosition())

        compose.onNodeWithTag(TestTags.VIEWER_UNDO).performClick()
        compose.waitUntil(5_000) { deps.trashed.isEmpty() && viewerPosition() == "6 / 60" }

        // Deleted again and left: the folder no longer shows it.
        compose.onNodeWithTag(TestTags.VIEWER_DELETE).performClick()
        waitFor(TestTags.VIEWER_UNDO)
        pressBack()
        waitFor(TestTags.ENTRIES)
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p06.jpg")
        assertTrue(compose.onAllNodes(hasTestTag(TestTags.entry("p:p05.jpg"))).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun touchUndoGoesAwayAfterAWhile() {
        compose.setContent { TouchRoot(deps) }
        openTouchPhoto("p00.jpg")
        compose.onNodeWithTag(TestTags.VIEWER_DELETE).performClick()
        waitFor(TestTags.VIEWER_UNDO)
        compose.mainClock.advanceTimeBy(UNDO_MILLIS + 1_000)
        compose.waitUntil(5_000) { !shown(TestTags.VIEWER_DELETION) }
        assertEquals(listOf("p00.jpg"), deps.trashed.toList())
    }

    @Test
    fun touchARefusedDeleteSaysSoAndKeepsThePhoto() {
        deps.deleteDenied = true
        compose.setContent { TouchRoot(deps) }
        openTouchPhoto("p03.jpg")
        compose.onNodeWithTag(TestTags.VIEWER_DELETE).performClick()
        waitFor(TestTags.VIEWER_DELETION)
        assertEquals("4 / 60", viewerPosition())
        assertTrue(!shown(TestTags.VIEWER_UNDO))
    }

    @Test
    fun touchTheTrashOfAServerRestoresAndEmpties() {
        deps.trashed += listOf("p01.jpg", "p02.jpg")
        compose.setContent { TouchRoot(deps) }
        // The trash is next to the server on the home screen.
        openServerTrash()
        waitFor(TestTags.trashRestore("p02.jpg"))
        compose.onNodeWithTag(TestTags.trashRestore("p02.jpg")).performClick()
        compose.waitUntil(5_000) { deps.trashed.toList() == listOf("p01.jpg") && !shown(TestTags.trashRestore("p02.jpg")) }

        compose.onNodeWithTag(TestTags.TRASH_EMPTY).performClick()
        waitFor(TestTags.TRASH_ERASE)
        assertEquals("not erased before the confirmation", listOf("p01.jpg"), deps.trashed.toList())
        compose.onNodeWithTag(TestTags.TRASH_ERASE).performClick()
        compose.waitUntil(5_000) { deps.trashed.isEmpty() && !shown(TestTags.TRASH_EMPTY) }
    }

    @Test
    fun tvDownThenDeleteRemovesThePhotoAndOkUndoes() {
        compose.setContent { TvRoot(deps) }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(rootCard).assertIsFocused() }.isSuccess }
        compose.onNodeWithTag(rootCard).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { runCatching { entry("d:Sub").assertIsFocused() }.isSuccess }
        entry("d:Sub").performKeyInput { pressKey(Key.DirectionDown) }
        entry("p:p00.jpg").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        entry("p:p01.jpg").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(TestTags.VIEWER).assertIsFocused() }.isSuccess }
        val viewer = compose.onNodeWithTag(TestTags.VIEWER)

        // Paging never deletes.
        viewer.performKeyInput { pressKey(Key.DirectionRight); pressKey(Key.DirectionLeft) }
        assertTrue(deps.trashed.isEmpty())

        // Down opens the panel; Right to Delete past the slideshow buttons; OK deletes.
        viewer.performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(TestTags.VIEWER_PLAY).assertIsFocused() }.isSuccess }
        compose.onNodeWithTag(TestTags.VIEWER_PLAY).performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag(TestTags.SLIDE_TIME).performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag(TestTags.SLIDE_ORDER).performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag(TestTags.VIEWER_DELETE).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { deps.trashed.toList() == listOf("p01.jpg") && shown(TestTags.VIEWER_DELETION) }
        compose.waitUntil(5_000) { runCatching { viewer.assertIsFocused() }.isSuccess }
        assertEquals("2 / 59", viewerPosition())

        // OK while "Deleted · OK: undo" is shown puts it back, and does not start the slideshow.
        viewer.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { deps.trashed.isEmpty() && viewerPosition() == "2 / 60" }
        compose.onNodeWithTag(TestTags.VIEWER_POSITION).assertTextEquals("2 / 60")
    }

    private fun openTouchFolder() {
        waitFor(rootCard)
        compose.onNodeWithTag(rootCard).performClick()
        waitFor(TestTags.ENTRIES)
    }

    @Test
    fun touchHoldingAPhotoPicksItThenTapsPickMoreAndDeleteGoesAsOne() {
        compose.setContent { TouchRoot(deps) }
        openTouchFolder()
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p01.jpg")
        entry("p:p01.jpg").performTouchInput { longClick() }
        waitFor(TestTags.SELECTION_DELETE)
        entry("p:p01.jpg").assertIsSelected()
        entry("p:p02.jpg").performClick()
        entry("p:p02.jpg").assertIsSelected()
        assertTrue("a tap while picking does not open the photo", !shown(TestTags.VIEWER))

        compose.onNodeWithTag(TestTags.SELECTION_DELETE).performClick()
        compose.waitUntil(5_000) { deps.trashed.toList() == listOf("p01.jpg", "p02.jpg") && shown(TestTags.CULLING_UNDO) }
        assertTrue(!shown(TestTags.SELECTION_DELETE))
        assertTrue(!shown(TestTags.entry("p:p01.jpg")))

        compose.onNodeWithTag(TestTags.CULLING_UNDO).performClick()
        compose.waitUntil(5_000) { deps.trashed.isEmpty() && shown(TestTags.entry("p:p01.jpg")) }
    }

    @Test
    fun touchSelectButtonPicksPhotosByTaps() {
        compose.setContent { TouchRoot(deps) }
        openTouchFolder()
        compose.onNodeWithTag(TestTags.SELECT).performClick()
        waitFor(TestTags.SELECT_ALL)
        assertTrue("nothing to delete yet", !shown(TestTags.SELECTION_DELETE))
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p01.jpg")
        entry("p:p01.jpg").performClick()
        entry("p:p01.jpg").assertIsSelected()
        // Dropping the only one goes on picking.
        entry("p:p01.jpg").performClick()
        entry("p:p01.jpg").assertIsNotSelected()
        assertTrue(shown(TestTags.SELECT_ALL))
        entry("p:p02.jpg").performClick()
        compose.onNodeWithTag(TestTags.SELECTION_DELETE).performClick()
        compose.waitUntil(5_000) { deps.trashed.toList() == listOf("p02.jpg") && !shown(TestTags.SELECT_ALL) }

        compose.onNodeWithTag(TestTags.SELECT).performClick()
        waitFor(TestTags.SELECT_ALL)
        pressBack()
        compose.waitUntil(5_000) { !shown(TestTags.SELECT_ALL) }
        assertTrue("back only stops picking", shown(TestTags.ENTRIES))
    }

    @Test
    fun touchSelectAllAndBackCancels() {
        compose.setContent { TouchRoot(deps) }
        openTouchFolder()
        compose.onNodeWithTag(TestTags.ENTRIES).performScrollToKey("p:p00.jpg")
        entry("p:p00.jpg").performTouchInput { longClick() }
        waitFor(TestTags.SELECT_ALL)
        pressBack()
        compose.waitUntil(5_000) { !shown(TestTags.SELECTION_DELETE) }
        entry("p:p00.jpg").assertIsNotSelected()

        entry("p:p00.jpg").performTouchInput { longClick() }
        waitFor(TestTags.SELECT_ALL)
        compose.onNodeWithTag(TestTags.SELECT_ALL).performClick()
        compose.onNodeWithTag(TestTags.SELECTION_DELETE).performClick()
        compose.waitUntil(5_000) { deps.trashed.size == 60 }
    }

    @Test
    fun touchAFolderIsDeletedFromItsMenuAndTheTrashIsInTheFolderBar() {
        compose.setContent { TouchRoot(deps) }
        openTouchFolder()
        entry("d:Sub").performTouchInput { longClick() }
        waitFor(TestTags.MENU_DELETE)
        compose.onNodeWithTag(TestTags.MENU_DELETE).performClick()
        compose.waitUntil(5_000) { deps.trashed.toList() == listOf("Sub") && !shown(TestTags.entry("d:Sub")) }

        compose.onNodeWithTag(TestTags.FOLDER_TRASH).performTapInBar()
        waitFor(TestTags.trashRestore("Sub"))
    }

    @Test
    fun tvHoldingOkOnAPhotoOffersDeleteAndTheHeaderUndoes() {
        compose.setContent { TvRoot(deps) }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(rootCard).assertIsFocused() }.isSuccess }
        compose.onNodeWithTag(rootCard).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { runCatching { entry("d:Sub").assertIsFocused() }.isSuccess }
        entry("d:Sub").performKeyInput { pressKey(Key.DirectionDown) }
        entry("p:p00.jpg").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        entry("p:p01.jpg").assertIsFocused().performKeyInput { pressKey(Key.Menu) }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(TestTags.MENU_OPEN).assertIsFocused() }.isSuccess }
        compose.onNodeWithTag(TestTags.MENU_OPEN).performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag(TestTags.MENU_DELETE).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { deps.trashed.toList() == listOf("p01.jpg") && shown(TestTags.CULLING) }
        compose.waitUntil(5_000) { runCatching { entry("p:p02.jpg").assertIsFocused() }.isSuccess }

        // Right after, OK undoes instead of opening the photo.
        entry("p:p02.jpg").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { deps.trashed.isEmpty() && shown(TestTags.entry("p:p01.jpg")) }
        assertTrue(!shown(TestTags.VIEWER))

        // Once the remote moves on, OK opens photos again.
        entry("p:p02.jpg").performKeyInput { pressKey(Key.Menu) }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithTag(TestTags.MENU_OPEN).assertIsFocused() }.isSuccess }
        compose.onNodeWithTag(TestTags.MENU_OPEN).performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag(TestTags.MENU_DELETE).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { deps.trashed.toList() == listOf("p02.jpg") }
        compose.waitUntil(5_000) { runCatching { entry("p:p03.jpg").assertIsFocused() }.isSuccess }
        entry("p:p03.jpg").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitUntil(5_000) { !shown(TestTags.CULLING) }
        entry("p:p01.jpg").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        waitFor(TestTags.VIEWER)
        assertEquals(listOf("p02.jpg"), deps.trashed.toList())
    }

    @Test
    fun touchTheTrashListsAgainWhenOpenedAfterADeletion() {
        compose.setContent { TouchRoot(deps) }
        // Open the trash while it is empty, go back, delete, open it again.
        openServerTrash()
        waitFor(TestTags.TRASH)
        pressBack()
        openTouchFolder()
        entry("d:Sub").performTouchInput { longClick() }
        waitFor(TestTags.MENU_DELETE)
        compose.onNodeWithTag(TestTags.MENU_DELETE).performClick()
        compose.waitUntil(5_000) { deps.trashed.toList() == listOf("Sub") }
        compose.onNodeWithTag(TestTags.FOLDER_TRASH).performTapInBar()
        waitFor(TestTags.trashRestore("Sub"))
    }
}
