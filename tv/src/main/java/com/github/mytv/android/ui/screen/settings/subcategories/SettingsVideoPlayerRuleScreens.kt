package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsEditDialog
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsOptionRow
import com.github.mytv.android.ui.screen.settings.components.SettingsSwitchRow
import com.github.mytv.android.ui.screen.settings.components.SettingsTextField
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.focusOnLaunched

/** 分段列表里第 [i] 项（共 [size] 项）的圆角位置：首项 1、末项 -1、中间 0、只有一项 2 */
internal fun segmentIndex(i: Int, size: Int) = when {
    size == 1 -> 2
    i == 0 -> 1
    i == size - 1 -> -1
    else -> 0
}

/** 正则为空或无法编译时返回错误文案 */
@Composable
private fun regexError(pattern: String): String? {
    val invalid = stringResource(R.string.ui_settings_edit_invalid_regex)
    return if (pattern.isBlank() || runCatching { Regex(pattern) }.isFailure) invalid else null
}

/**
 * 播放器代理规则：地址匹配正则时改走指定代理。原先只能在网页面板编辑，现在应用内可增删改。
 */
@Composable
fun SettingsVideoPlayerProxyRuleScreen(
    modifier: Modifier = Modifier,
    ruleListProvider: () -> Configs.VideoPlayerProxyRuleList = { Configs.VideoPlayerProxyRuleList() },
    onRuleListChange: (Configs.VideoPlayerProxyRuleList) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val rules = ruleListProvider().list
    // null 不显示编辑框，-1 新增，其余为正在编辑的下标
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.settings_category_network)} / " +
                    stringResource(R.string.ui_player_view_proxy_rules)
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        val total = rules.size + 1

        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_settings_rule_add),
                supportingContent = stringResource(R.string.ui_player_view_proxy_rules_desc),
                trailingIcon = Filled.Add,
                index = segmentIndex(0, total),
                onSelect = { editingIndex = -1 },
            )
        }

        rules.forEachIndexed { i, rule ->
            item {
                SettingsListItem(
                    headlineContent = rule.pattern,
                    supportingContent = rule.proxy,
                    index = segmentIndex(i + 1, total),
                    onSelect = { editingIndex = i },
                )
            }
        }
    }

    editingIndex?.let { index ->
        val original = rules.getOrNull(index)
        var pattern by remember { mutableStateOf(original?.pattern ?: "") }
        var proxy by remember { mutableStateOf(original?.proxy ?: "") }
        val patternError = regexError(pattern.trim())
        val proxyError = if (proxy.isBlank()) stringResource(R.string.ui_settings_edit_required) else null

        SettingsEditDialog(
            title = stringResource(
                if (original == null) R.string.ui_settings_rule_add else R.string.ui_settings_rule_edit
            ),
            onDismissRequest = { editingIndex = null },
            confirmEnabled = patternError == null && proxyError == null,
            onConfirm = {
                if (patternError == null && proxyError == null) {
                    val updated = Configs.VideoPlayerProxyRule(pattern = pattern.trim(), proxy = proxy.trim())
                    onRuleListChange(
                        Configs.VideoPlayerProxyRuleList(
                            if (original == null) rules + updated
                            else rules.mapIndexed { i, it -> if (i == index) updated else it }
                        )
                    )
                    editingIndex = null
                }
            },
            onDelete = original?.let {
                {
                    onRuleListChange(Configs.VideoPlayerProxyRuleList(rules.filterIndexed { i, _ -> i != index }))
                    editingIndex = null
                }
            },
        ) {
            SettingsTextField(
                modifier = Modifier.focusOnLaunched(),
                value = pattern,
                onValueChange = { pattern = it },
                label = stringResource(R.string.ui_settings_rule_pattern),
                placeholder = ".*example\\.com.*",
                supportingText = patternError.takeIf { pattern.isNotEmpty() },
                isError = patternError != null && pattern.isNotEmpty(),
            )
            SettingsTextField(
                value = proxy,
                onValueChange = { proxy = it },
                label = stringResource(R.string.ui_player_view_proxy),
                placeholder = "http://host:port / socks5://host:port",
            )
        }
    }
}

/**
 * 播放器正则解码配置：地址匹配正则时使用指定内核与解码方式（优先于全局设置）。
 */
@Composable
fun SettingsVideoPlayerDecoderRegexScreen(
    modifier: Modifier = Modifier,
    configListProvider: () -> Configs.VideoPlayerDecoderConfigList = { Configs.VideoPlayerDecoderConfigList() },
    onConfigListChange: (Configs.VideoPlayerDecoderConfigList) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val configs = configListProvider().list
    var editingIndex by remember { mutableStateOf<Int?>(null) }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.settings_category_player)} / " +
                    stringResource(R.string.ui_player_view_decoder_regex)
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        val total = configs.size + 1

        item {
            SettingsListItem(
                modifier = Modifier.focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_settings_rule_add),
                supportingContent = stringResource(R.string.ui_player_view_decoder_regex_desc),
                trailingIcon = Filled.Add,
                index = segmentIndex(0, total),
                onSelect = { editingIndex = -1 },
            )
        }

        configs.forEachIndexed { i, config ->
            item {
                val softDecode = stringResource(R.string.ui_player_view_force_soft_decode)
                SettingsListItem(
                    headlineContent = config.pattern,
                    supportingContent = config.core.label + if (config.forceSoftDecode) " · $softDecode" else "",
                    index = segmentIndex(i + 1, total),
                    onSelect = { editingIndex = i },
                )
            }
        }
    }

    editingIndex?.let { index ->
        val original = configs.getOrNull(index)
        var pattern by remember { mutableStateOf(original?.pattern ?: "") }
        var core by remember { mutableStateOf(original?.core ?: Configs.VideoPlayerCore.MEDIA3) }
        var forceSoftDecode by remember { mutableStateOf(original?.forceSoftDecode ?: false) }
        val patternError = regexError(pattern.trim())

        SettingsEditDialog(
            title = stringResource(
                if (original == null) R.string.ui_settings_rule_add else R.string.ui_settings_rule_edit
            ),
            onDismissRequest = { editingIndex = null },
            confirmEnabled = patternError == null,
            onConfirm = {
                if (patternError == null) {
                    val updated = Configs.VideoPlayerDecoderConfig(
                        pattern = pattern.trim(),
                        core = core,
                        forceSoftDecode = forceSoftDecode,
                    )
                    onConfigListChange(
                        Configs.VideoPlayerDecoderConfigList(
                            if (original == null) configs + updated
                            else configs.mapIndexed { i, it -> if (i == index) updated else it }
                        )
                    )
                    editingIndex = null
                }
            },
            onDelete = original?.let {
                {
                    onConfigListChange(
                        Configs.VideoPlayerDecoderConfigList(configs.filterIndexed { i, _ -> i != index })
                    )
                    editingIndex = null
                }
            },
        ) {
            SettingsTextField(
                modifier = Modifier.focusOnLaunched(),
                value = pattern,
                onValueChange = { pattern = it },
                label = stringResource(R.string.ui_settings_rule_pattern),
                placeholder = ".*example\\.com.*",
                supportingText = patternError.takeIf { pattern.isNotEmpty() },
                isError = patternError != null && pattern.isNotEmpty(),
            )
            SettingsOptionRow(
                label = stringResource(R.string.ui_player_view_player_core),
                options = Configs.VideoPlayerCore.entries.map { it to it.label },
                selected = core,
                onSelect = { core = it },
            )
            SettingsSwitchRow(
                text = stringResource(R.string.ui_player_view_force_soft_decode),
                checked = forceSoftDecode,
                onCheckedChange = { forceSoftDecode = it },
            )
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerProxyRuleScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerProxyRuleScreen(
            ruleListProvider = {
                Configs.VideoPlayerProxyRuleList(
                    listOf(Configs.VideoPlayerProxyRule(".*example\\.com.*", "socks5://127.0.0.1:1080"))
                )
            },
        )
    }
}
