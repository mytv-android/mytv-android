package com.github.mytv.android.ui.screensold.quickop.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import com.github.mytv.android.ui.utils.handleKeyEvents
import com.github.mytv.android.ui.material.GroupedButton
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuickOpBtn(
    modifier: Modifier = Modifier,
    title: String,
    pos: Int,
    imageVector: ImageVector? = null,
    onSelect: () -> Unit = {},
    onLongSelect: () -> Unit = {},
) {
    val dynamicCinema = LocalDynamicCinemaTokens.current
    GroupedButton(
        index = pos,
        modifier = modifier,
        onSelect = onSelect,
        onLongSelect = onLongSelect,
        containerColor = dynamicCinema.surfaces.content,
        contentColor = dynamicCinema.surfaces.overlayContent,
        focusedContainerColor = dynamicCinema.focus.container,
        focusedContentColor = dynamicCinema.focus.content,
        pressedContainerColor = dynamicCinema.focus.container,
        pressedContentColor = dynamicCinema.focus.content,
        focusedScale = dynamicCinema.focus.scale,
        pressedScale = dynamicCinema.focus.pressedScale,
    ) {
        imageVector?.let {
            Icon(it, null, Modifier.size(20.dp))
        }
        Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
        Text(text = title, modifier = Modifier.animateContentSize())
    }
}