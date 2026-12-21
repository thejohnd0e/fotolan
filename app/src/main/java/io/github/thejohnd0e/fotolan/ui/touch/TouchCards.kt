package io.github.thejohnd0e.fotolan.ui.touch

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.thejohnd0e.fotolan.R
import io.github.thejohnd0e.fotolan.ui.FolderCover
import io.github.thejohnd0e.fotolan.ui.FotoLanApp
import io.github.thejohnd0e.fotolan.ui.PreviewState
import io.github.thejohnd0e.fotolan.ui.TestTags
import io.github.thejohnd0e.fotolan.ui.TintedIcon

internal val CardShape = RoundedCornerShape(14.dp)
private const val COVER_RATIO = 1.6f
private val CaptionHeight = 56.dp

/** A folder with its cover, name and one line about it. Holding a finger on it opens its menu: slideshow and favourite. */
@Composable
internal fun TouchFolderCard(
    app: FotoLanApp,
    title: String,
    caption: String,
    preview: PreviewState,
    attempt: Int,
    favorite: Boolean,
    onClick: () -> Unit,
    onFavorite: (favorite: Boolean) -> Unit,
    onSlideshow: () -> Unit,
    modifier: Modifier = Modifier,
    showStar: Boolean = favorite,
    onDelete: (() -> Unit)? = null,
) {
    // Offered also while the folder is still being looked at; a folder without photos says so when it starts.
    val playable = (preview as? PreviewState.Found)?.preview?.photos != 0
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        Column(
            modifier
                .fillMaxWidth()
                .clip(CardShape)
                .background(colors.surfaceContainer)
                .combinedClickable(
                    onLongClickLabel = stringResource(R.string.folder_menu),
                    onLongClick = { menu = true },
                    onClick = onClick,
                ),
        ) {
            FolderCover(
                app,
                preview,
                attempt,
                iconColor = colors.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().aspectRatio(COVER_RATIO).background(colors.surfaceContainerHigh),
            )
            Caption {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showStar) {
                        TintedIcon(R.drawable.ic_star, colors.tertiary, 14.dp)
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        caption,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (playable) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.frame_start)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_play), contentDescription = null) },
                    onClick = {
                        menu = false
                        onSlideshow()
                    },
                    modifier = Modifier.testTag(TestTags.MENU_SLIDESHOW),
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(if (favorite) R.string.favorite_remove else R.string.favorite_add)) },
                leadingIcon = {
                    Icon(painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline), contentDescription = null)
                },
                onClick = {
                    menu = false
                    onFavorite(!favorite)
                },
                modifier = Modifier.testTag(TestTags.MENU_FAVORITE),
            )
            if (onDelete != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.delete_folder)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
                    onClick = {
                        menu = false
                        onDelete()
                    },
                    modifier = Modifier.testTag(TestTags.MENU_DELETE),
                )
            }
        }
    }
}

/** A card of the same size that leads to the folders that did not fit. */
@Composable
internal fun TouchAllFoldersCard(count: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().clip(CardShape).background(colors.surfaceContainer).combinedClickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(COVER_RATIO), contentAlignment = Alignment.Center) {
            TintedIcon(R.drawable.ic_folder, colors.onSurfaceVariant, 40.dp)
        }
        Caption {
            Text(stringResource(R.string.home_all_folders), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(count, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** The place of a card while its server is being asked. */
@Composable
internal fun TouchCardPlaceholder() {
    Column(Modifier.fillMaxWidth().clip(CardShape).background(MaterialTheme.colorScheme.surfaceContainer)) {
        Spacer(Modifier.fillMaxWidth().aspectRatio(COVER_RATIO))
        Spacer(Modifier.height(CaptionHeight))
    }
}

@Composable
private fun Caption(content: @Composable () -> Unit) {
    Column(
        Modifier.height(CaptionHeight).padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) { content() }
}
