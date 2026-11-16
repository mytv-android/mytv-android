package com.github.mytv.core.data.repositories.epg

import org.junit.Assert.assertEquals
import org.junit.Test

class DropChannelImagesTest {
    @Test fun iconEqualToChannelLogoIsDropped() {
        assertEquals(
            listOf(null, "b.jpg", "c.jpg"),
            dropChannelImages("logo.png ", listOf("logo.png", "b.jpg", "c.jpg")),
        )
    }

    @Test fun singleRepeatedIconIsChannelImage() {
        assertEquals(
            listOf(null, null, null),
            dropChannelImages("logo.png", listOf("channel.png", null, "channel.png")),
        )
    }

    @Test fun singleIconAndDistinctRepeatsAreKept() {
        assertEquals(listOf("still.jpg", null), dropChannelImages(null, listOf("still.jpg", null)))
        assertEquals(
            listOf("x.jpg", "x.jpg", "y.jpg"),
            dropChannelImages(null, listOf("x.jpg", "x.jpg", "y.jpg")),
        )
    }
}
