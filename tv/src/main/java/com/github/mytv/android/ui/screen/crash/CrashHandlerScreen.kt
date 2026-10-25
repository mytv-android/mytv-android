package com.github.mytv.android.ui.screen.crash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.material.Button
import com.github.mytv.android.ui.rememberChildPadding
import com.github.mytv.android.ui.screen.components.AppScreen
import com.github.mytv.android.ui.screen.components.portrait.Corners
import com.github.mytv.android.ui.screen.components.portrait.PortraitPressable
import com.github.mytv.android.ui.screen.components.portrait.emphasized
import com.github.mytv.android.ui.screen.components.portrait.portraitContainerColor
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.focusOnLaunched
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.isPortraitLayout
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

    val locale = Locale.getDefault()
    val crashTimestamp = remember(errorMessage, errorStacktrace) { System.currentTimeMillis() }
    val crashTime = remember(crashTimestamp, locale) {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", locale).format(crashTimestamp)
    }
    // 同一份崩溃报告在移焦和旋转时保持时间一致，也不重复构造整个堆栈文本。
    val fullCrashLog = remember(crashTime, crashTimePrefix, errorMessagePrefix, stackTracePrefix, errorMessage, errorStacktrace) {
        buildString {
            append("$crashTimePrefix$crashTime\n\n")
            append("$errorMessagePrefix\n$errorMessage\n\n")
            append("$stackTracePrefix\n$errorStacktrace")
        }
    }

    val copyLog: () -> Unit = {
        var clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE)
        if (clipboardManager != null) {
            clipboardManager = clipboardManager as ClipboardManager
            val clipData = ClipData.newPlainText(context.getString(R.string.ui_crash_handler_crash_log), fullCrashLog)
            clipboardManager.setPrimaryClip(clipData)
            Toast.makeText(context, R.string.ui_crash_handler_crash_log_copied, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, R.string.ui_error_clipboard_service_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    if (isPortraitLayout()) {
        CrashHandlerPortraitContent(
            modifier = modifier,
            errorMessage = errorMessage,
            errorStacktrace = errorStacktrace,
            crashTime = crashTime,
            onRestart = onRestart,
            onCopyLog = copyLog,
            onToSettings = onToSettings,
            onBackPressed = onBackPressed,
        )
        return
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
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                // 操作按钮
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // 按钮统一：重启 = 主操作 filled primary，其余 tonal；聚焦反色。
                    // Button 外层包了 focusable，遥控器确认键到不了内层 onClick（第一次只挪焦点），确认键在外层处理
                    Button(
                        onClick = onRestart,
                        modifier = Modifier
                            .focusOnLaunched()
                            .handleKeyEvents(onSelect = onRestart, enableTouch = false),
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        focusedContainerColor = dynamicCinema.focus.container,
                        focusedContentColor = dynamicCinema.focus.content,
                    ) {
                        Icon(Filled.RestartAlt, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.ui_crash_handler_restart))
                    }

                    Button(
                        onClick = copyLog,
                        modifier = Modifier.handleKeyEvents(onSelect = copyLog, enableTouch = false),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        focusedContainerColor = dynamicCinema.focus.container,
                        focusedContentColor = dynamicCinema.focus.content,
                    ) {
                        Icon(Filled.ContentCopy, null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.ui_crash_handler_copy_log))
                    }

                    Button(
                        onClick = onToSettings,
                        modifier = Modifier.handleKeyEvents(onSelect = onToSettings, enableTouch = false),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Text(
                        text = stringResource(R.string.ui_crash_handler_time_fmt, crashTime),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        color = if (isFocused) dynamicCinema.focus.container else Color.Transparent,
                        shape = dynamicCinema.shapes.hero
                    ),
                colors = CardDefaults.cardColors(
                    containerColor = dynamicCinema.pageCard,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shape = dynamicCinema.shapes.hero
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
}

/**
 * 竖屏崩溃页。横屏是「标题 + 三个按钮」一行、「说明 | 日志」两栏，手机竖屏下会挤成一团；
 * 竖屏改为：顶部错误图标与标题、说明，中间日志卡片占满剩余高度并可滚动，底部重启主按钮和复制日志、设置两个次按钮。
 */
@Composable
private fun CrashHandlerPortraitContent(
    modifier: Modifier,
    errorMessage: String,
    errorStacktrace: String,
    crashTime: String,
    onRestart: () -> Unit,
    onCopyLog: () -> Unit,
    onToSettings: () -> Unit,
    onBackPressed: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme

    AppScreen(modifier = modifier, onBackPressed = onBackPressed) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(colors.errorContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Filled.BugReport,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = colors.onErrorContainer,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.ui_crash_handler_app_crashed),
                        style = MaterialTheme.typography.headlineSmall.emphasized(),
                        color = colors.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.ui_crash_handler_time_fmt, crashTime),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            Text(
                text = stringResource(R.string.ui_crash_handler_tip),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(portraitContainerColor()),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.error,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                item {
                    Text(
                        text = errorStacktrace,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CrashPortraitButton(
                    modifier = Modifier.fillMaxWidth(),
                    imageVector = Filled.RestartAlt,
                    text = stringResource(R.string.ui_crash_handler_restart),
                    color = colors.primary,
                    contentColor = colors.onPrimary,
                    onClick = onRestart,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CrashPortraitButton(
                        modifier = Modifier.weight(1f),
                        imageVector = Filled.ContentCopy,
                        text = stringResource(R.string.ui_crash_handler_copy_log),
                        color = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        onClick = onCopyLog,
                    )
                    CrashPortraitButton(
                        modifier = Modifier.weight(1f),
                        imageVector = Filled.Settings,
                        text = stringResource(R.string.ui_dashboard_module_settings),
                        color = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        onClick = onToSettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun CrashPortraitButton(
    modifier: Modifier,
    imageVector: ImageVector,
    text: String,
    color: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    PortraitPressable(
        modifier = modifier.height(48.dp),
        corners = Corners.all(24.dp),
        pressedCorners = Corners.all(12.dp),
        color = color,
        contentColor = contentColor,
        onClick = onClick,
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(imageVector, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(text = text, style = MaterialTheme.typography.labelLarge.emphasized())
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