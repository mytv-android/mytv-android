package com.github.mytv.android.ui.screen.favorites.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.utils.FavoriteStaleReason
import com.github.mytv.android.ui.utils.adaptiveColumns
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.core.data.entities.channel.ChannelFavorite
import com.github.mytv.core.designsystem.Icon.Outlined

private enum class FavoriteAction { Top, Move, Replace, Remove }

/**
 * 长按收藏弹出的操作，与订阅源列表长按同一套（居中 Drawer + 两列 ListItem；竖屏 Drawer 自动画成底部弹层）。
 * 电视：置顶 | 移动位置；换成当前源的线路（占满一行）；取消收藏 | 返回。
 * 竖屏：置顶、调整顺序、换成当前源的线路、取消收藏；关闭靠点遮罩与返回键，不放「返回」。
 * 标题下一行写来源「订阅源 · 分组」，失效时改用错误色写失效原因。
 */
@Composable
fun FavoritesItemActions(
    modifier: Modifier = Modifier,
    favoriteProvider: () -> ChannelFavorite,
    staleReason: FavoriteStaleReason? = null,
    canMoveToTop: Boolean = true,
    canMove: Boolean = true,
    canReplace: Boolean = false,
    onDismissRequest: () -> Unit = {},
    onMoveToTop: () -> Unit = {},
    onMove: () -> Unit = {},
    onReorder: () -> Unit = {},
    onReplace: () -> Unit = {},
    onRemove: () -> Unit = {},
) {
    val favorite = favoriteProvider()
    val isPortrait = isPortraitLayout()

    val subtitle = when (staleReason) {
        FavoriteStaleReason.SOURCE_DELETED ->
            stringResource(R.string.ui_favorites_stale_source_deleted, favorite.iptvSourceName)

        FavoriteStaleReason.MISSING_IN_SOURCE ->
            stringResource(R.string.ui_favorites_stale_missing, favorite.iptvSourceName)

        null -> stringResource(R.string.ui_favorites_source_group, favorite.iptvSourceName, favorite.groupName)
    }

    // 初始焦点（电视）：失效且能换时落在「换成当前源的线路」，否则落在第一个可用项；竖屏触屏弹层不预先高亮
    val initialFocus = when {
        isPortrait -> null
        staleReason != null && canReplace -> FavoriteAction.Replace
        canMoveToTop -> FavoriteAction.Top
        canMove -> FavoriteAction.Move
        canReplace -> FavoriteAction.Replace
        else -> FavoriteAction.Remove
    }

    Drawer(
        modifier = modifier.width(5.gridColumns()),
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.Center,
        header = {
            FavoritesActionsHeader(
                title = favorite.channel.name,
                subtitle = subtitle,
                isWarning = staleReason != null,
            )
        },
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(adaptiveColumns(landscape = 2, portrait = 1)),
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                FavoritesActionItem(
                    modifier = Modifier.ifElse(initialFocus == FavoriteAction.Top, Modifier.focusOnLaunched()),
                    title = stringResource(R.string.ui_favorites_action_top),
                    imageVector = Outlined.KeyboardDoubleArrowUp,
                    onSelected = onMoveToTop,
                    disabled = !canMoveToTop,
                )
            }

            if (isPortrait) {
                item {
                    FavoritesActionItem(
                        title = stringResource(R.string.ui_favorites_action_reorder),
                        imageVector = Outlined.SwapVert,
                        onSelected = onReorder,
                        disabled = !canMove,
                    )
                }
            } else {
                item {
                    FavoritesActionItem(
                        modifier = Modifier.ifElse(initialFocus == FavoriteAction.Move, Modifier.focusOnLaunched()),
                        title = stringResource(R.string.ui_favorites_action_move),
                        imageVector = Outlined.ControlCamera,
                        onSelected = onMove,
                        disabled = !canMove,
                    )
                }
            }

            // 长文案占满一行
            item(span = { GridItemSpan(maxLineSpan) }) {
                FavoritesActionItem(
                    modifier = Modifier.ifElse(initialFocus == FavoriteAction.Replace, Modifier.focusOnLaunched()),
                    title = stringResource(R.string.ui_favorites_action_replace_line),
                    imageVector = Outlined.SyncAlt,
                    onSelected = onReplace,
                    disabled = !canReplace,
                )
            }

            item {
                FavoritesActionItem(
                    modifier = Modifier.ifElse(initialFocus == FavoriteAction.Remove, Modifier.focusOnLaunched()),
                    title = stringResource(R.string.ui_favorites_action_remove),
                    imageVector = Outlined.Delete,
                    onSelected = onRemove,
                )
            }

            if (!isPortrait) {
                item {
                    FavoritesActionItem(
                        title = stringResource(R.string.ui_return),
                        imageVector = Outlined.ArrowBackIosNew,
                        onSelected = onDismissRequest,
                    )
                }
            }
        }
    }
}

/**
 * 顶栏「整理失效」打开的抽屉：失效且当前源有同名台的批量换线路，找不到的一起取消收藏。
 */
@Composable
fun FavoritesTidyActions(
    modifier: Modifier = Modifier,
    staleCount: Int,
    replaceableCount: Int,
    onDismissRequest: () -> Unit = {},
    onReplaceAll: () -> Unit = {},
    onRemoveUnfixable: () -> Unit = {},
) {
    val unfixableCount = staleCount - replaceableCount
    // 初始焦点只给电视；竖屏触屏弹层不预先高亮
    val isPortrait = isPortraitLayout()

    Drawer(
        modifier = modifier.width(5.gridColumns()),
        onDismissRequest = onDismissRequest,
        position = DrawerPosition.Center,
        header = {
            FavoritesActionsHeader(
                title = stringResource(R.string.ui_favorites_tidy_title),
                subtitle = stringResource(R.string.ui_favorites_tidy_summary, staleCount, replaceableCount),
            )
        },
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FavoritesActionItem(
                modifier = Modifier.ifElse(!isPortrait && replaceableCount > 0, Modifier.focusOnLaunched()),
                title = stringResource(R.string.ui_favorites_tidy_replace, replaceableCount),
                imageVector = Outlined.SyncAlt,
                onSelected = onReplaceAll,
                disabled = replaceableCount == 0,
            )

            FavoritesActionItem(
                modifier = Modifier.ifElse(
                    !isPortrait && replaceableCount == 0 && unfixableCount > 0,
                    Modifier.focusOnLaunched(),
                ),
                title = stringResource(R.string.ui_favorites_tidy_remove, unfixableCount),
                imageVector = Outlined.Delete,
                onSelected = onRemoveUnfixable,
                disabled = unfixableCount == 0,
            )

            if (!isPortrait) {
                FavoritesActionItem(
                    title = stringResource(R.string.ui_return),
                    imageVector = Outlined.ArrowBackIosNew,
                    onSelected = onDismissRequest,
                )
            }
        }
    }
}

/** 抽屉标题 + 第二行说明：电视居中，竖屏底部弹层左对齐 */
@Composable
private fun FavoritesActionsHeader(
    title: String,
    subtitle: String,
    isWarning: Boolean = false,
) {
    val textAlign = if (isPortraitLayout()) TextAlign.Start else TextAlign.Center

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            title,
            modifier = Modifier.fillMaxWidth(),
            textAlign = textAlign,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            textAlign = textAlign,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isWarning) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FavoritesActionItem(
    modifier: Modifier = Modifier,
    title: String,
    imageVector: ImageVector,
    onSelected: () -> Unit = {},
    disabled: Boolean = false,
) {
    ListItem(
        modifier = modifier
            .fillMaxWidth()
            .ifElse(
                !disabled,
                Modifier.handleKeyEvents(onSelect = onSelected),
            ),
        selected = false,
        leadingContent = { Icon(imageVector, contentDescription = null) },
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        enabled = !disabled,
    )
}
