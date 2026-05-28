package top.yogiczy.mytv.tv.ui.screen.dashboard.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.scale
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toShape
import top.yogiczy.mytv.tv.ui.material.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import top.yogiczy.mytv.tv.ui.theme.MyTvTheme
import top.yogiczy.mytv.tv.ui.utils.DevicePerformance
import top.yogiczy.mytv.tv.ui.utils.focusOnLaunched
import top.yogiczy.mytv.tv.ui.utils.gridColumns
import top.yogiczy.mytv.tv.ui.utils.handleKeyEvents
import top.yogiczy.mytv.core.designsystem.Icon.Filled
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DashboardModuleItem(
    modifier: Modifier = Modifier,
    imageVector: ImageVector,
    title: String,
    tag: String? = null,
    onSelected: () -> Unit = {},
) {

    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    
    val scale = if (DevicePerformance.isLowPerformance) {
        if (isFocused) 1.05f else 1.0f
    } else {
        animateFloatAsState(
            targetValue = if (isFocused) 1.05f else 1.0f,
            label = "scale"
        ).value
    }

    val view = LocalView.current
    val density = LocalDensity.current
    
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Surface(
                modifier = modifier
                    .handleKeyEvents(onSelect = onSelected)
                    .scale(scale)
                    .size(1.5f.gridColumns())
                    .onFocusEvent { focusState ->
                        if (focusState.isFocused) {
                            view.requestRectangleOnScreen(
                                android.graphics.Rect(
                                    0,
                                    0,
                                    view.width,
                                    view.height + with(density) { 30.dp.toPx().toInt() }),
                                true
                            )
                        }
                    },
                shape = MaterialShapes.Square.toShape(),
                focusedShape = MaterialShapes.Circle.toShape(),
                interactionSource = interactionSource,
                onClick = onSelected,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                focusedColor = MaterialTheme.colorScheme.primary,
                focusedContentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(
                    imageVector = imageVector,
                    contentDescription = null,
                    modifier = Modifier.size(45.dp)
                        .align(Alignment.Center),
                )
            }
            // tag 标签
            tag?.let {
                Badge(
                    modifier = Modifier.align(Alignment.TopEnd),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ) {
                    Text(it)
                }
            }
        }
        Text(
            text = title,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.titleMediumEmphasized.copy(
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            ),
        )
    }
}

@Preview
@Composable
private fun DashboardModuleItemPreview() {
    MyTvTheme {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            DashboardModuleItem(
                imageVector = Filled.Favorite,
                title = "收藏",
                tag = "BETA",
            )

            DashboardModuleItem(
                modifier = Modifier.focusOnLaunched(),
                imageVector = Filled.Favorite,
                title = "收藏",
                tag = "BETA",
            )
        }
    }
}