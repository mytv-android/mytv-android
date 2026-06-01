package top.yogiczy.mytv.tv.ui.screen.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.promeg.pinyinhelper.Pinyin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.entities.channel.Channel
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList
import top.yogiczy.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import top.yogiczy.mytv.core.data.entities.channel.ChannelList
import top.yogiczy.mytv.core.data.entities.epg.EpgList
import top.yogiczy.mytv.tv.ui.material.Surface
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.screen.search.components.SearchKeyboard
import top.yogiczy.mytv.tv.ui.screen.search.components.SearchResult
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.tooling.PreviewWithLayoutGrids
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.TrackScreen
import top.yogiczy.mytv.tv.R
import androidx.compose.ui.res.stringResource
import top.yogiczy.mytv.tv.ui.utils.Configs

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, FlowPreview::class)
@Composable
fun SearchScreen(
    modifier: Modifier = Modifier,
    channelGroupListProvider: () -> ChannelGroupList = { ChannelGroupList() },
    onChannelSelected: (Channel) -> Unit = {},
    onChannelFavoriteToggle: (Channel) -> Unit = {},
    epgListProvider: () -> EpgList = { EpgList() },
    onBackPressed: () -> Unit = {},
) {
    TrackScreen("search")
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val childPadding = rememberChildPadding()
    val focusManager = LocalFocusManager.current
    var keyWord by rememberSaveable { mutableStateOf("") }

    val (nextFieldFocus, prevFieldFocus) = remember { FocusRequester.createRefs() }

    val channelGroupList = channelGroupListProvider()

    // 之前的 derivedStateOf 嵌套 filter+map+pinyin 链每次按键都在主线程同步执行，输入卡顿。
    // 改为 snapshotFlow + debounce(200ms) + mapLatest + Dispatchers.Default 异步计算，
    // 用户连续输入时只在停顿后做一次过滤，CPU 重活也不阻塞 UI。
    var searchResult by remember { mutableStateOf(ChannelList()) }
    LaunchedEffect(channelGroupList) {
        snapshotFlow { keyWord }
            .distinctUntilChanged()
            .debounce(200)
            .mapLatest { kw ->
                if (kw.isEmpty()) ChannelList()
                else withContext(Dispatchers.Default) {
                    val filtered = ChannelGroupList(channelGroupList.filter {
                        !Configs.iptvChannelGroupEncrypted || !it.name.matches(Regex(".*_\\d+$"))
                    }.map { group ->
                        group.copy(
                            channelList = ChannelList(group.channelList.filter { channel ->
                                Configs.iptvChannelHiddenList.none { regex ->
                                    regex.toRegex().matches(channel.name)
                                }
                            })
                        )
                    }.filter { it.channelList.isNotEmpty() }).channelList

                    val searchKey = kw.lowercase()
                    val hasNonAscii = searchKey.any { it.code > 127 }
                    ChannelList(filtered.filter { channel ->
                        if (hasNonAscii) {
                            channel.name.lowercase().contains(searchKey)
                        } else {
                            Pinyin.toPinyin(channel.name, ",")
                                .split(",")
                                .joinToString("") { it.firstOrNull()?.lowercase() ?: "" }
                                .contains(searchKey)
                        }
                    })
                }
            }
            .collect { searchResult = it }
    }

    AppScreen(
        modifier = modifier,
        focusRequesterProvider = { prevFieldFocus },
        header = {
            Text(stringResource(R.string.ui_dashboard_module_search))
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            // Input + keyboard in a tonal container, visually separated from results
            Surface(
                modifier = Modifier
                    .padding(start = childPadding.start)
                    .width(4.gridColumns())
                    .weight(1f),
                color = dynamicCinema.surfaces.content,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = dynamicCinema.shapes.content,
            ) {
                Column(
                    modifier = Modifier
                        .padding(16.dp)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = keyWord,
                        onValueChange = { keyWord = it },
                        label = { Text(stringResource(R.string.ui_search_keyword_hint)) },
                        modifier = Modifier.width(4.gridColumns() - 32.dp)
                            .focusProperties {
                                previous = prevFieldFocus
                                next = nextFieldFocus
                            },
                        singleLine = true,
                        maxLines = 1,
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Search,
                            showKeyboardOnFocus = true
                        ),
                        keyboardActions = KeyboardActions(
                            onNext = {
                                focusManager.moveFocus(
                                    FocusDirection.Next
                                )
                            },
                            onPrevious = {
                                focusManager.moveFocus(
                                    FocusDirection.Previous
                                )
                            },
                        )
                    )
                    SearchKeyboard(
                        modifier = Modifier.width(4.gridColumns() - 32.dp),
                        focusRequesterProvider = { nextFieldFocus },
                        onInput = { keyWord += it },
                        onDelete = { if (keyWord.isNotEmpty()) keyWord = keyWord.dropLast(1) },
                        onClear = { keyWord = "" },
                    )
                }
            }

            SearchResult(
                modifier = Modifier
                    .weight(2f),
                keywordProvider = { keyWord },
                channelListProvider = { searchResult },
                onChannelSelected = onChannelSelected,
                onChannelFavoriteToggle = onChannelFavoriteToggle,
                epgListProvider = epgListProvider,
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SearchScreenPreview() {
    MyTvTheme {
        SearchScreen()
        PreviewWithLayoutGrids { }
    }
}