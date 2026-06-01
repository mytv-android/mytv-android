package top.yogiczy.mytv.tv.ui.screen.crash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.sentry.Sentry
import top.yogiczy.mytv.core.designsystem.Icon.Filled
import top.yogiczy.mytv.tv.R
import top.yogiczy.mytv.tv.ui.material.Button
import top.yogiczy.mytv.tv.ui.rememberChildPadding
import top.yogiczy.mytv.tv.ui.screen.components.AppScreen
import top.yogiczy.mytv.tv.ui.theme.LocalDynamicCinemaTokens
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import java.text.SimpleDateFormat
import java.util.Locale
import android.view.KeyEvent
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
@Composable
fun CrashHandlerScreen(
    modifier: Modifier = Modifier,
    errorMessage: String,
    errorStacktrace: String = "",
    onRestart: () -> Unit = {},
    onToSettings: () -> Unit = {},
    onBackPressed: () -> Unit = {},
) {
    val childPaddings = rememberChildPadding()
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var isFocused by remember { mutableStateOf(false) }
    val dynamicCinema = LocalDynamicCinemaTokens.current

    val crashTimePrefix = stringResource(R.string.ui_crash_handler_time_prefix)
    val errorMessagePrefix = stringResource(R.string.ui_crash_handler_error_message_prefix)
    val stackTracePrefix = stringResource(R.string.ui_crash_handler_stack_trace_prefix)

    // 完整崩溃日志文本
    val fullCrashLog = buildString {
        append("$crashTimePrefix${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(System.currentTimeMillis())}\n\n")
        append("$errorMessagePrefix\n$errorMessage\n\n")
        append("$stackTracePrefix\n$errorStacktrace")
    }

    AppScreen(
        modifier = modifier.padding(childPaddings.paddingValues),
        onBackPressed = onBackPressed,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // 顶部：标题与操作按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Filled.BugReport,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = MaterialTheme.colorScheme.error
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = stringResource(R.string.ui_crash_handler_app_crashed),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = dynamicCinema.surfaces.overlayContent
                    )
                }

                // 操作按钮
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onRestart,
                        modifier = Modifier.focusOnLaunched(),
                        containerColor = dynamicCinema.surfaces.content,
                        contentColor = dynamicCinema.surfaces.overlayContent,
                        focusedContainerColor = dynamicCinema.focus.container,
                        focusedContentColor = dynamicCinema.focus.content,
                    ) {
                        Icon(Filled.RestartAlt, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.ui_crash_handler_restart))
                    }

                    Button(
                        onClick = {
                            var clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            if (clipboardManager != null) {
                                clipboardManager = clipboardManager as ClipboardManager
                                val clipData = ClipData.newPlainText(context.getString(R.string.ui_crash_handler_crash_log), fullCrashLog)
                                clipboardManager.setPrimaryClip(clipData)
                                Toast.makeText(context, R.string.ui_crash_handler_crash_log_copied, Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, R.string.ui_error_clipboard_service_unavailable, Toast.LENGTH_SHORT).show()
                            }
                        },
                        containerColor = dynamicCinema.surfaces.content,
                        contentColor = dynamicCinema.surfaces.overlayContent,
                        focusedContainerColor = dynamicCinema.focus.container,
                        focusedContentColor = dynamicCinema.focus.content,
                    ) {
                        Icon(Filled.ContentCopy, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.ui_crash_handler_copy_log))
                    }

                    Button(
                        onClick = onToSettings,
                        containerColor = dynamicCinema.surfaces.content,
                        contentColor = dynamicCinema.surfaces.overlayContent,
                        focusedContainerColor = dynamicCinema.focus.container,
                        focusedContentColor = dynamicCinema.focus.content,
                    ) {
                        Icon(Filled.Settings, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.ui_dashboard_module_settings))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                // 左侧：信息
                Column(
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = stringResource(R.string.ui_crash_handler_tip),
                        style = MaterialTheme.typography.bodyLarge,
                        color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.7f)
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    @Suppress("UnstableApiUsage")
                    val distinctId = remember {
                        var id: String? = null
                        Sentry.withScope { id = it.options.distinctId }
                        id
                    }

                    if (distinctId != null) {
                        Text(
                            text = stringResource(R.string.ui_crash_handler_device_id_fmt, distinctId),
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.7f)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }

                    val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                    Text(
                        text = stringResource(R.string.ui_crash_handler_time_fmt, timeFormat.format(System.currentTimeMillis())),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.7f)
                    )
                }

                // 右侧：日志详情
                Card(
                modifier = Modifier
                    .weight(3f)
                    .fillMaxHeight()
                    .onFocusChanged { isFocused = it.isFocused }
                    .focusable()
                    .onKeyEvent {
                        if (it.type == KeyEventType.KeyDown) {
                            when (it.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_UP -> {
                                    coroutineScope.launch {
                                        listState.animateScrollBy(-500f)
                                    }
                                    true
                                }

                                KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    coroutineScope.launch {
                                        listState.animateScrollBy(500f)
                                    }
                                    true
                                }

                                else -> false
                            }
                        } else {
                            false
                        }
                    }
                    .border(
                        width = if (isFocused) 2.dp else 0.dp,
                        color = if (isFocused) dynamicCinema.focus.border else Color.Transparent,
                        shape = MaterialTheme.shapes.large
                    ),
                colors = CardDefaults.cardColors(
                    containerColor = dynamicCinema.surfaces.overlay
                ),
                shape = MaterialTheme.shapes.large
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    item {
                        Text(
                            text = errorStacktrace,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = dynamicCinema.surfaces.overlayContent.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }
    }
}
}

@Preview(device = "id:automotive_1408p_landscape_with_play")
@Composable
private fun CrashHandlerScreenPreview() {
    MyTvTheme {
        CrashHandlerScreen(
            errorMessage = "ChannelsChannelItem should not be used directly",
            errorStacktrace = """
                java.lang.IllegalStateException: ChannelsChannelItem should not be used directly
            """.trimIndent().repeat(100),
        )
    }
}