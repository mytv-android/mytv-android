package com.github.mytv.android.ui.material

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember

/**
 * Custom BringIntoViewSpec to improve focus-driven scrolling on TV interfaces.
 * Instead of only keeping the focused item minimally visible, this spec tries to
 * position it gracefully within the viewport (e.g. keeping it close to the center
 * or having a top/bottom margin), which avoids the "jumping" effect when focusing
 * items going out of bounds.
 *
 * @param spec 非空时替换默认规则（如经典选台频道列把焦点行固定在第 3 行）
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideTvBringIntoViewSpec(
    spec: BringIntoViewSpec? = null,
    content: @Composable () -> Unit
) {
    val bringIntoViewSpec = remember {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
                // Here offset is the distance from the top of the container to the top of the target.
                // size is the size of the target.
                // containerSize is the total size of the container viewport.
                // We want to calculate how much the container needs to scroll.
                
                // For TV lists, a good heuristic is to keep the focused item at roughly 30% from the top
                // or just centered, rather than only scrolling when it reaches the absolute edge.
                
                // The item's bottom edge relative to the container Top
                val trailingEdge = offset + size

                // Define padding from the edges where scrolling should start
                // E.g., keeping at least 25% of the container size as empty space above/below if possible.
                val padding = (containerSize * 0.25f).coerceAtMost(200f)

                return when {
                    // Item is too far up, needs to scroll up (negative distance offsets container down)
                    offset < padding -> offset - padding

                    // Item is too far down, needs to scroll down (positive distance offsets container up)
                    trailingEdge > containerSize - padding -> trailingEdge - (containerSize - padding)

                    // Within the safe visible area, don't proactively scroll
                    else -> 0f
                }
            }
        }
    }

    CompositionLocalProvider(
        LocalBringIntoViewSpec provides (spec ?: bringIntoViewSpec),
        content = content
    )
}
