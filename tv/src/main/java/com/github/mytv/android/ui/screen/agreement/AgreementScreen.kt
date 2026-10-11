package com.github.mytv.android.ui.screen.agreement

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.ui.material.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.github.mytv.core.data.utils.Constants
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.adaptiveWidth
import com.github.mytv.android.ui.utils.clickableNoIndication
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.gridColumns
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
import com.github.mytv.android.R
import androidx.compose.ui.res.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AgreementScreen(
    modifier: Modifier = Modifier,
    onAgree: () -> Unit = {},
    onDisagree: () -> Unit = {},
    onTouchTested: () -> Unit = {},
) {
    val childPadding = rememberChildPadding()

    val messages = listOf(
        "${stringResource(R.string.ui_welcome_sentence0)}${stringResource(R.string.app_name)}${stringResource(R.string.ui_welcome_sentence1)}",
        "${stringResource(R.string.ui_welcome_sentence2)}",
        "${stringResource(R.string.ui_welcome_sentence3)}",
        "${stringResource(R.string.ui_welcome_sentence4)}",
        "${stringResource(R.string.ui_welcome_sentence5)}",
        "${stringResource(R.string.ui_welcome_sentence6)}",
    )

    AppScreen(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = childPadding.top),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(stringResource(R.string.ui_agreement_title), style = MaterialTheme.typography.headlineMediumEmphasized)

            CompositionLocalProvider(
                LocalTextStyle provides MaterialTheme.typography.bodyLarge
            ) {
                LazyColumn(
                    modifier = Modifier
                        .adaptiveWidth(8.gridColumns())
                        .padding(horizontal = if (isPortraitLayout()) 16.dp else 0.dp),
                    contentPadding = PaddingValues(top = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(messages) { Text(it) }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 48.dp, bottom = childPadding.bottom),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Button(
                                modifier = Modifier
                                    .focusOnLaunched()
                                    .handleKeyEvents(onSelect = onAgree)
                                    .clickableNoIndication {
                                        onTouchTested()
                                        onAgree()
                                    },
                                onClick = {
                                    onAgree()
                                },
                                // 同意 = filled primary（主操作），聚焦反色；不再借用焦点色当静止色
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ) {
                                Text(stringResource(R.string.ui_agreement_agree))
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Button(
                                modifier = Modifier
                                    .handleKeyEvents(onSelect = onDisagree),
                                onClick = onDisagree,
                                // 不同意 = tonal
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Text(stringResource(R.string.ui_agreement_disagree))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun AgreementScreenPreview() {
    MyTvTheme {
        AgreementScreen()
        PreviewWithLayoutGrids { }
    }
}