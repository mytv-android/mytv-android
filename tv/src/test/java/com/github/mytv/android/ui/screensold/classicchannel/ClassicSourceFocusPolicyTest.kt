package com.github.mytv.android.ui.screensold.classicchannel

import org.junit.Assert.assertEquals
import org.junit.Test
import com.github.mytv.core.data.entities.channel.ChannelGroup

class ClassicSourceFocusPolicyTest {
    @Test
    fun sourceSelectionTargetsFirstSelectablePreviewGroup() {
        val loading = ChannelGroup(name = "加载中")
        val local = ChannelGroup(name = "本地频道")
        val paid = ChannelGroup(name = "付费频道")

        assertEquals(
            1,
            sourceSelectionTargetGroupIndex(
                groups = listOf(loading, local, paid),
                isSelectable = { it.name != "加载中" },
            ),
        )
    }

    @Test
    fun sourceSelectionWaitsWhileOnlyLoadingGroupsExist() {
        assertEquals(
            null,
            sourceSelectionTargetGroupIndex(
                groups = listOf(ChannelGroup(name = "加载中")),
                isSelectable = { false },
            ),
        )
    }

    @Test
    fun sourceSelectionWaitsWhileGroupListIsEmpty() {
        assertEquals(
            null,
            sourceSelectionTargetGroupIndex(
                groups = emptyList<ChannelGroup>(),
                isSelectable = { true },
            ),
        )
    }
}
