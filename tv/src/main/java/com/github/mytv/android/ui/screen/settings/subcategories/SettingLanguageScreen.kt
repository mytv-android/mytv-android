package com.github.mytv.android.ui.screen.settings.subcategories

import com.github.mytv.android.ui.screen.components.BreadcrumbTitle
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.ListItem
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import com.github.mytv.android.R
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScaffoldHeaderBtn
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.core.util.utils.setLanguage
import java.util.Locale
import com.github.mytv.android.ui.utils.adaptiveColumns
import androidx.core.os.ConfigurationCompat
import com.github.mytv.core.designsystem.Icon.Filled

@Composable
fun SettingsLanguageScreen(
    modifier: Modifier = Modifier,
    onBackPressed: () -> Unit = {},
) {
    val languageList = listOf(
        "🇨🇳 中文",
        "🇬🇧 English",
        "🕌 عربي",
    )
    val languageMap = mapOf(
        "🇨🇳 中文" to "zh-Hans",
        "🇬🇧 English" to "en",
        "🕌 عربي" to "ar",
    )
    val context = LocalContext.current
    val childPadding = rememberChildPadding()
    // 当前生效的界面语言（跟随系统时取系统语言），用于标出已选项
    val currentLanguage = ConfigurationCompat.getLocales(LocalConfiguration.current)[0]?.language
    AppScreen(
        modifier = modifier,
        header = { BreadcrumbTitle("${stringResource(R.string.ui_dashboard_module_settings)} / ${stringResource(R.string.ui_channel_view_general)} / ${stringResource(R.string.ui_settings_language)}") },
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
            items(languageList, key = { it }) { language ->
                val isSelected = languageMap[language]
                    ?.let { Locale.forLanguageTag(it).language == currentLanguage } == true
                ListItem(
                    modifier = Modifier
                        .fillMaxWidth()
                        .handleKeyEvents(onSelect = {
                            setLanguage(context, languageMap[language])
                            onBackPressed()
                        }),
                    selected = isSelected,
                    headlineContent = {
                        Text(
                            text = language,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Start,
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 2
                        )
                    },
                    trailingContent = {
                        if (isSelected) {
                            Icon(Filled.CheckCircle, contentDescription = null)
                        }
                    },
                )
            }
        }
    }
}