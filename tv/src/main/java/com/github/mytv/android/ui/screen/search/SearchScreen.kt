package com.github.mytv.android.ui.screen.search

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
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
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelGroupList.Companion.channelList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.epg.EpgList
import com.github.mytv.core.data.entities.epg.EpgList.Companion.recentProgramme
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.PortraitChannelListItem
import com.github.mytv.android.ui.screen.components.portrait.SegmentedGap
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.components.portrait.segmentedCorners
import com.github.mytv.android.ui.screen.search.components.SearchKeyboard
import com.github.mytv.android.ui.screen.search.components.SearchResult
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.TrackScreen
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.tryRequestFocus

/** 遥控器语音键码：Android TV 遥控的语音/搜索键，以及语音助手键 */
private val VOICE_KEY_CODES = setOf(KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_VOICE_ASSIST)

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

    val context = LocalContext.current
    val voiceAvailable = remember(context) {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).resolveActivity(context.packageManager) != null
    }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { keyWord = it }
        }
    }
    val launchVoice: () -> Unit = {
        runCatching {
            voiceLauncher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            )
        }
    }
    // 遥控器语音键：按下即调起系统语音识别，结果回填搜索框
    val voiceKeyModifier = Modifier.onPreviewKeyEvent {
        if (it.nativeKeyEvent.action == KeyEvent.ACTION_DOWN &&
            it.nativeKeyEvent.repeatCount == 0 &&
            it.nativeKeyEvent.keyCode in VOICE_KEY_CODES &&
            voiceAvailable
        ) {
            launchVoice()
            true
        } else {
            false
        }
    }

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
        if (isPortraitLayout()) {
            val inputFocusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) { inputFocusRequester.tryRequestFocus() }
            val colors = MaterialTheme.colorScheme

            Column(modifier = Modifier.fillMaxSize().then(voiceKeyModifier)) {
                // Search bar 外观：56dp 高、全圆角、容器色比主题背景亮一级、无下划线
                TextField(
                    value = keyWord,
                    onValueChange = { keyWord = it },
                    placeholder = { Text(stringResource(R.string.ui_search_keyword_hint)) },
                    leadingIcon = { Icon(Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (voiceAvailable) {
                            IconButton(onClick = launchVoice) {
                                Icon(
                                    Filled.Mic,
                                    contentDescription = stringResource(R.string.ui_search_voice),
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = portraitContainerColor(),
                        unfocusedContainerColor = portraitContainerColor(),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .focusRequester(inputFocusRequester),
                )
                if (keyWord.isBlank()) {
                    Text(
                        text = stringResource(R.string.ui_portrait_search_tip),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(SegmentedGap),
                ) {
                    itemsIndexed(searchResult) { index, channel ->
                        PortraitChannelListItem(
                            channelProvider = { channel },
                            corners = segmentedCorners(index, searchResult.size),
                            recentEpgProgrammeProvider = {
                                epgListProvider().recentProgramme(channel, Configs.epgSourceFollowIptv)
                            },
                            onClick = { onChannelSelected(channel) },
                            onLongClick = { onChannelFavoriteToggle(channel) },
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = voiceKeyModifier,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // 输入框与键盘放在一块 card 72% 的容器里，和结果区分开
                Surface(
                    modifier = Modifier
                        .padding(start = childPadding.start)
                        .width(4.gridColumns())
                        .weight(1f),
                    color = dynamicCinema.pageCard,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = dynamicCinema.shapes.hero,
                ) {
                    Column(
                        modifier = Modifier
                            .padding(16.dp)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // 填充式胶囊输入框：左侧搜索图标；聚焦时反色
                        TextField(
                            value = keyWord,
                            onValueChange = { keyWord = it },
                            placeholder = { Text(stringResource(R.string.ui_search_keyword_hint)) },
                            leadingIcon = { Icon(Filled.Search, contentDescription = null) },
                            modifier = Modifier.width(4.gridColumns() - 32.dp)
                                .focusProperties {
                                    previous = prevFieldFocus
                                    next = nextFieldFocus
                                },
                            singleLine = true,
                            maxLines = 1,
                            shape = dynamicCinema.shapes.pill,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = dynamicCinema.focus.container,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                focusedTextColor = dynamicCinema.focus.content,
                                focusedLeadingIconColor = dynamicCinema.focus.content,
                                focusedPlaceholderColor = dynamicCinema.focus.content.copy(alpha = 0.74f),
                                cursorColor = dynamicCinema.focus.accent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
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
                            onVoice = if (voiceAvailable) launchVoice else null,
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
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SearchScreenPreview() {
    MyTvTheme {
        SearchScreen()
        PreviewWithLayoutGrids { }
    }
}