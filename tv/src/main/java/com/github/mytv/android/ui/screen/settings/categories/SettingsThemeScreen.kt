package com.github.mytv.android.ui.screen.settings.categories

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.android.ui.material.Surface
import androidx.compose.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import coil3.SingletonImageLoader
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import kotlinx.coroutines.withContext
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
import com.github.mytv.android.ui.screen.components.resolveThemeImageModel
import com.github.mytv.android.ui.screen.components.themeImageRequest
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
                        applyThemeAppColor(context, settingsViewModel)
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
    paletteDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val appContext = context.applicationContext
    settingsViewModel.requestThemeColor(appThemeDef?.background) {
        withContext(paletteDispatcher) {
            val model = appThemeDef?.background ?: return@withContext null
            val bitmap = loadBitmapFromModel(model, appContext) ?: return@withContext null
            currentCoroutineContext().ensureActive()
            // Coil owns cached bitmaps. Never recycle or mutate an image shared with the display.
            bitmap.asImageBitmap().themeColors(fallback = Color.Blue).firstOrNull()
        }
    }
}

/** Palette input is bounded independently of fullscreen display requests. */
internal suspend fun loadBitmapFromModel(
    model: String,
    context: Context,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
): Bitmap? = withContext(dispatcher) {
    try {
        val resolved = resolveThemeImageModel(model, dispatcher)
        if (resolved.startsWith("#")) {
            val color = android.graphics.Color.parseColor(resolved)
            return@withContext Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
                Canvas(this).drawColor(color)
            }
        }
        val request = themeImageRequest(context, resolved, dispatcher)
            .size(128, 128)
            .scale(Scale.FIT)
            .maxBitmapSize(Size(128, 128))
            .allowHardware(false)
            // A palette must not reuse a full-resolution display bitmap from the memory cache.
            .memoryCacheKey("theme-palette:$resolved")
            .build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
        currentCoroutineContext().ensureActive()
        result?.image?.toBitmap()
    } catch (cancelled: CancellationException) {
        throw cancelled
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
        Box(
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
        Box(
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
