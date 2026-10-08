package top.yogiczy.mytv.tv.ui.screen.settings.subcategories

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yogiczy.mytv.tv.ui.material.ListItem
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScaffoldHeaderBtn
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.Screens
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import java.util.Locale
import top.yogiczy.mytv.tv.ui.utils.adaptiveColumns

@Composable
fun SettingsStartupScreen(
    modifier: Modifier = Modifier,
    currentStartupPage: String = Screens.Dashboard.name,
    onSelect: (String) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val pageList = listOf(
        stringResource(R.string.ui_dashboard_module_dashboard),
        stringResource(R.string.ui_dashboard_module_live),
        stringResource(R.string.ui_dashboard_module_epg_guide),
        stringResource(R.string.ui_dashboard_module_all_channels),
        stringResource(R.string.ui_dashboard_module_favorites),
        stringResource(R.string.ui_dashboard_module_search),
        stringResource(R.string.ui_dashboard_module_multi_view)
    )
    val pageValueList = listOf(
        Screens.Dashboard.name,
        Screens.Live.name,
        Screens.EpgGuide.name,
        Screens.Channels.name,
        Screens.Favorites.name,
        Screens.Search.name,
        Screens.MultiView.name
    )
    val childPadding = rememberChildPadding()
    AppScreen(
        modifier = modifier,
        header = { Text("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_general)} / ${stringResource(R.string.ui_app_startup_page)}") },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyVerticalGrid(
            modifier = Modifier,
            columns = GridCells.Fixed(adaptiveColumns(landscape = 6, portrait = 2)),
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(pageList, key = { index, pageName -> pageName }) { index, pageName ->
                ListItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .handleKeyEvents(onSelect = {
                            onSelect(pageValueList[index])
                            onBackPressed()
                        }),
                    selected = currentStartupPage == pageValueList[index],
                    headlineContent = {
                        Text(
                            text = pageName,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Start,
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 2
                        )
                    },
                )
            }
        }
    }
}