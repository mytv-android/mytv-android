package com.github.mytv.android.ui.material

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CardElevation
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.Card
import com.github.mytv.android.ui.theme.LocalDynamicCinemaTokens

@Composable
fun Card(
    modifier: Modifier = Modifier,
    shape: Shape = LocalDynamicCinemaTokens.current.shapes.content,
    containerColor: Color = LocalDynamicCinemaTokens.current.surfaces.content,
    contentColor: Color = contentColorFor(containerColor),
    focusedContainerColor: Color = LocalDynamicCinemaTokens.current.focus.container,
    focusedContentColor: Color = LocalDynamicCinemaTokens.current.focus.content,
    border: BorderStroke? = null,
    focusedBorder: BorderStroke? = LocalDynamicCinemaTokens.current.focus.borderStroke,
    elevation: CardElevation = CardDefaults.cardElevation(),
    content: @Composable ColumnScope.() -> Unit
){
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused = interactionSource.collectIsFocusedAsState().value
    val colors = if (isFocused) {
        CardDefaults.cardColors(
            containerColor = focusedContainerColor,
            contentColor = focusedContentColor,
        )
    } else {
        CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor,
        )
    }
    Card(
        modifier = modifier.focusable(interactionSource = interactionSource),
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = if (isFocused) focusedBorder else border,
        content = content
    )
}