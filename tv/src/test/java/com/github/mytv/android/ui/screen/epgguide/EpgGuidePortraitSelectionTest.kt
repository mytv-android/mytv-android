package com.github.mytv.android.ui.screen.epgguide

import com.github.mytv.core.data.entities.epg.EpgProgramme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpgGuidePortraitSelectionTest {
    @Test
    fun channelNameOpensTheProgrammeThatIsLiveNow() {
        val past = EpgProgramme(startAt = 100, endAt = 200, title = "past")
        val live = EpgProgramme(startAt = 200, endAt = 300, title = "live")
        val future = EpgProgramme(startAt = 300, endAt = 400, title = "future")

        assertEquals(live, findLiveProgrammeAt(listOf(future, past, live), timestamp = 250))
    }

    @Test
    fun programmeEndIsExclusiveAndFutureIsNotALiveFallback() {
        val past = EpgProgramme(startAt = 100, endAt = 200, title = "past")
        val future = EpgProgramme(startAt = 300, endAt = 400, title = "future")

        assertNull(findLiveProgrammeAt(listOf(past, future), timestamp = 200))
        assertNull(findLiveProgrammeAt(listOf(past, future), timestamp = 250))
        assertNull(findLiveProgrammeAt(emptyList(), timestamp = 250))
    }
}
