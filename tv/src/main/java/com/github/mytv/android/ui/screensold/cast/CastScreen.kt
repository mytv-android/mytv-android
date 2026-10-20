package com.github.mytv.android.ui.screensold.cast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R
import com.github.mytv.android.cast.CastCenter
import com.github.mytv.android.cast.CastDevice
import com.github.mytv.android.cast.CastProtocol
import com.github.mytv.android.cast.CastState
import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.android.ui.material.Drawer
import com.github.mytv.android.ui.material.DrawerDefaults
import com.github.mytv.android.ui.material.DrawerPosition
import com.github.mytv.android.ui.material.ProvideScrollFadingEdgesBringIntoViewSpec
import com.github.mytv.android.ui.material.scrollFadingEdges
import com.github.mytv.android.ui.screensold.components.OverlayButton
import com.github.mytv.android.ui.screensold.components.OverlayListItem
import com.github.mytv.android.ui.screensold.components.rememberScreenAutoCloseState
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.tooling.PreviewWithLayoutGrids
import com.github.mytv.android.ui.utils.backHandler
import com.github.mytv.android.ui.utils.focusOnLaunchedSaveable
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 搜索提示超过该时长仍无设备时改为「未发现设备」 */
private const val NO_DEVICE_HINT_DELAY_MS = 10_000L

@Composable
fun CastScreen(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    currentChannelProvider: () -> Channel = { Channel() },
    currentChannelLineIdxProvider: () -> Int = { 0 },
    onClose: () -> Unit = {},
) {
    val screenAutoCloseState = rememberScreenAutoCloseState(onTimeout = onClose)
    val coroutineScope = rememberCoroutineScope()
    val devices by CastCenter.devices.collectAsState()
    val activeDevice by CastCenter.activeDevice.collectAsState()
    val castState by CastCenter.state.collectAsState()

    LaunchedEffect(Unit) {
        CastCenter.startScan()
    }
    DisposableEffect(Unit) {
        onDispose {
            CastCenter.stopScan()
        }
    }

    // 列表持续为空超过一段时间后，把「正在搜索」提示换成「未发现设备」；发现设备即复位
    var noDevice by remember { mutableStateOf(false) }
    LaunchedEffect(devices.isEmpty()) {
        noDevice = false
        if (devices.isEmpty()) {
            delay(NO_DEVICE_HINT_DELAY_MS)
            noDevice = true
        }
    }

    fun castToDevice(device: CastDevice) {
        val channel = currentChannelProvider()
        val url = channel.lineList.getOrNull(currentChannelLineIdxProvider())?.url
        if (url.isNullOrBlank()) return
        coroutineScope.launch {
            CastCenter.cast(device, url, channel.name)
        }
    }

    Drawer(
        modifier = modifier.backHandler { onClose() },
        onDismissRequest = onClose,
        position = DrawerPosition.End,
        contentWidth = DrawerDefaults.NarrowContentWidth,
        hazeState = hazeState,
        header = { Text(stringResource(R.string.ui_channel_view_cast)) },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (castState) {
                CastState.CONNECTING -> {
                    StatusText(stringResource(R.string.cast_connecting, activeDevice?.name.orEmpty()))
                }

                CastState.CASTING -> {
                    StatusText(stringResource(R.string.cast_casting, activeDevice?.name.orEmpty()))
                    OverlayButton(
                        onSelect = {
                            screenAutoCloseState.active()
                            coroutineScope.launch {
                                CastCenter.disconnect()
                            }
                        },
                    ) {
                        Text(stringResource(R.string.cast_disconnect))
                    }
                }

                CastState.FAILED -> {
                    StatusText(stringResource(R.string.cast_failed))
                }

                CastState.IDLE -> Unit
            }

            val listState = rememberLazyListState()
            ProvideScrollFadingEdgesBringIntoViewSpec {
                LazyColumn(
                    modifier = Modifier.scrollFadingEdges(listState),
                    state = listState,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (devices.isEmpty()) {
                        item(key = "no-device") {
                            StatusText(
                                stringResource(
                                    if (noDevice) R.string.cast_no_device else R.string.cast_searching
                                )
                            )
                        }
                    }

                    itemsIndexed(devices, key = { _, device -> device.id }) { index, device ->
                        OverlayListItem(
                            // 第一个设备默认获焦；已投屏设备高亮，再点一次即重投当前频道
                            modifier = Modifier
                                .ifElse(
                                    index == 0,
                                    Modifier.focusOnLaunchedSaveable(),
                                )
                                .handleKeyEvents(
                                    onSelect = {
                                        castToDevice(device)
                                        screenAutoCloseState.active()
                                    },
                                ),
                            selected = castState == CastState.CASTING && device == activeDevice,
                            headline = device.name,
                            headlineMeta = stringResource(
                                when (device.protocol) {
                                    CastProtocol.DLNA -> R.string.cast_protocol_dlna
                                    CastProtocol.AIRPLAY -> R.string.cast_protocol_airplay
                                    CastProtocol.GOOGLE_CAST -> R.string.cast_protocol_google_cast
                                }
                            ),
                        )
                    }
                }
            }
        }
    }
}

/** 状态提示行：与列表行同一左缘（16dp）的次要色小字，不做任何进度动画 */
@Composable
private fun StatusText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun CastScreenPreview() {
    MyTvTheme {
        PreviewWithLayoutGrids {
            CastScreen(
                currentChannelProvider = { Channel.EXAMPLE },
            )
        }
    }
}
