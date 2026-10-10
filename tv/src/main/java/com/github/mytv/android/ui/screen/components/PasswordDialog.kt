package com.github.mytv.android.ui.screen.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import com.github.mytv.android.ui.material.Surface
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.github.mytv.core.designsystem.Icon.Filled
import com.github.mytv.android.R
import com.github.mytv.android.ui.theme.MyTvTheme
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.utils.ifElse

@Composable
fun PasswordDialog(
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.ui_password_dialog_title),
    password: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var inputPassword by remember { mutableStateOf("") }
    AlertDialog(
        modifier = modifier,
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedTextField(
                    value = inputPassword,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                    textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center)
                )

                PasswordKeyboard(
                    onInput = { key ->
                        when (key) {
                            is PasswordKey.Number -> inputPassword += key.value.toString()
                            is PasswordKey.Delete -> if (inputPassword.isNotEmpty()) inputPassword = inputPassword.dropLast(1)
                            is PasswordKey.Clear -> inputPassword = ""
                            is PasswordKey.Confirm -> {
                                if (inputPassword == password) {
                                    onConfirm()
                                }
                            }
                        }
                    }
                )
            }
        },
        confirmButton = {},
        dismissButton = {}
    )
}

private sealed class PasswordKey {
    data class Number(val value: Int) : PasswordKey()
    data object Delete : PasswordKey()
    data object Clear : PasswordKey()
    data object Confirm : PasswordKey()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PasswordKeyboard(
    modifier: Modifier = Modifier,
    onInput: (PasswordKey) -> Unit,
) {
    val keys = listOf(
        PasswordKey.Number(1), PasswordKey.Number(2), PasswordKey.Number(3),
        PasswordKey.Number(4), PasswordKey.Number(5), PasswordKey.Number(6),
        PasswordKey.Number(7), PasswordKey.Number(8), PasswordKey.Number(9),
        PasswordKey.Delete, PasswordKey.Number(0), PasswordKey.Confirm
    )

    Column(
        modifier = modifier.width(240.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        keys.chunked(3).forEach { rowKeys ->
            ButtonGroup(
                overflowIndicator = {},
                modifier = Modifier.fillMaxWidth(),
            ) {
                rowKeys.forEach { key ->
                    val keyModifier = Modifier.weight(1f)
                    customItem(
                        buttonGroupContent = {
                            val interactionSource = remember { MutableInteractionSource() }
                            PasswordKeyButton(
                                modifier = keyModifier,
                                key = key,
                                interactionSource = interactionSource,
                                onClick = { onInput(key) }
                            )
                        },
                        menuContent = {},
                    )
                }
            }
        }
    }
}
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PasswordKeyButton(
    modifier: Modifier = Modifier,
    key: PasswordKey,
    onClick: () -> Unit,
    interactionSource: MutableInteractionSource,
) {
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        modifier = modifier
            .aspectRatio(1.5f)
            .handleKeyEvents(
                onSelect = onClick,
                interactionSource = interactionSource,
                clickableNoIndication = false
            ),
        shape = MaterialShapes.Circle.toShape(),
        focusedShape = MaterialShapes.Square.toShape(),
        pressedShape = MaterialShapes.Square.toShape(),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedColor = MaterialTheme.colorScheme.primary,
        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        pressedColor = MaterialTheme.colorScheme.primary,
        interactionSource = interactionSource,
        isFocusable = true,
    ) {
        Box(modifier = Modifier.align(Alignment.Center)) {
            when (key) {
                is PasswordKey.Number -> Text(
                    text = key.value.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    color = if (isFocused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
                is PasswordKey.Delete -> Icon(
                    imageVector = Filled.Backspace,
                    contentDescription = stringResource(R.string.ui_password_dialog_delete),
                    tint = if (isFocused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
                is PasswordKey.Clear -> Text(
                    text = stringResource(R.string.ui_password_dialog_clear),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isFocused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
                is PasswordKey.Confirm -> Icon(
                    imageVector = Filled.Check,
                    contentDescription = stringResource(R.string.ui_password_dialog_confirm),
                    tint = if (isFocused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Preview
@Composable
private fun PasswordDialogPreview() {
    MyTvTheme {
        PasswordDialog(
            password = "123",
            onConfirm = {},
            onDismiss = {}
        )
    }
}
