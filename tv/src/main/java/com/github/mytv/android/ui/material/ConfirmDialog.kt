package com.github.mytv.android.ui.material

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.mytv.android.R

/**
 * 破坏性操作的二次确认弹窗（清空收藏、删除订阅源/备份/多画面方案、恢复初始设置等）。
 * 与「删除服务 / 删除组件 / 删除模型」同一套 material3 AlertDialog 外观：
 * 标题正文居中，初始焦点落在「取消」，确认键执行 [onConfirm] 后自动关闭。
 * 显示与否由调用方控制：`if (visible) ConfirmDialog(...)`。
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val dismissFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { dismissFocusRequester.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = title,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Text(
                text = text,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        },
        confirmButton = {
            Surface(
                onSelect = {
                    onConfirm()
                    onDismissRequest()
                },
            ) {
                Text(
                    confirmText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                )
            }
        },
        dismissButton = {
            Surface(
                modifier = Modifier.focusRequester(dismissFocusRequester),
                onSelect = onDismissRequest,
            ) {
                Text(
                    stringResource(R.string.ui_password_dialog_cancel),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                )
            }
        },
    )
}
