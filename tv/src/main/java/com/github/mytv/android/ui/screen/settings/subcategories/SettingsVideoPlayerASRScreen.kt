package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.github.mytv.android.ui.screen.settings.components.rememberInstalledAsrModels
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Slider
import com.github.mytv.android.ui.material.Surface
import com.github.mytv.android.ui.material.Switch
import com.github.mytv.android.ui.screen.settings.components.SettingsCategoryScreen
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextListItem
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRModelManager
import com.github.mytv.android.ui.screensold.videoplayer.player.ASRModels
import com.github.mytv.android.ui.screensold.videoplayer.player.SherpaNativeLoader
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.util.utils.humanizeBytes
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsVideoPlayerASRScreen(
    modifier: Modifier = Modifier,
    asrEnabledProvider: () -> Boolean = { false },
    onASREnabledChanged: (Boolean) -> Unit = {},
    selectedModelProvider: () -> String = { "" },
    onSelectedModelChanged: (String) -> Unit = {},
    onDownloadModel: (String) -> Unit = {},
    onDeleteModel: suspend (String) -> Unit = {},
    asrModeProvider: () -> Configs.ASRMode = { Configs.ASRMode.RENDERER_ONLY },
    onASRModeChanged: (Configs.ASRMode) -> Unit = {},
    leadTimeMsProvider: () -> Int = { 3000 },
    onLeadTimeMsChanged: (Int) -> Unit = {},
    autoStreamingFallbackProvider: () -> Boolean = { true },
    onAutoStreamingFallbackChanged: (Boolean) -> Unit = {},
    silenceThresholdMsProvider: () -> Int = { 650 },
    onSilenceThresholdMsChanged: (Int) -> Unit = {},
    vadTypeProvider: () -> String = { "silero" },
    onVadTypeChanged: (String) -> Unit = {},
    geminiApiKeyProvider: () -> String = { "" },
    onGeminiApiKeyChanged: (String) -> Unit = {},
    geminiEndpointProvider: () -> String = { "" },
    onGeminiEndpointChanged: (String) -> Unit = {},
    aliyunApiKeyProvider: () -> String = { "" },
    onAliyunApiKeyChanged: (String) -> Unit = {},
    aliyunEndpointProvider: () -> String = { "" },
    onAliyunEndpointChanged: (String) -> Unit = {},
    sonioxApiKeyProvider: () -> String = { "" },
    onSonioxApiKeyChanged: (String) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val asrEnabled = asrEnabledProvider()
    val selectedModelId = selectedModelProvider()
    val asrMode = asrModeProvider()
    val leadTimeMs = leadTimeMsProvider().coerceIn(0, 10_000)
    val autoStreamingFallback = autoStreamingFallbackProvider()
    val silenceThresholdMs = silenceThresholdMsProvider().coerceIn(100, 2_000)
    val vadType = vadTypeProvider()
    var showVadTypeDialog by remember { mutableStateOf(false) }

    var downloadState by remember { mutableStateOf<ASRModelManager.DownloadState>(ASRModelManager.DownloadState.Idle) }
    var engineState by remember { mutableStateOf<SherpaNativeLoader.State>(SherpaNativeLoader.State.Idle) }
    // Incremented each time a download finishes or a model is deleted, so the model list recomputes isDownloaded.
    var modelListRevision by remember { mutableStateOf(0) }
    val installedModels by rememberInstalledAsrModels(modelListRevision)
    val coroutineScope = rememberCoroutineScope()
    var pendingDeleteModelId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        ASRModelManager.downloadState.collect { state ->
            downloadState = state
            if (state is ASRModelManager.DownloadState.Done || state is ASRModelManager.DownloadState.Error) {
                modelListRevision++
            }
        }
    }
    LaunchedEffect(Unit) {
        SherpaNativeLoader.state.collect { engineState = it }
    }

    // Delete confirmation dialog
    pendingDeleteModelId?.let { modelId ->
        val model = ASRModels.findById(modelId)
        val dismissFocusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { dismissFocusRequester.requestFocus() }

        AlertDialog(
            onDismissRequest = { pendingDeleteModelId = null },
            title = {
                Text(
                    text = "删除模型",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            text = {
                Text(
                    text = "确定删除「${model?.name ?: modelId}」？",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            },
            confirmButton = {
                Surface(
                    onSelect = {
                        pendingDeleteModelId = null
                        coroutineScope.launch {
                            onDeleteModel(modelId)
                            modelListRevision++
                        }
                    },
                ) {
                    Text("删除", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
            dismissButton = {
                Surface(
                    modifier = Modifier.focusRequester(dismissFocusRequester),
                    onSelect = {
                        pendingDeleteModelId = null
                    },
                ) {
                    Text("取消", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
        )
    }

    if (showVadTypeDialog) {
        AlertDialog(
            onDismissRequest = { showVadTypeDialog = false },
            title = { Text("VAD 类型", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Surface(onSelect = {
                        onVadTypeChanged("silero"); showVadTypeDialog = false
                    }) {
                        Text(
                            "Silero(默认${if (vadType.equals("silero", ignoreCase = true)) " · 当前" else ""})",
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                        )
                    }
                    Surface(onSelect = {
                        onVadTypeChanged("ten"); showVadTypeDialog = false
                    }) {
                        Text(
                            "TenVad${if (vadType.equals("ten", ignoreCase = true)) " · 当前" else ""}",
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Surface(onSelect = { showVadTypeDialog = false }) {
                    Text("关闭", textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            },
        )
    }

    SettingsCategoryScreen(
        modifier = modifier,
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.settings_category_enhance)} / " +
                    "${stringResource(R.string.ui_player_view_asr_settings)}"
            )
        },
        onBackPressed = onBackPressed,
    ) { firstItemFocusRequester ->
        item {
            SettingsListItem(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(firstItemFocusRequester),
                headlineContent = stringResource(R.string.ui_player_view_asr_enabled),
                supportingContent = stringResource(R.string.ui_player_view_asr_enabled_desc),
                trailingContent = {
                    Switch(asrEnabled, null)
                },
                onSelect = {
                    onASREnabledChanged(!asrEnabled)
                },
                index = 1,
                beta = true,
            )
        }

        item {
            val isLeading = asrMode == Configs.ASRMode.SOURCE_TAP_PREFERRED
            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = stringResource(R.string.ui_player_view_asr_leading_subtitles),
                supportingContent = stringResource(R.string.ui_player_view_asr_leading_subtitles_desc),
                trailingContent = {
                    Switch(isLeading, null)
                },
                onSelect = {
                    onASRModeChanged(
                        if (isLeading) Configs.ASRMode.RENDERER_ONLY
                        else Configs.ASRMode.SOURCE_TAP_PREFERRED
                    )
                },
                beta = true,
            )
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.ui_player_view_asr_lead_time),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.ui_player_view_asr_lead_time_value,
                        leadTimeMs,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.ui_player_view_asr_lead_time_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    first = 0f,
                    current = leadTimeMs.toFloat(),
                    last = 10_000f,
                    modifier = Modifier.fillMaxWidth(),
                    onProcessUpdate = { value ->
                        val rounded = (value / 100f).roundToInt() * 100
                        onLeadTimeMsChanged(rounded.coerceIn(0, 10_000))
                    },
                )
            }
        }

        item {
            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = stringResource(R.string.ui_player_view_asr_auto_streaming_fallback),
                supportingContent = stringResource(R.string.ui_player_view_asr_auto_streaming_fallback_desc),
                trailingContent = {
                    Switch(autoStreamingFallback, null)
                },
                onSelect = {
                    onAutoStreamingFallbackChanged(!autoStreamingFallback)
                },
                beta = true,
            )
        }

        item {
            SettingsListItem(
                modifier = Modifier.fillMaxWidth(),
                headlineContent = "VAD 类型",
                supportingContent = "语音活动检测后端(TenVad 在中英混杂/低信噪比下更准)",
                trailingContent = {
                    Text(
                        text = if (vadType.equals("ten", ignoreCase = true)) "TenVad" else "Silero",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onSelect = { showVadTypeDialog = true },
                beta = true,
            )
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 48.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.ui_player_view_asr_silence_threshold),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.ui_player_view_asr_silence_threshold_value,
                        silenceThresholdMs / 1000f,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.ui_player_view_asr_silence_threshold_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Slider(
                    first = 100f,
                    current = silenceThresholdMs.toFloat(),
                    last = 2_000f,
                    modifier = Modifier.fillMaxWidth(),
                    onProcessUpdate = { value ->
                        val rounded = (value / 50f).roundToInt() * 50
                        onSilenceThresholdMsChanged(rounded.coerceIn(100, 2_000))
                    },
                )
            }
        }

        // 云端引擎凭据已内联到下方模型列表：紧跟在选中的云端模型项之后显示

        // ASR 引擎运行时下载进度
        when (val s = engineState) {
            is SherpaNativeLoader.State.Downloading -> {
                item {
                    Text(
                        text = stringResource(
                            R.string.ui_player_view_asr_engine_downloading_fmt,
                            (s.progress * 100).toInt(),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 48.dp, vertical = 2.dp),
                    )
                    LinearProgressIndicator(
                        progress = { s.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 48.dp, vertical = 2.dp),
                        strokeCap = StrokeCap.Round,
                    )
                }
            }
            SherpaNativeLoader.State.Extracting -> {
                item {
                    Text(
                        text = stringResource(R.string.ui_player_view_asr_engine_extracting),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 48.dp, vertical = 4.dp),
                    )
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 48.dp, vertical = 2.dp),
                        strokeCap = StrokeCap.Round,
                    )
                }
            }
            SherpaNativeLoader.State.Loading -> {
                item {
                    Text(
                        text = stringResource(R.string.ui_player_view_asr_engine_loading),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 48.dp, vertical = 4.dp),
                    )
                }
            }
            is SherpaNativeLoader.State.Error -> {
                item {
                    Text(
                        text = stringResource(
                            R.string.ui_player_view_asr_engine_error_fmt,
                            s.message,
                        ),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 48.dp, vertical = 4.dp),
                    )
                }
            }
            SherpaNativeLoader.State.Idle, SherpaNativeLoader.State.Ready -> { /* no-op */ }
        }

        // 模型列表 — 按分类分组展示
        for ((category, models) in ASRModels.grouped) {
            item(key = "category-${category.name}") {
                Text(
                    text = category.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 48.dp, vertical = 8.dp),
                )
            }
            for (model in models) {
                val isSelected = model.id == selectedModelId
                item(key = model.id, contentType = "asr-model") {
                    val isDownloaded = model.isCloud || installedModels?.contains(model.id) == true
                    val isDownloading = downloadState.let {
                        (it is ASRModelManager.DownloadState.Downloading && it.modelId == model.id) ||
                            (it is ASRModelManager.DownloadState.Extracting && it.modelId == model.id)
                    }

                    SettingsListItem(
                        modifier = Modifier.fillMaxWidth(),
                        headlineContent = model.name,
                        supportingContent = buildString {
                            append(model.language)
                            append(" · ")
                            append(model.size)
                            if (model.description.isNotBlank()) {
                                append(" · ")
                                append(model.description)
                            }
                        },
                        trailingContent = {
                            Text(
                                when {
                                    isSelected -> stringResource(R.string.ui_player_view_asr_status_on)
                                    isDownloaded -> stringResource(R.string.ui_player_view_asr_select)
                                    isDownloading -> asrDownloadingLabel(downloadState)
                                    else -> stringResource(R.string.ui_player_view_asr_model_not_downloaded)
                                }
                            )
                        },
                        onSelect = {
                            when {
                                // 再按一次取消选中：空模型时播放链路会跳过 ASR 会话
                                isSelected -> onSelectedModelChanged("")
                                isDownloaded -> onSelectedModelChanged(model.id)
                                installedModels != null && !isDownloading -> onDownloadModel(model.id)
                            }
                        },
                        onLongSelect = {
                            if (isDownloaded && !model.isCloud) pendingDeleteModelId = model.id
                        },
                    )
                }
                // 下载进度紧跟在对应模型行下面：用户在哪儿按的，进度与报错就出在哪儿
                val downloading = downloadState as? ASRModelManager.DownloadState.Downloading
                val extracting = downloadState as? ASRModelManager.DownloadState.Extracting
                val error = downloadState as? ASRModelManager.DownloadState.Error
                val showProgress = downloading?.modelId == model.id || extracting?.modelId == model.id
                if (showProgress || error?.modelId == model.id) {
                    item(key = "${model.id}-progress") {
                        if (error?.modelId == model.id) {
                            Text(
                                text = stringResource(R.string.ui_player_view_asr_download_error, error.message),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 48.dp, vertical = 4.dp),
                            )
                        } else {
                            Text(
                                text = asrDownloadingLabel(downloadState),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 48.dp, vertical = 2.dp),
                            )
                            val barModifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 48.dp, vertical = 2.dp)
                            if (downloading != null) {
                                LinearProgressIndicator(
                                    progress = { downloading.progress },
                                    modifier = barModifier,
                                    strokeCap = StrokeCap.Round,
                                )
                            } else {
                                // 解压没有字节进度，用不定态条
                                LinearProgressIndicator(
                                    modifier = barModifier,
                                    strokeCap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                }
                // 云端模型凭据紧跟在模型项下面填写（应用内或网页面板均可配置）
                if (model.isCloud && isSelected) {
                    when (model.modelType) {
                        ASRModels.TYPE_GEMINI_LIVE -> {
                            item(key = "${model.id}-gemini-key") {
                                SettingsTextListItem(
                                    modifier = Modifier.fillMaxWidth(),
                                    headlineContent = stringResource(R.string.ui_player_view_asr_gemini_api_key),
                                    supportingContent = stringResource(R.string.ui_player_view_asr_gemini_api_key_desc),
                                    trailingText = if (geminiApiKeyProvider().isNotBlank())
                                        stringResource(R.string.ui_player_view_asr_translation_configured)
                                    else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                                    value = geminiApiKeyProvider(),
                                    onValueChange = onGeminiApiKeyChanged,
                                )
                            }
                            item(key = "${model.id}-gemini-endpoint") {
                                SettingsTextListItem(
                                    modifier = Modifier.fillMaxWidth(),
                                    headlineContent = stringResource(R.string.ui_player_view_asr_gemini_endpoint),
                                    supportingContent = stringResource(R.string.ui_player_view_asr_gemini_endpoint_desc),
                                    trailingText = if (geminiEndpointProvider().isNotBlank())
                                        stringResource(R.string.ui_player_view_asr_translation_configured)
                                    else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                                    value = geminiEndpointProvider(),
                                    onValueChange = onGeminiEndpointChanged,
                                )
                            }
                        }
                        ASRModels.TYPE_ALIYUN_LIVETRANSLATE -> {
                            item(key = "${model.id}-aliyun-key") {
                                SettingsTextListItem(
                                    modifier = Modifier.fillMaxWidth(),
                                    headlineContent = stringResource(R.string.ui_player_view_asr_aliyun_api_key),
                                    supportingContent = stringResource(R.string.ui_player_view_asr_aliyun_api_key_desc),
                                    trailingText = if (aliyunApiKeyProvider().isNotBlank())
                                        stringResource(R.string.ui_player_view_asr_translation_configured)
                                    else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                                    value = aliyunApiKeyProvider(),
                                    onValueChange = onAliyunApiKeyChanged,
                                )
                            }
                            item(key = "${model.id}-aliyun-endpoint") {
                                SettingsTextListItem(
                                    modifier = Modifier.fillMaxWidth(),
                                    headlineContent = stringResource(R.string.ui_player_view_asr_aliyun_endpoint),
                                    supportingContent = stringResource(R.string.ui_player_view_asr_aliyun_endpoint_desc),
                                    trailingText = if (aliyunEndpointProvider().isNotBlank())
                                        stringResource(R.string.ui_player_view_asr_translation_configured)
                                    else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                                    value = aliyunEndpointProvider(),
                                    onValueChange = onAliyunEndpointChanged,
                                )
                            }
                        }
                        ASRModels.TYPE_SONIOX_LIVE -> {
                            item(key = "${model.id}-soniox-key") {
                                SettingsTextListItem(
                                    modifier = Modifier.fillMaxWidth(),
                                    headlineContent = stringResource(R.string.ui_player_view_asr_soniox_api_key),
                                    supportingContent = stringResource(R.string.ui_player_view_asr_soniox_api_key_desc),
                                    trailingText = if (sonioxApiKeyProvider().isNotBlank())
                                        stringResource(R.string.ui_player_view_asr_translation_configured)
                                    else stringResource(R.string.ui_player_view_asr_translation_not_configured),
                                    value = sonioxApiKeyProvider(),
                                    onValueChange = onSonioxApiKeyChanged,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 下载中模型行的尾注与进度标题：已知总量显示百分比；镜像走 chunked 不发 Content-Length 时
 * （[ASRModelManager.DownloadState.Downloading.totalBytes] 为 -1、进度恒 0）退成已下载体积，
 * 否则进度条会一直停在 0% 看不出动静。
 */
@Composable
private fun asrDownloadingLabel(state: ASRModelManager.DownloadState): String = when (state) {
    is ASRModelManager.DownloadState.Downloading -> stringResource(
        R.string.ui_player_view_asr_downloading_fmt,
        if (state.totalBytes > 0) "${(state.progress * 100).toInt()}%"
        else state.downloadedBytes.humanizeBytes(),
    )
    is ASRModelManager.DownloadState.Extracting -> stringResource(R.string.ui_player_view_asr_extracting)
    else -> stringResource(R.string.ui_player_view_asr_downloading)
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerASRScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerASRScreen()
    }
}
