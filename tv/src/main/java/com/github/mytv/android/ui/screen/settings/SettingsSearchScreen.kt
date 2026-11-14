package com.github.mytv.android.ui.screen.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.github.mytv.android.R
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.search.components.SearchKeyboard
import com.github.mytv.android.ui.screen.settings.components.LocalSettingsPicker
import com.github.mytv.android.ui.screen.settings.components.SettingsFilePickerDialog
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.tryRequestFocus
import com.github.mytv.core.designsystem.Icon.Filled

/**
 * 设置搜索页：横屏复用现有搜索页（输入 + 虚拟键盘 + 设置行），竖屏复用搜索胶囊与分段列表。
 * 结果行为：单选设置就地打开选择面板（与设置页同一个面板）；有子页面就进入子页面；纯开关就地切换；其余进入所属分类。
 * [onCheckUpdate] 给「更新渠道」的选择面板用：选完按新渠道检查更新（与「应用」页一致）。
 */
@Composable
fun SettingsSearchScreen(
    modifier: Modifier = Modifier,
    onOpenSubCategory: (SettingsSubCategories) -> Unit = {},
    onOpenCategory: (SettingsCategories) -> Unit = {},
    onCheckUpdate: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val childPadding = rememberChildPadding()
    var keyword by rememberSaveable { mutableStateOf("") }
    // 就地切换开关后用它触发重组，让结果里的取值跟着变
    var revision by remember { mutableIntStateOf(0) }

    val entries = rememberSettingsSearchEntries(onCheckUpdate = onCheckUpdate)
    val categoryNames = SettingsCategories.entries.associateWith { stringResource(it.title) }
    // 输入时 entries 每次重组都是新列表；用内容签名做 key，避免每个按键都重建拼音索引
    val entriesSignature = entries.joinToString("|") { "${it.title}\u0001${it.value}\u0001${it.switchOn}" }
    val categorySignature = categoryNames.values.joinToString("|")
    val index = remember(entriesSignature, categorySignature) { SettingsSearchIndex(entries, categoryNames) }
    val results = remember(index, keyword, revision) { index.search(keyword) }

    val onSelect: (SettingsSearchEntry) -> Unit = { entry ->
        val subCategory = entry.subCategory
        val toggle = entry.onToggle
        when {
            subCategory != null -> onOpenSubCategory(subCategory)
            entry.isSwitch && toggle != null -> {
                toggle.invoke()
                revision++
            }
            else -> onOpenCategory(entry.category)
        }
    }

    AppScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    stringResource(R.string.ui_settings_search)
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        if (isPortraitLayout()) {
            Column(modifier = Modifier.fillMaxSize()) {
                TextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    placeholder = { Text(stringResource(R.string.ui_settings_search_hint)) },
                    leadingIcon = { Icon(Filled.Search, contentDescription = null) },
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
                        .heightIn(min = 56.dp),
                )
                when {
                    keyword.isBlank() -> Text(
                        text = stringResource(R.string.ui_settings_search_tip),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                    )

                    results.isEmpty() -> Text(
                        text = stringResource(R.string.ui_settings_search_no_result) + "\n" +
                            stringResource(R.string.ui_settings_search_no_result_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                    )

                    else -> SettingsSearchResults(
                        results = results,
                        onSelect = onSelect,
                        grouped = true,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    )
                }
            }
        } else {
            val inputFocusRequester = remember { FocusRequester() }
            val keyboardFocusRequester = remember { FocusRequester() }
            val firstResultFocusRequester = remember { FocusRequester() }
            LaunchedEffect(Unit) { inputFocusRequester.tryRequestFocus() }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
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
                        TextField(
                            value = keyword,
                            onValueChange = { keyword = it },
                            placeholder = { Text(stringResource(R.string.ui_settings_search_hint)) },
                            leadingIcon = { Icon(Filled.Search, contentDescription = null) },
                            modifier = Modifier
                                .width(4.gridColumns() - 32.dp)
                                .focusRequester(inputFocusRequester)
                                .focusProperties { next = keyboardFocusRequester },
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
                                showKeyboardOnFocus = true,
                            ),
                        )
                        SearchKeyboard(
                            modifier = Modifier.width(4.gridColumns() - 32.dp),
                            focusRequesterProvider = { keyboardFocusRequester },
                            onInput = { keyword += it },
                            onDelete = { if (keyword.isNotEmpty()) keyword = keyword.dropLast(1) },
                            onClear = { keyword = "" },
                        )
                    }
                }

                Box(modifier = Modifier.weight(2f).fillMaxHeight()) {
                    if (results.isEmpty()) {
                        SettingsSearchEmptyState(keyword = keyword)
                    } else {
                        SettingsSearchResults(
                            results = results,
                            onSelect = onSelect,
                            modifier = Modifier.fillMaxSize(),
                            firstItemFocusRequester = firstResultFocusRequester,
                            contentPadding = PaddingValues(
                                top = 20.dp,
                                end = childPadding.end,
                                bottom = childPadding.bottom,
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** 结果列表：横屏平铺、竖屏按分类分段。两种情况都用现有 SettingsListItem。 */
@Composable
fun SettingsSearchResults(
    results: List<SettingsSearchEntry>,
    onSelect: (SettingsSearchEntry) -> Unit,
    modifier: Modifier = Modifier,
    grouped: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    firstItemFocusRequester: FocusRequester? = null,
) {
    if (grouped) {
        LazyColumn(
            modifier = modifier,
            contentPadding = contentPadding,
        ) {
            settingsSearchResultGroups(results = results, onSelect = onSelect)
        }
    } else {
        LazyColumn(
            modifier = modifier,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(results) { index, entry ->
                SettingsSearchResultRow(
                    entry = entry,
                    index = when {
                        results.size == 1 -> 2
                        index == 0 -> 1
                        index == results.lastIndex -> -1
                        else -> 0
                    },
                    onSelect = onSelect,
                    modifier = if (index == 0 && firstItemFocusRequester != null) {
                        Modifier.focusRequester(firstItemFocusRequester)
                    } else {
                        Modifier
                    },
                )
            }
        }
    }
}

/** 竖屏结果：按分类分段（分类名 + 16dp 圆角分段组）；设置首页就地搜索与搜索页共用 */
fun LazyListScope.settingsSearchResultGroups(
    results: List<SettingsSearchEntry>,
    onSelect: (SettingsSearchEntry) -> Unit,
) {
    results.groupBy { it.category }.forEach { (category, entries) ->
        item(key = "search-header-${category.name}") {
            Text(
                text = stringResource(category.title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
            )
        }
        item(key = "search-group-${category.name}") {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(16.dp)),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                entries.forEachIndexed { index, entry ->
                    SettingsSearchResultRow(
                        entry = entry,
                        index = when {
                            entries.size == 1 -> 2
                            index == 0 -> 1
                            index == entries.lastIndex -> -1
                            else -> 0
                        },
                        onSelect = onSelect,
                    )
                }
            }
        }
    }
}

/**
 * 一条结果。单选设置（[SettingsSearchEntry.picker]）在这里就地打开选择面板，面板关闭后焦点回到本行（竖屏不放焦点）；
 * 其余交给 [onSelect]。
 */
@Composable
private fun SettingsSearchResultRow(
    entry: SettingsSearchEntry,
    index: Int,
    onSelect: (SettingsSearchEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val picker = LocalSettingsPicker.current
    val isPortrait = isPortraitLayout()
    val focusRequester = remember { FocusRequester() }
    val pickerSpec = entry.picker
    val filePickerMode = entry.filePickerMode
    var filePicking by remember(entry.title) { mutableStateOf(false) }
    val select: () -> Unit = {
        when {
            filePickerMode != null -> filePicking = true
            pickerSpec != null -> picker.open(pickerSpec, if (isPortrait) null else focusRequester)
            else -> onSelect(entry)
        }
    }
    val link = entry.subCategory != null || ((pickerSpec != null || filePickerMode != null) && isPortrait)
    val rowModifier = modifier.focusRequester(focusRequester)
    val categoryName = stringResource(entry.category.title)
    val supporting = if (entry.description.isNullOrBlank()) {
        categoryName
    } else {
        "$categoryName · ${entry.description}"
    }
    // 自由文本（UA、请求头等）可能很长，取值胶囊只展示前一段，避免把行撑开
    val value = entry.value?.takeIf { it.isNotBlank() }?.let {
        if (it.length > 32) it.take(32) + "…" else it
    }
    if (filePicking && filePickerMode != null) {
        SettingsFilePickerDialog(
            mode = filePickerMode,
            initialPath = entry.value.orEmpty(),
            onSelect = {
                entry.onFilePicked?.invoke(it)
                filePicking = false
            },
            onDismissRequest = { filePicking = false },
        )
    }
    when {
        entry.isSwitch -> SettingsListItem(
            modifier = rowModifier,
            headlineContent = entry.title,
            supportingContent = supporting,
            trailingContent = { Switch(entry.switchOn, null) },
            index = index,
            onSelect = select,
        )

        value != null -> SettingsListItem(
            modifier = rowModifier,
            headlineContent = entry.title,
            supportingContent = supporting,
            trailingContent = value,
            index = index,
            link = link,
            onSelect = select,
        )

        else -> SettingsListItem(
            modifier = rowModifier,
            headlineContent = entry.title,
            supportingContent = supporting,
            index = index,
            link = link,
            onSelect = select,
        )
    }
}

/** 与频道搜索的空状态一致：居中的 hero 卡片，标题 + 下一步提示。 */
@Composable
private fun SettingsSearchEmptyState(keyword: String) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = dynamicCinema.pageCard,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = dynamicCinema.shapes.hero,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 40.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(
                        if (keyword.isBlank()) R.string.ui_settings_search
                        else R.string.ui_settings_search_no_result
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        if (keyword.isBlank()) R.string.ui_settings_search_tip
                        else R.string.ui_settings_search_no_result_hint
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsSearchScreenPreview() {
    MyTvTheme {
        SettingsSearchScreen()
    }
}
