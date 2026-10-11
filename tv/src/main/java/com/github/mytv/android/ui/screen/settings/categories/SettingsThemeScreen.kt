package com.github.mytv.android.ui.screen.settings.categories

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.lifecycle.viewModelScope
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import com.github.mytv.core.data.utils.Globals
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.material.SingleChoiceSegmentedButton
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.AppThemeDef
import com.github.mytv.android.ui.screen.components.AppThemeWrapper
import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import com.github.mytv.android.ui.screen.settings.SettingsViewModel
import com.github.mytv.android.ui.screen.settings.components.SettingsEditDialog
import com.github.mytv.android.ui.screen.settings.components.SettingsListItem
import com.github.mytv.android.ui.screen.settings.components.SettingsTextField
import com.github.mytv.android.ui.screen.settings.settingsVM
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource
import com.materialkolor.ktx.themeColors
import java.net.URL
import java.net.HttpURLConnection

@Composable
fun SettingsThemeScreen(
    modifier: Modifier = Modifier,
    settingsViewModel: SettingsViewModel = settingsVM,
    onBackPressed: () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = context.resources

    val allAppThemeDefGroup = remember { mutableStateListOf<AppThemeDefGroup>() }

    LaunchedEffect(Unit) {
        allAppThemeDefGroup.clear()
        withContext(Dispatchers.IO) {
            allAppThemeDefGroup.addAll(
                resources.openRawResource(R.raw.app_themes).bufferedReader().use {
                    Globals.json.decodeFromString<List<AppThemeDefGroup>>(it.readText())
                })
        }
    }

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_theme)}") },
        headerExtra = {
            AppScaffoldHeaderBtn(
                title = stringResource(R.string.ui_theme_reset_to_default),
                imageVector = Filled.ResetSettings,
                onSelect = { settingsViewModel.themeAppCurrent = null },
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        val isPortrait = isPortraitLayout()
        LazyColumn(
            contentPadding = if (isPortrait) PaddingValues(16.dp, 8.dp, 16.dp, 24.dp)
            else PaddingValues(38.dp, 10.dp, 38.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(if (isPortrait) 16.dp else 20.dp),
        ) {
            item{
                AppThemeMode(
                    currentAppThemeMode = Configs.themeMode,
                    onSelected = { Configs.themeMode = it },
                )
            }

            item{
                AppThemeColorProvider(
                    currentAppThemeColorProvider = Configs.themeColorProvider,
                    onSelected = { Configs.themeColorProvider = it },
                )
            }

            item {
                var editing by remember { mutableStateOf(false) }

                SettingsListItem(
                    headlineContent = stringResource(R.string.ui_theme_custom),
                    supportingContent = stringResource(R.string.ui_theme_custom_desc),
                    trailingContent = { settingsViewModel.themeAppCurrent?.name?.let { Text(it) } },
                    onSelect = { editing = true },
                    remoteConfig = true,
                )

                if (editing) {
                    AppThemeCustomDialog(
                        onConfirm = { theme ->
                            editing = false
                            settingsViewModel.themeAppCurrent = theme
                            applyThemeAppColor(context, settingsViewModel)
                        },
                        onDismissRequest = { editing = false },
                    )
                }
            }

            items(allAppThemeDefGroup) { group ->
                AppThemeDefList(
                    title = group.name,
                    description = group.description,
                    appThemeDefList = group.list,
                    currentAppThemeDef = settingsViewModel.themeAppCurrent,
                    onSelected = { 
                        settingsViewModel.themeAppCurrent = it
                        val theme = it.copy(
                            background = it.background.replace(
                                "{timestamp}",
                                System.currentTimeMillis().toString(),
                            ),
                            texture = it.texture?.replace(
                                "{timestamp}",
                                System.currentTimeMillis().toString(),
                            ),
                        )
                        applyThemeAppColor(context, settingsViewModel, theme)
                    },
                )
            }
        }
    }
}

/**
 * 自定义主题：名称、背景、贴图与贴图透明度，与网页面板「主题」页相同；背景/贴图支持 base64、网络链接、本地文件。
 */
@Composable
private fun AppThemeCustomDialog(
    onConfirm: (AppThemeDef) -> Unit = {},
    onDismissRequest: () -> Unit = {},
) {
    // 编辑原始配置（不做 {timestamp} 替换），保存后原样写回
    val initial = remember { Configs.themeAppCurrent }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var background by remember { mutableStateOf(initial?.background ?: "") }
    var texture by remember { mutableStateOf(initial?.texture ?: "") }
    var textureAlpha by remember { mutableStateOf(initial?.textureAlpha?.toString() ?: "") }

    val required = stringResource(R.string.ui_settings_edit_required)
    val invalidNumber = stringResource(R.string.ui_settings_edit_invalid_number)
    val backgroundError = if (background.isBlank()) required else null
    val alphaValue = textureAlpha.trim().toFloatOrNull()
    val alphaError = if (textureAlpha.isNotBlank() && (alphaValue == null || alphaValue !in 0f..1f)) invalidNumber else null
    val canConfirm = backgroundError == null && alphaError == null

    SettingsEditDialog(
        title = stringResource(R.string.ui_theme_custom),
        onDismissRequest = onDismissRequest,
        confirmEnabled = canConfirm,
        onConfirm = {
            if (canConfirm) {
                onConfirm(
                    AppThemeDef(
                        name = name.trim(),
                        background = background.trim(),
                        texture = texture.trim().ifBlank { null },
                        textureAlpha = if (textureAlpha.isBlank()) null else alphaValue,
                    )
                )
            }
        },
    ) {
        SettingsTextField(
            modifier = Modifier.focusOnLaunched(),
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.ui_theme_custom_name),
        )
        SettingsTextField(
            value = background,
            onValueChange = { background = it },
            label = stringResource(R.string.ui_theme_custom_background),
            placeholder = "http://image.dev/bg.png",
            supportingText = stringResource(R.string.ui_theme_custom_format_hint),
        )
        SettingsTextField(
            value = texture,
            onValueChange = { texture = it },
            label = stringResource(R.string.ui_theme_custom_texture),
        )
        SettingsTextField(
            value = textureAlpha,
            onValueChange = { textureAlpha = it },
            label = stringResource(R.string.ui_theme_custom_texture_alpha),
            placeholder = "0.5",
            supportingText = alphaError ?: "0 ~ 1",
            isError = alphaError != null,
            keyboardType = KeyboardType.Decimal,
        )
    }
}

fun applyThemeAppColor(
    context: Context,
    settingsViewModel: SettingsViewModel,
    appThemeDef: AppThemeDef? = settingsViewModel.themeAppCurrent,
) {
    if (appThemeDef == null) return
    settingsViewModel.viewModelScope.launch(Dispatchers.Default) {
        val model = appThemeDef.background ?: return@launch
        val bitmap = loadBitmapFromModel(model, context) ?: return@launch
        try {
            // 按需异步生成调色板
            val suitableColors = bitmap.asImageBitmap().themeColors(fallback = Color.Blue)
            settingsViewModel.onThemeColorGenerated(suitableColors.first())
        } finally {
            // 释放位图
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}

/**
 * 解析主题背景模型字符串为最终可加载的图片地址。
 * 支持 "bing:<json-api-url>" 前缀：访问 Bing 官方 HPImageArchive 接口，
 * 从返回 JSON 中取出当日图片相对路径并拼接为可直接下载的图片 URL。
 * 其余前缀（http/file/data:image/#/base64）原样返回。
 */
private suspend fun resolveThemeModel(model: String): String =
    withContext(Dispatchers.IO) {
        if (!model.startsWith("bing:", ignoreCase = true)) return@withContext model
        val apiUrl = model.removePrefix("bing:").removePrefix("Bing:")
        runCatching {
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 15000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            val json = conn.inputStream.use { it.bufferedReader().readText() }
            conn.disconnect()
            // 形如 {"images":[{"url":"/th?id=OHR.xxx_1920x1080.jpg&..."}], ...}
            val url = Globals.json.decodeFromString<BingImageResponse>(json).images.firstOrNull()?.url
            if (url != null) "https://cn.bing.com$url" else model
        }.getOrDefault(model)
    }

@kotlinx.serialization.Serializable
private data class BingImageResponse(
    val images: List<BingImage> = emptyList(),
)

@kotlinx.serialization.Serializable
private data class BingImage(
    val url: String = "",
)

private suspend fun loadBitmapFromModel(model: String, context: Context): Bitmap? =
    withContext(Dispatchers.IO) {
        try {
            val resolved = resolveThemeModel(model)
            when {
                resolved.startsWith("http", ignoreCase = true) -> {
                    val conn = (URL(resolved).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 15000
                    }
                    conn.inputStream.use { BitmapFactory.decodeStream(it) }
                }
                resolved.startsWith("file:", ignoreCase = true) -> {
                    val path = Uri.parse(resolved).path
                    if (path != null) BitmapFactory.decodeFile(path) else null
                }
                resolved.startsWith("data:image", ignoreCase = true) -> {
                    // 形如 data:image/png;base64,xxxxx
                    val base64 = resolved.substringAfter(",")
                    val bytes = Base64.decode(base64, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
                resolved.startsWith("#") -> {
                    // 纯色 -> 生成小尺寸位图
                    val colorInt = android.graphics.Color.parseColor(resolved)
                    Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
                        Canvas(this).drawColor(colorInt)
                    }
                }
                else -> {
                    val imageBytes = Base64.decode(resolved, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

@Composable
private fun AppThemeSettingsGroup(
    modifier: Modifier = Modifier,
    title: String,
    description: String,
    content: @Composable () -> Unit
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    // 分组容器：电视 card 72%，竖屏 card 不透明；说明文字用次要色
    Surface(
        modifier = modifier,
        color = if (isPortraitLayout()) dynamicCinema.state.card else dynamicCinema.pageCard,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = dynamicCinema.shapes.hero,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (isPortraitLayout()) {
                // 竖屏宽度不够标题与说明并排（说明会被挤成一窄条），改成上下两行
                Column(
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Row(
                    modifier = Modifier.padding(start = 20.dp, top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(title, style = MaterialTheme.typography.titleLarge)
                    Text(
                        description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}

/**
 * 主题色板：磁贴聚焦 1.04 缩放 + 反色描边（内容是主题预览图，换底色看不见）；
 * 当前主题右上角补一个已选标记（secondaryContainer + ✓）。
 */
@Composable
private fun AppThemeDefItem(
    modifier: Modifier = Modifier,
    appThemeDef: AppThemeDef,
    isSelected: Boolean = false,
    onSelected: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    Surface(
        modifier = modifier.size(2.4f.gridColumns(), 100.dp),
        onSelect = onSelected,
        shape = dynamicCinema.shapes.item,
        focusedBorder = dynamicCinema.focus.borderStroke ?: BorderStroke(2.dp, dynamicCinema.focus.container),
        focusedScale = dynamicCinema.focus.scale,
    ) {
        AppThemeWrapper(appThemeDef) {
            Box(modifier = Modifier.fillMaxSize()) {
                Text(
                    appThemeDef.name,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp),
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(24.dp)
                            .background(dynamicCinema.state.selected, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = dynamicCinema.state.onSelected,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppThemeMode(
    modifier: Modifier = Modifier,
    currentAppThemeMode: Int = 0,
    onSelected: (Int) -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    data class ThemeMode(val value: Int, val label: String)
    val themeModes = listOf(
        ThemeMode(0, stringResource(R.string.app_theme_light)),
        ThemeMode(1, stringResource(R.string.app_theme_dark)),
        ThemeMode(2, stringResource(R.string.app_theme_system)),
    )
    AppThemeSettingsGroup(
        title = stringResource(R.string.app_theme_mode),
        description = stringResource(R.string.app_theme_mode_desc),
    ) {
        BoxWithConstraints(
            modifier = Modifier.padding(childPadding.copy(top = 10.dp).paddingValues),
        ) {
            SingleChoiceSegmentedButton(
                modifier = Modifier.fillMaxWidth(),
                items = themeModes,
                selectedItem = themeModes.first { it.value == currentAppThemeMode },
                onSelectedChange = { onSelected(it.value) },
                label = { Text(it.label) },
            )
            // Row(
            //     horizontalArrangement = Arrangement.spacedBy(spacing),
            // ) {
            //     themeModes.forEach { mode ->
            //         ListItem(
            //             modifier = Modifier.handleKeyEvents(
            //                 onSelect = { onSelected(mode.value) },
            //             ).width(itemWidth),
            //             selected = mode.value == currentAppThemeMode,
            //             headlineContent = { Text(mode.label) },
            //             trailingContent = {
            //                 if (currentAppThemeMode == mode.value) {
            //                     Icon(Filled.CheckCircle, contentDescription = null)
            //                 }
            //             },
            //         )
            //     }
            // }
        }
    }
}

@Composable
private fun AppThemeColorProvider(
    modifier: Modifier = Modifier,
    currentAppThemeColorProvider: Int = 0,
    onSelected: (Int) -> Unit = {},
) {
    val childPadding = rememberChildPadding()
    data class ThemeColorProvider(val value: Int, val label: String)
    val themeColorsProvider = listOf(
        ThemeColorProvider(0, stringResource(R.string.app_theme_color_follow_system)),
        ThemeColorProvider(1, stringResource(R.string.app_theme_color_follow_app_background)),
        ThemeColorProvider(2, stringResource(R.string.app_theme_color_pure)),
    )
    AppThemeSettingsGroup(
        title = stringResource(R.string.app_theme_color),
        description = stringResource(R.string.app_theme_color_desc),
    ) {
        BoxWithConstraints(
            modifier = Modifier.padding(childPadding.copy(top = 10.dp).paddingValues),
        ) {
            
            SingleChoiceSegmentedButton(
                modifier = Modifier.fillMaxWidth(),
                items = themeColorsProvider,
                selectedItem = themeColorsProvider.first { it.value == currentAppThemeColorProvider },
                onSelectedChange = { onSelected(it.value) },
                label = { Text(it.label) },
            )
            // Row(
            //     horizontalArrangement = Arrangement.spacedBy(spacing),
            // ) {
            //     themeColorsProvider.forEach { colorProvider ->
            //         ListItem(
            //             modifier = Modifier.handleKeyEvents(
            //                 onSelect = { onSelected(colorProvider.value) },
            //             ).width(itemWidth),
            //             selected = colorProvider.value == currentAppThemeColorProvider,
            //             headlineContent = { Text(colorProvider.label) },
            //             trailingContent = {
            //                 if (currentAppThemeColorProvider == colorProvider.value) {
            //                     Icon(Filled.CheckCircle, contentDescription = null)
            //                 }
            //             },
            //         )
            //     }
            // }
        }
    }
}

@Composable
private fun AppThemeDefList(
    modifier: Modifier = Modifier,
    title: String,
    description: String,
    appThemeDefList: List<AppThemeDef>,
    currentAppThemeDef: AppThemeDef? = null,
    onSelected: (AppThemeDef) -> Unit = {},
) {
    AppThemeSettingsGroup(
        modifier = modifier,
        title = title,
        description = description,
    ) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(20.dp),
        ) {
            items(appThemeDefList) { def ->
                AppThemeDefItem(
                    appThemeDef = def,
                    isSelected = def == currentAppThemeDef,
                    onSelected = { onSelected(def) },
                )
            }
        }
    }
}

@Serializable
private data class AppThemeDefGroup(
    val name: String,
    val description: String,
    val list: List<AppThemeDef>,
)

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsThemePreview() {
    MyTvTheme {
        SettingsThemeScreen()
    }
}
