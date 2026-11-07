// https://github.com/aaa1115910/bv/blob/ef89ab0dac6acb438e7592f8d9bd50bc56411a26/app/tv/src/main/kotlin/dev/aaa1115910/bv/tv/screens/settings/MediaCodecScreen.kt

package com.github.mytv.android.ui.screen.settings.subcategories

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.material.SimplePopup
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagColors
import com.github.mytv.android.ui.material.TagSize
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.SegmentedGap
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.screen.settings.components.LocalSettingsItemPosition
import com.github.mytv.android.ui.screen.settings.components.SettingsItemPosition
import com.github.mytv.android.ui.screen.settings.components.SettingsPageHeader
import com.github.mytv.android.ui.screen.settings.components.SettingsSectionHeader
import com.github.mytv.android.ui.screen.settings.components.settingsItemShape
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.utils.saveFocusRestorer
import com.github.mytv.android.ui.utils.tryRequestFocus
import com.github.mytv.core.data.utils.CodecInfoData
import com.github.mytv.core.data.utils.CodecMedia
import com.github.mytv.core.data.utils.CodecMode
import com.github.mytv.core.data.utils.CodecType
import com.github.mytv.core.data.utils.CodecUtil
import com.github.mytv.core.designsystem.Icon.Filled
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 本机支持的音视频格式：每个解码器一行（同一格式的硬解、软解各一行，用标签区分），视频、音频分两组。
 * - 电视：标题 + 摘要固定在两栏上方；左 3/8 列表，右 5/8 详情卡片（不接收焦点、不滚动）跟着焦点行变，
 *   焦点离开列表（如到「返回」）时当前行显示已选色。
 * - 竖屏：单列，大标题随列表滚动；点一行在底部弹层里看详情。
 */
@Composable
fun SettingsDecoderInfoScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
    workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val isPortrait = isPortraitLayout()
    // null = 还在读取；视频在前、音频在后，组内保持系统返回的顺序
    var decoders by remember { mutableStateOf<List<CodecInfoData>?>(null) }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var sheetDecoder by remember { mutableStateOf<CodecInfoData?>(null) }
    val selectedRowFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()

    LaunchedEffect(workerDispatcher) {
        decoders = withContext(workerDispatcher) {
            CodecUtil.parseCodecs(CodecType.Decoder).sortedBy { it.media != CodecMedia.Video }
        }
    }

    val allDecoders = decoders.orEmpty()
    val videoCount = allDecoders.count { it.media == CodecMedia.Video }
    val hasDecoders = allDecoders.isNotEmpty()
    // 电视：读完后把焦点放到当前行（等一帧，行挂上焦点树后再请求）
    LaunchedEffect(hasDecoders, isPortrait) {
        if (hasDecoders && !isPortrait) {
            withFrameNanos { }
            selectedRowFocusRequester.tryRequestFocus()
        }
    }
    // 回到第一行时连同「视频」小标题一起滚回顶部
    LaunchedEffect(selectedIndex) {
        if (selectedIndex == 0 && listState.firstVisibleItemIndex > 0) listState.animateScrollToItem(0)
    }

    val title = stringResource(R.string.ui_debug_decoder_info)
    val summary = decoders?.let { decoderSummary(it, videoCount) }

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        // 标题在内容区，顶栏只留返回
        header = {},
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        if (isPortrait) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentedGap),
            ) {
                item(contentType = "decoder_page_header") {
                    SettingsPageHeader(title = title, summary = summary)
                }
                decoderSections(allDecoders, videoCount) { _, info ->
                    DecoderRow(info = info, onSelect = { sheetDecoder = info })
                }
            }
        } else {
            val childPadding = rememberChildPadding()
            val dynamicCinema = LocalDynamicCinemaTokens.current
            val selectedDecoder = allDecoders.getOrNull(selectedIndex)
            Column {
                SettingsPageHeader(
                    title = title,
                    summary = summary,
                    modifier = Modifier.padding(start = childPadding.start, end = childPadding.end),
                )
                Row(
                    modifier = Modifier.padding(start = childPadding.start, end = childPadding.end),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(3f)
                            .fillMaxHeight()
                            // 从「返回」按下键回到列表时，回到当前行
                            .ifElse(
                                Configs.uiFocusOptimize,
                                Modifier.saveFocusRestorer { selectedRowFocusRequester },
                            ),
                        state = listState,
                        contentPadding = PaddingValues(top = 8.dp, bottom = childPadding.bottom),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        decoderSections(allDecoders, videoCount) { index, info ->
                            DecoderRow(
                                info = info,
                                selected = index == selectedIndex,
                                onSelect = { selectedIndex = index },
                                onFocused = { selectedIndex = index },
                                modifier = Modifier.ifElse(
                                    index == selectedIndex,
                                    Modifier.focusRequester(selectedRowFocusRequester),
                                ),
                            )
                        }
                    }
                    if (selectedDecoder != null) {
                        DecoderDetailPane(
                            info = selectedDecoder,
                            modifier = Modifier
                                .weight(5f)
                                .fillMaxHeight()
                                .padding(top = 8.dp, bottom = childPadding.bottom)
                                .background(dynamicCinema.pageCard, dynamicCinema.shapes.panel)
                                .padding(24.dp),
                        )
                    }
                }
            }
        }

        // 竖屏详情：底部弹层（最高 75% 屏高，内容在弹层里滚动），点遮罩、返回关闭
        SimplePopup(
            visibleProvider = { isPortrait && sheetDecoder != null },
            onDismissRequest = { sheetDecoder = null },
        ) {
            val info = sheetDecoder ?: return@SimplePopup
            Drawer(
                position = DrawerPosition.Bottom,
                onDismissRequest = { sheetDecoder = null },
            ) {
                DecoderDetailSheet(info)
            }
        }
    }
}

/** 视频、音频两组（[decoders] 视频在前），没有行的组不出现；[row] 收到的是行在整张列表里的序号 */
private fun LazyListScope.decoderSections(
    decoders: List<CodecInfoData>,
    videoCount: Int,
    row: @Composable (index: Int, info: CodecInfoData) -> Unit,
) {
    decoderSection(R.string.codec_section_video, decoders.subList(0, videoCount), 0, row)
    decoderSection(R.string.codec_section_audio, decoders.subList(videoCount, decoders.size), videoCount, row)
}

/** 一组：小标题 + 分段行（组首上外角、组尾下外角，行距 2dp） */
private fun LazyListScope.decoderSection(
    @StringRes titleRes: Int,
    group: List<CodecInfoData>,
    offset: Int,
    row: @Composable (index: Int, info: CodecInfoData) -> Unit,
) {
    if (group.isEmpty()) return
    item(contentType = "decoder_section_header") {
        DecoderSectionHeader(stringResource(titleRes), group.size)
    }
    itemsIndexed(group, contentType = { _, _ -> "decoder_row" }) { index, info ->
        CompositionLocalProvider(LocalSettingsItemPosition provides SettingsItemPosition(index, group.size)) {
            row(offset + index, info)
        }
    }
}

/** 分组小标题：电视同设置页小标题；竖屏后面再接「N 个」 */
@Composable
private fun DecoderSectionHeader(title: String, count: Int) {
    if (!isPortraitLayout()) {
        SettingsSectionHeader(title)
        return
    }
    // 边距、字号与 SettingsSectionHeader 竖屏一致
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            modifier = Modifier.alignByBaseline(),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = stringResource(R.string.codec_section_count, count),
            modifier = Modifier.alignByBaseline(),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 解码器行：格式名 / 解码器名（等宽、单行）/ 硬解或软解标签。
 * 电视：静止 card 72%，聚焦反色，[selected] 且焦点不在本行时已选色（硬解标签前景背景对调）；
 * 竖屏：不透明 card，前置 40dp 圆形图标，点按打开详情。
 */
@Composable
private fun DecoderRow(
    info: CodecInfoData,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onFocused: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    val isPortrait = isPortraitLayout()
    var focused by remember { mutableStateOf(false) }
    // 图标圆只在竖屏画；lambda 无条件创建，按形态传入或传 null
    val leadingIcon: @Composable () -> Unit = { DecoderMediaIcon(info.media) }

    ListItem(
        selected = selected,
        modifier = modifier
            .onFocusChanged {
                focused = it.hasFocus
                if (it.hasFocus) onFocused()
            }
            .handleKeyEvents(onSelect = onSelect),
        headlineContent = { Text(codecFormatName(info.mimeType)) },
        supportingContent = {
            Text(
                text = info.name,
                style = if (isPortrait) {
                    MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)
                } else {
                    MaterialTheme.typography.bodySmall
                },
                fontFamily = FontFamily.Monospace,
                color = if (isPortrait) MaterialTheme.colorScheme.onSurfaceVariant
                else LocalContentColor.current.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = if (isPortrait) leadingIcon else null,
        trailingContent = { DecoderModeTag(info.mode, inverted = selected && !focused) },
        color = if (isPortrait) portraitContainerColor() else dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        selectedContainerColor = dynamicCinema.state.selected,
        selectedContentColor = dynamicCinema.state.onSelected,
        shape = settingsItemShape(LocalSettingsItemPosition.current) ?: dynamicCinema.shapes.item,
    )
}

/** 竖屏行前置图标：40dp 圆（onSurface 8%），视频 videocam、音频 music_note */
@Composable
private fun DecoderMediaIcon(media: CodecMedia) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = when (media) {
                CodecMedia.Video -> Filled.Videocam
                CodecMedia.Audio -> Filled.MusicNote
            },
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 硬解：已选色（[inverted] 时前景背景对调）；软解：标签默认的中性底，跟随内容色 */
@Composable
private fun DecoderModeTag(mode: CodecMode, inverted: Boolean = false) {
    val state = LocalDynamicCinemaTokens.current.state
    when (mode) {
        CodecMode.Hardware -> Tag(
            text = stringResource(R.string.codec_detail_hs_hardware),
            size = TagSize.Large,
            colors = if (inverted) TagColors(state.onSelected, state.selected)
            else TagColors(state.selected, state.onSelected),
        )

        CodecMode.Software -> Tag(
            text = stringResource(R.string.codec_detail_hs_software),
            size = TagSize.Large,
        )
    }
}

/** 详情标题行：格式名 + 硬解 / 软解标签 */
@Composable
private fun DecoderDetailTitle(info: CodecInfoData, style: TextStyle, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = codecFormatName(info.mimeType),
            modifier = Modifier.weight(1f, fill = false),
            style = style,
        )
        DecoderModeTag(info.mode)
    }
}

/**
 * 电视详情卡片的内容：标题行、解码器名 · mime；视频左边键值（200dp）、右边分辨率表，音频只有键值。
 * 卡片不接收焦点、不滚动，内容须一屏放下：解码器名最多两行，颜色格式最多三行。
 */
@Composable
private fun DecoderDetailPane(info: CodecInfoData, modifier: Modifier = Modifier) {
    val typography = MaterialTheme.typography
    val fields = decoderFields(info)
    Column(modifier = modifier) {
        DecoderDetailTitle(info, typography.titleLarge.copy(fontWeight = FontWeight.SemiBold))
        Text(
            text = "${info.name} · ${info.mimeType}",
            modifier = Modifier.padding(top = 4.dp),
            style = typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 20.sp),
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (info.media == CodecMedia.Video) {
            Row(
                modifier = Modifier.padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                DecoderFieldColumn(fields, Modifier.width(200.dp))
                ResolutionTable(info, rowHeight = 32.dp, modifier = Modifier.weight(1f))
            }
        } else {
            DecoderFieldColumn(fields, Modifier.padding(top = 16.dp))
            Text(
                text = stringResource(R.string.codec_detail_audio_no_resolution),
                modifier = Modifier.padding(top = 24.dp),
                style = typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 电视键值列：名称在上（12sp 次要色）、取值在下（16sp；颜色格式 12sp），项距 8 */
@Composable
private fun DecoderFieldColumn(fields: List<DecoderField>, modifier: Modifier = Modifier) {
    val typography = MaterialTheme.typography
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fields.forEach { field ->
            Column {
                Text(
                    text = field.label,
                    style = typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = field.value,
                    style = (if (field.small) typography.bodySmall else typography.bodyLarge)
                        .copy(fontFeatureSettings = "tnum"),
                    maxLines = if (field.small) 3 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 竖屏底部弹层的内容：标题行、解码器名、mime、键值分段行；视频再加分辨率表与说明。整块在弹层里滚动。 */
@Composable
private fun DecoderDetailSheet(info: CodecInfoData) {
    val typography = MaterialTheme.typography
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val containerColor = portraitContainerColor()
    val monoStyle = typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace)
    val fields = decoderFields(info)

    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        DecoderDetailTitle(info, typography.titleLarge, Modifier.padding(horizontal = 8.dp))
        Text(
            text = info.name,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 2.dp),
            style = monoStyle,
            color = mutedColor,
        )
        Text(
            text = info.mimeType,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 2.dp),
            style = monoStyle,
            color = mutedColor,
        )
        // 键值行：左右排列，名称列 92dp，分段 16 / 4
        Column(
            modifier = Modifier.padding(top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedGap),
        ) {
            fields.forEachIndexed { index, field ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            containerColor,
                            settingsItemShape(SettingsItemPosition(index, fields.size)) ?: RectangleShape,
                        )
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        text = field.label,
                        modifier = Modifier.width(92.dp),
                        style = typography.bodyMedium,
                        color = mutedColor,
                    )
                    Text(
                        text = field.value,
                        modifier = Modifier.weight(1f),
                        style = typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
        if (info.media == CodecMedia.Video) {
            SettingsSectionHeader(stringResource(R.string.codec_detail_video_resolution_section))
            ResolutionTable(
                info = info,
                rowHeight = 36.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(containerColor, settingsItemShape(SettingsItemPosition(0, 1)) ?: RectangleShape)
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            )
            Text(
                text = stringResource(R.string.codec_detail_video_resolution_note),
                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 10.dp),
                style = typography.bodySmall.copy(lineHeight = 18.sp),
                color = mutedColor,
            )
        }
    }
}

/**
 * 分辨率表：分辨率 | 标称最高帧率 | 实测可达帧率，行间 outlineVariant 分隔线。
 * 分辨率不支持写「不支持」；支持但系统没有实测数据（getAchievableFrameRatesFor 为 null）写「无数据」。
 */
@Composable
private fun ResolutionTable(info: CodecInfoData, rowHeight: Dp, modifier: Modifier = Modifier) {
    val unsupported = stringResource(R.string.codec_detail_video_frame_unsupported)
    val noData = stringResource(R.string.codec_detail_video_frame_no_data)
    Column(modifier = modifier) {
        Row(modifier = Modifier.padding(bottom = 8.dp)) {
            ResolutionTableCell(stringResource(R.string.codec_detail_video_resolution_title), ResolutionColumnWeight, header = true)
            ResolutionTableCell(stringResource(R.string.codec_detail_video_frame_supported_title), 1f, header = true)
            ResolutionTableCell(stringResource(R.string.codec_detail_video_frame_achievable_title), 1f, header = true)
        }
        info.supportedFrameRates.forEach { supported ->
            // 标称与实测按同一组分辨率取得，按分辨率对上；分辨率不支持时实测也取不到，不再单独判断
            val achievable = info.achievableFrameRates.firstOrNull { it.resolution == supported.resolution }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.height(rowHeight), verticalAlignment = Alignment.CenterVertically) {
                ResolutionTableCell(resolutionLabel(supported.resolution.second), ResolutionColumnWeight)
                if (supported.unsupported) {
                    ResolutionTableCell(unsupported, 1f, muted = true)
                    ResolutionTableCell(unsupported, 1f, muted = true)
                } else {
                    ResolutionTableCell(formatFps(supported.frameRate.upper), 1f)
                    if (achievable == null || achievable.unsupported) {
                        ResolutionTableCell(noData, 1f, muted = true)
                    } else {
                        ResolutionTableCell(formatFps(achievable.frameRate.upper), 1f)
                    }
                }
            }
        }
    }
}

/** 分辨率列比两列帧率窄一些 */
private const val ResolutionColumnWeight = 0.8f

/** 表头 12sp 500 次要色；取值 14sp 等宽数字，「不支持」「无数据」次要色 */
@Composable
private fun RowScope.ResolutionTableCell(
    text: String,
    columnWeight: Float,
    header: Boolean = false,
    muted: Boolean = false,
) {
    val typography = MaterialTheme.typography
    Text(
        text = text,
        modifier = Modifier
            .weight(columnWeight)
            .padding(end = 8.dp),
        style = if (header) typography.bodySmall else typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        fontWeight = if (header) FontWeight.Medium else null,
        color = if (header || muted) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
        maxLines = if (header) Int.MAX_VALUE else 1,
    )
}

/** 详情里的一项；[small] 为 true 时电视上用小一号的字（颜色格式） */
private class DecoderField(val label: String, val value: String, val small: Boolean = false)

/** 详情字段：解码方式、最多同时解码；视频加最高码率、帧率范围、颜色格式，音频加码率范围 */
@Composable
private fun decoderFields(info: CodecInfoData): List<DecoderField> {
    val unknown = stringResource(R.string.codec_detail_unknown)
    val fields = mutableListOf(
        DecoderField(
            stringResource(R.string.codec_detail_hs_title),
            stringResource(
                when (info.mode) {
                    CodecMode.Hardware -> R.string.codec_detail_hs_hardware_value
                    CodecMode.Software -> R.string.codec_detail_hs_software_value
                }
            ),
        ),
        DecoderField(
            stringResource(R.string.codec_detail_max_supported_instances_title),
            info.maxSupportedInstances?.let { stringResource(R.string.codec_detail_max_supported_instances_value, it) }
                ?: unknown,
        ),
    )
    if (info.media == CodecMedia.Video) {
        val separator = stringResource(R.string.codec_detail_list_separator)
        fields += DecoderField(
            stringResource(R.string.codec_detail_video_max_bitrate_title),
            info.videoBitrateRange?.let { formatBitrate(it.last) } ?: unknown,
        )
        fields += DecoderField(
            stringResource(R.string.codec_detail_video_frame_range_title),
            info.videoFrame?.let { "${it.first} – ${it.last} fps" } ?: unknown,
        )
        fields += DecoderField(
            stringResource(R.string.codec_detail_color_formats_title),
            info.colorFormats.takeIf { it.isNotEmpty() }
                ?.joinToString(separator) { ColorFormatNames[it] ?: it.toString() }
                ?: unknown,
            small = true,
        )
    } else {
        fields += DecoderField(
            stringResource(R.string.codec_detail_audio_bitrate_range_title),
            info.audioBitrateRange?.let { formatBitrateRange(it) } ?: unknown,
        )
    }
    return fields
}

/** 摘要：视频解码器 N 个（硬解 M 个）· 音频解码器 K 个；音频有硬解时也写上 */
@Composable
private fun decoderSummary(decoders: List<CodecInfoData>, videoCount: Int): String {
    val videoHardware = decoders.subList(0, videoCount).count { it.mode == CodecMode.Hardware }
    val audioCount = decoders.size - videoCount
    val audioHardware = decoders.subList(videoCount, decoders.size).count { it.mode == CodecMode.Hardware }
    return if (audioHardware > 0) {
        stringResource(R.string.codec_summary_audio_hw, videoCount, videoHardware, audioCount, audioHardware)
    } else {
        stringResource(R.string.codec_summary, videoCount, videoHardware, audioCount)
    }
}

/** mime → 格式名；认不出的照原样显示 mime */
@Composable
private fun codecFormatName(mimeType: String): String {
    val key = mimeType.lowercase(Locale.ROOT)
    val nameRes = CodecFormatNameRes[key]
    return if (nameRes != null) stringResource(nameRes) else CodecFormatNames[key] ?: mimeType
}

@Composable
private fun resolutionLabel(height: Int): String = stringResource(
    when (height) {
        360 -> R.string.codec_detail_video_resolution_360p
        480 -> R.string.codec_detail_video_resolution_480p
        720 -> R.string.codec_detail_video_resolution_720p
        1080 -> R.string.codec_detail_video_resolution_1080p
        1440 -> R.string.codec_detail_video_resolution_1440p
        2160 -> R.string.codec_detail_video_resolution_2160p
        4320 -> R.string.codec_detail_video_resolution_4320p
        else -> R.string.codec_detail_unknown
    }
)

/** 需要翻译的格式名（带中文或括号），键为小写 mime */
private val CodecFormatNameRes = mapOf(
    "video/avc" to R.string.codec_format_avc,
    "video/hevc" to R.string.codec_format_hevc,
    "video/dolby-vision" to R.string.codec_format_dolby_vision,
    "audio/ac3" to R.string.codec_format_ac3,
    "audio/eac3" to R.string.codec_format_eac3,
    "audio/eac3-joc" to R.string.codec_format_eac3_joc,
    "audio/true-hd" to R.string.codec_format_truehd,
)

/** 各语言相同的格式名，键为小写 mime */
private val CodecFormatNames = mapOf(
    "video/av01" to "AV1",
    "video/x-vnd.on2.vp9" to "VP9",
    "video/x-vnd.on2.vp8" to "VP8",
    "video/mpeg2" to "MPEG-2",
    "video/mp4v-es" to "MPEG-4",
    "video/3gpp" to "H.263",
    "video/avs" to "AVS",
    "video/avs2" to "AVS2",
    "video/avs3" to "AVS3",
    "audio/mp4a-latm" to "AAC",
    "audio/mpeg" to "MP3",
    "audio/mpeg-l2" to "MP2",
    "audio/ac4" to "AC-4",
    "audio/vnd.dts" to "DTS",
    "audio/vnd.dts.hd" to "DTS-HD",
    "audio/opus" to "Opus",
    "audio/vorbis" to "Vorbis",
    "audio/flac" to "FLAC",
    "audio/alac" to "ALAC",
    "audio/raw" to "PCM",
    "audio/3gpp" to "AMR-NB",
    "audio/amr-wb" to "AMR-WB",
    "audio/g711-alaw" to "G.711 A-law",
    "audio/g711-mlaw" to "G.711 μ-law",
)

/** MediaCodecInfo.CodecCapabilities 里常见的颜色格式；认不出的显示数字 */
private val ColorFormatNames = mapOf(
    19 to "YUV420Planar",
    20 to "YUV420PackedPlanar",
    21 to "YUV420SemiPlanar",
    39 to "YUV420PackedSemiPlanar",
    54 to "YUVP010",
    2130708361 to "Surface",
    2135033992 to "YUV420Flexible",
)

/** 帧率：保留一位小数，去掉多余的 .0 */
private fun formatFps(fps: Double): String = "${fps.trimmed(1)} fps"

private fun bitrateUnit(bps: Int): Pair<Double, String> = when {
    bps >= 1_000_000 -> 1_000_000.0 to "Mbps"
    bps >= 1_000 -> 1_000.0 to "kbps"
    else -> 1.0 to "bps"
}

/** 码率：按 Mbps / kbps / bps 换算，保留两位小数（不再整除） */
private fun formatBitrate(bps: Int): String {
    val (unit, name) = bitrateUnit(bps)
    return "${(bps / unit).trimmed(2)} $name"
}

/** 码率范围：两端同一单位时只在末尾写一次单位，如 8 – 960 kbps */
private fun formatBitrateRange(range: IntRange): String {
    if (range.first == range.last) return formatBitrate(range.last)
    val (lowUnit, lowName) = bitrateUnit(range.first)
    val (highUnit, highName) = bitrateUnit(range.last)
    return if (lowName == highName) {
        "${(range.first / lowUnit).trimmed(2)} – ${(range.last / highUnit).trimmed(2)} $highName"
    } else {
        "${formatBitrate(range.first)} – ${formatBitrate(range.last)}"
    }
}

private fun Double.trimmed(decimals: Int): String =
    String.format(Locale.ROOT, "%.${decimals}f", this).trimEnd('0').trimEnd('.')

private val previewCodecInfoData = CodecInfoData(
    name = "c2.android.avc.decoder",
    type = CodecType.Decoder,
    mode = CodecMode.Hardware,
    media = CodecMedia.Video,
    mimeType = "video/avc",
    maxSupportedInstances = 1,
    colorFormats = listOf(21, 19, 20),
    audioBitrateRange = 0..0,
    videoBitrateRange = 0..0,
    videoFrame = 0..0,
    supportedFrameRates = emptyList(),
    achievableFrameRates = emptyList()
)
