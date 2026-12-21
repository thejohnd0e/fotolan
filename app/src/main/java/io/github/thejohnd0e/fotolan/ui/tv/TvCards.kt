package io.github.thejohnd0e.fotolan.ui.tv

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.library.FolderRef
import io.github.thejohnd0e.fotolan.ui.Brand
import io.github.thejohnd0e.fotolan.ui.FolderCover
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.PreviewState
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.TintedIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Focus of one TV screen: every card has a key, reports when it gets focus, and can be given focus by
 * that key, for example when the user comes Back.
 */
class TvFocus(private val onFocused: (String) -> Unit) {
    private val requesters = HashMap<String, FocusRequester>()

    /** The card that got focus last; null when the screen has just appeared or a menu took focus away. */
    var current: String? = null
        private set

    fun requester(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun modifier(key: String): Modifier = Modifier.focusRequester(requester(key)).onFocusChanged {
        if (it.isFocused && !away) {
            current = key
            onFocused(key)
        }
    }

    private var away = false

    /**
     * What has focus now is about to go away, and a card must [request] focus afterwards. Until then the
     * system puts focus on some card by itself, which is not the user's choice and not remembered.
     */
    fun leave() {
        away = true
        current = null
    }

    /** Once everything is laid out, moves focus to the card [key]; does nothing if it is not on screen. */
    suspend fun request(key: String) {
        withFrameNanos { }
        away = false
        requesters[key]?.let(::requestFocusSafely)
    }
}

/** Left and Right stay in this row: at its ends they do nothing instead of jumping to a far card in another row. */
fun Modifier.focusRow(): Modifier = focusProperties { onExit = { if (requestedFocusDirection.isSideways()) cancelFocusChange() } }.focusGroup()

internal fun FocusDirection.isSideways() = this == FocusDirection.Left || this == FocusDirection.Right

/** The target may have left composition (e.g. the list changed meanwhile); focus then stays where it is. */
internal fun requestFocusSafely(requester: FocusRequester) {
    try {
        requester.requestFocus()
    } catch (_: IllegalStateException) {
    }
}

/**
 * Anything that can be chosen on TV: the focused card grows a little and gets a light ring, visible
 * across a room. Holding OK, or the Menu key, calls [onLongClick].
 */
@Composable
fun TvCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    radius: Dp = 10.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val menuLabel = onLongClick?.let { stringResource(R.string.folder_menu) }
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "focus")
    val shape = RoundedCornerShape(radius)
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f) // above its neighbours
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .border(3.dp, if (focused) Color.White else Color.Transparent, shape)
            .clip(shape)
            .background(Brand.Surface)
            .onKeyEvent { event ->
                if (onLongClick == null || event.key != Key.Menu) return@onKeyEvent false
                if (event.type == KeyEventType.KeyUp) onLongClick()
                true
            }
            .focusProperties { canFocus = true } // also after a touch, e.g. from an air mouse
            .combinedClickable(
                interactionSource = interactions,
                indication = null,
                onLongClickLabel = menuLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            ),
        content = content,
    )
}

val TvFolderCardWidth = 186.dp
private val CoverHeight = 112.dp
private val CaptionHeight = 50.dp

/** A folder with its cover, name and one line about it, marked if it is a favourite or plays at the start. */
@Composable
fun TvFolderCard(
    app: FotoLanApp,
    title: String,
    caption: String,
    preview: PreviewState,
    attempt: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    favorite: Boolean = false,
    startup: Boolean = false,
    coverHeight: Dp = CoverHeight,
) {
    TvCard(onClick, modifier, onLongClick) {
        Column(Modifier.fillMaxWidth()) {
            FolderCover(app, preview, attempt, Brand.Muted, Modifier.fillMaxWidth().height(coverHeight).background(Brand.SurfaceHigh))
            Column(Modifier.height(CaptionHeight).padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (favorite) {
                        TintedIcon(R.drawable.ic_star, Brand.Star, 13.dp)
                        Spacer(Modifier.width(4.dp))
                    }
                    if (startup) {
                        TintedIcon(R.drawable.ic_launch, Brand.Star, 13.dp)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        caption,
                        style = MaterialTheme.typography.bodySmall,
                        color = Brand.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** A card of the same size that does something else: an icon and a name. */
@Composable
fun TvActionCard(@DrawableRes icon: Int, title: String, caption: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TvCard(onClick, modifier) {
        Column(
            Modifier.fillMaxWidth().height(CoverHeight + CaptionHeight).padding(12.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TintedIcon(icon, Brand.Muted, 32.dp)
            Spacer(Modifier.height(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (caption != null) Text(caption, style = MaterialTheme.typography.bodySmall, color = Brand.Muted, maxLines = 1)
        }
    }
}

/** The place of a card while its server is being asked. Cannot be focused. */
@Composable
fun TvCardPlaceholder() {
    Box(Modifier.width(TvFolderCardWidth).height(CoverHeight + CaptionHeight).clip(RoundedCornerShape(10.dp)).background(Brand.Surface))
}

/** The first of those places. It holds focus, so that the user sees where they are, and says why it takes long. */
@Composable
fun TvConnectingCard(modifier: Modifier) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(800)
        slow = true
    }
    TvCard(onClick = {}, modifier) {
        Box(Modifier.fillMaxWidth().height(CoverHeight + CaptionHeight).padding(12.dp), contentAlignment = Alignment.Center) {
            if (slow) Text(stringResource(R.string.home_connecting), style = MaterialTheme.typography.titleSmall, color = Brand.Muted)
        }
    }
}

/** The folder whose menu is open. */
data class FolderMenu(val folder: FolderRef, val title: String)

/**
 * The menu of a folder, opened by holding OK on it. Covers the screen until something is chosen or Back
 * is pressed; focus cannot leave it. The startup switch stays open to show its new state.
 */
@Composable
fun TvFolderMenu(
    app: FotoLanApp,
    menu: FolderMenu,
    onSlideshow: () -> Unit,
    onFavorite: (favorite: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    BackHandler(onBack = onDismiss)
    val saved by app.deps.frameSettings.savedFolders.collectAsStateWithLifecycle(initialValue = null)
    val startupFolder by app.deps.frameSettings.startupFolder.collectAsStateWithLifecycle(initialValue = null)
    val favorite = saved?.contains(menu.folder) ?: return // read in a moment
    val startup = startupFolder == menu.folder
    val playable = app.deps.previews.recent(menu.folder)?.photos != 0
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        requestFocusSafely(first)
    }
    // OK is still held down when the menu opens. Ignore it until it is pressed anew, or it would choose the first item.
    var released by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3000000))
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) released = true
                !released
            }
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(380.dp).clip(RoundedCornerShape(14.dp)).background(Brand.Surface).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                menu.title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            if (playable) {
                MenuItem(
                    R.drawable.ic_play,
                    stringResource(R.string.frame_start),
                    onSlideshow,
                    Modifier.focusRequester(first).testTag(TestTags.MENU_SLIDESHOW),
                )
            }
            MenuItem(
                if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline,
                stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add),
                onClick = { onFavorite(!favorite) },
                modifier = (if (playable) Modifier else Modifier.focusRequester(first)).testTag(TestTags.MENU_FAVORITE),
            )
            if (playable) {
                MenuItem(
                    R.drawable.ic_launch,
                    stringResource(R.string.startup_slideshow),
                    onClick = { scope.launch { app.deps.frameSettings.setStartup(if (startup) null else menu.folder) } },
                    modifier = Modifier.testTag(TestTags.MENU_STARTUP),
                    state = stringResource(if (startup) R.string.startup_enabled else R.string.startup_disabled),
                )
            }
            if (onDelete != null) {
                MenuItem(R.drawable.ic_delete, stringResource(R.string.delete_folder), onDelete, Modifier.testTag(TestTags.MENU_DELETE))
            }
        }
    }
}

/** The menu of a photo, opened by holding OK on it: open it, or delete it into the trash. */
@Composable
fun TvPhotoMenu(name: String, onOpen: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        requestFocusSafely(first)
    }
    // OK is still held down when the menu opens; ignore it until it is pressed anew.
    var released by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xB3000000))
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) released = true
                !released
            }
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(380.dp).clip(RoundedCornerShape(14.dp)).background(Brand.Surface).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
            MenuItem(R.drawable.ic_photo, stringResource(R.string.photo_open), onOpen, Modifier.focusRequester(first).testTag(TestTags.MENU_OPEN))
            MenuItem(R.drawable.ic_delete, stringResource(R.string.delete_photo), onDelete, Modifier.testTag(TestTags.MENU_DELETE))
        }
    }
}

@Composable
private fun MenuItem(@DrawableRes icon: Int, text: String, onClick: () -> Unit, modifier: Modifier, state: String? = null) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val color = if (focused) Brand.Ink else Brand.Silver
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Color.White else Brand.SurfaceHigh)
            .focusProperties { canFocus = true }
            .combinedClickable(interactionSource = interactions, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TintedIcon(icon, color, 20.dp)
        Spacer(Modifier.size(12.dp))
        Column {
            Text(text, color = color, style = MaterialTheme.typography.titleSmall)
            if (state != null) Text(state, color = if (focused) Color(0xFF4D5360) else Brand.Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
