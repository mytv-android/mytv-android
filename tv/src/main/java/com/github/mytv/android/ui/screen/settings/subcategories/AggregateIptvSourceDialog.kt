package com.github.mytv.android.ui.screen.settings.subcategories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.entities.iptvsource.IptvSourceList
import com.github.mytv.core.data.entities.iptvsource.IptvSourceRef
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.core.designsystem.Icon.Outlined
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.ListItem
import com.github.mytv.android.ui.material.Tag
import com.github.mytv.android.ui.material.TagDefaults
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.TagName
import com.github.mytv.android.ui.utils.handleKeyEvents

/**
 * 聚合配置的创建/编辑对话框：勾选已有订阅源，勾选顺序即同名频道线路的优先级顺序
 */
@Composable
fun AggregateIptvSourceDialog(
    modifier: Modifier = Modifier,
    candidateSourcesProvider: () -> List<IptvSource> = { emptyList() },
    editSource: IptvSource? = null,
    defaultNameProvider: () -> String = { "" },
    onConfirm: (IptvSource) -> Unit = {},
    onDismissRequest: () -> Unit = {},
) {
    val candidateSources = candidateSourcesProvider()
    val isEdit = editSource != null

    var name by remember { mutableStateOf(editSource?.name ?: defaultNameProvider()) }
    var selectedRefs by remember { mutableStateOf(editSource?.aggregateSources.orEmpty()) }
    val focusRequester = remember { FocusRequester() }

    val canConfirm = name.isNotBlank() && selectedRefs.isNotEmpty()

    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = stringResource(
                    if (isEdit) R.string.ui_edit_iptv_aggregate_source
                    else R.string.ui_add_iptv_aggregate_source
                ),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(vertical = 4.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.ui_iptv_aggregate_name_hint)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                )

                Text(
                    stringResource(R.string.ui_iptv_aggregate_source_select),
                    style = MaterialTheme.typography.bodySmall,
                )

                if (candidateSources.isEmpty()) {
                    Text(
                        stringResource(R.string.ui_iptv_aggregate_source_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(candidateSources, key = { "${it.name}\u0000${it.url}" }) { candidate ->
                            val ref = IptvSourceRef.of(candidate)
                            val selectedIdx = selectedRefs.indexOf(ref)

                            AggregateSourceItem(
                                sourceProvider = { candidate },
                                selectedIndex = selectedIdx,
                                onToggle = {
                                    selectedRefs = if (selectedIdx >= 0) {
                                        selectedRefs - ref
                                    } else {
                                        selectedRefs + ref
                                    }
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            ListItem(
                modifier = Modifier.handleKeyEvents(onSelect = {
                    // 已被删除的引用不写入，保持聚合成员与订阅源列表一致
                    val validRefs = selectedRefs.filter { ref ->
                        candidateSources.any { it.name == ref.name && it.url == ref.url }
                    }
                    if (canConfirm) {
                        onConfirm(
                            (editSource ?: IptvSource()).copy(
                                name = name.trim(),
                                sourceType = IptvSource.SOURCE_TYPE_AGGREGATE,
                                aggregateSources = validRefs,
                            )
                        )
                    }
                }),
                headlineContent = {
                    Text(
                        stringResource(R.string.ui_password_dialog_confirm),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                selected = false,
            )
        },
        dismissButton = {
            ListItem(
                modifier = Modifier.handleKeyEvents(onSelect = onDismissRequest),
                headlineContent = {
                    Text(
                        stringResource(R.string.ui_return),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                selected = false,
            )
        },
    )

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
}

@Composable
private fun AggregateSourceItem(
    modifier: Modifier = Modifier,
    sourceProvider: () -> IptvSource = { IptvSource() },
    selectedIndex: Int = -1,
    onToggle: () -> Unit = {},
) {
    val source = sourceProvider()
    val isSelected = selectedIndex >= 0

    ListItem(
        modifier = modifier.handleKeyEvents(onSelect = onToggle),
        leadingContent = {
            if (isSelected) {
                Text(
                    "${selectedIndex + 1}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        },
        headlineContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(source.name)

                if (!source.name.isNullOrEmpty()) {
                    Tag(
                        source.TagName(),
                        colors = TagDefaults.colors(
                            containerColor = LocalContentColor.current.copy(0.1f)
                        ),
                    )
                }
            }
        },
        supportingContent = {
            Text(source.url, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            Icon(
                imageVector = if (isSelected) Filled.CheckCircle else Outlined.Circle,
                contentDescription = null,
            )
        },
        selected = false,
    )
}

@Preview
@Composable
private fun AggregateIptvSourceDialogPreview() {
    MyTvTheme {
        AggregateIptvSourceDialog(
            candidateSourcesProvider = { IptvSourceList.EXAMPLE },
            defaultNameProvider = { "聚合配置1" },
        )
    }
}
