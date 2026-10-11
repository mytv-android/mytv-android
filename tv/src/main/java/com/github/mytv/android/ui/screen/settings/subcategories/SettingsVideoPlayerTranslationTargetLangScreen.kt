package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.visible
import com.github.mytv.android.R
import com.github.mytv.core.designsystem.Icon.Filled
import androidx.compose.ui.res.stringResource

private data class TranslationLangOption(
    val code: String,
    val label: String,
)

private val translationLangOptions = listOf(
    TranslationLangOption("en", "English"),
    TranslationLangOption("zh", "中文"),
    TranslationLangOption("ja", "日本語"),
    TranslationLangOption("ko", "한국어"),
    TranslationLangOption("fr", "Français"),
    TranslationLangOption("de", "Deutsch"),
    TranslationLangOption("es", "Español"),
    TranslationLangOption("ru", "Русский"),
    TranslationLangOption("pt", "Português"),
    TranslationLangOption("it", "Italiano"),
    TranslationLangOption("th", "ไทย"),
    TranslationLangOption("vi", "Tiếng Việt"),
    TranslationLangOption("id", "Bahasa Indonesia"),
    TranslationLangOption("ms", "Bahasa Melayu"),
    TranslationLangOption("ar", "العربية"),
    TranslationLangOption("yue", "粤语"),
)

@Composable
fun SettingsVideoPlayerTranslationTargetLangScreen(
    modifier: Modifier = Modifier,
    targetLangProvider: () -> String = { "en" },
    onTargetLangChanged: (String) -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val currentLang = targetLangProvider().ifBlank { "en" }
    val childPadding = rememberChildPadding()

    AppScreen(
        modifier = modifier.padding(top = 10.dp),
        header = {
            BreadcrumbTitle(
                "${stringResource(R.string.ui_dashboard_module_settings)} / " +
                    "${stringResource(R.string.ui_player_view_asr_translation_settings)} / " +
                    "${stringResource(R.string.ui_player_view_asr_translation_target_lang)}"
            )
        },
        canBack = true,
        onBackPressed = onBackPressed,
    ) {
        LazyColumn(
            contentPadding = childPadding.copy(top = 10.dp).paddingValues,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(translationLangOptions) { option ->
                ListItem(
                    modifier = Modifier.handleKeyEvents(onSelect = { onTargetLangChanged(option.code) }),
                    headlineContent = { Text(option.label) },
                    trailingContent = {
                        Icon(
                            Filled.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.visible(currentLang == option.code),
                        )
                    },
                    selected = currentLang == option.code,
                )
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun SettingsVideoPlayerTranslationTargetLangScreenPreview() {
    MyTvTheme {
        SettingsVideoPlayerTranslationTargetLangScreen()
    }
}
