package com.github.mytv.android.ui.screen.channels.components

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.mytv.android.ui.utils.Configs
import com.github.mytv.core.data.entities.epg.EpgProgramme
import com.github.mytv.core.data.entities.epg.EpgProgrammeRecent
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class RecentEpgStateTest {
    @get:Rule val compose = createComposeRule()

    @Test fun nullWaitsForDataAndSuccessfulResultStillObservesChanges() {
        val original = Configs.epgEnable
        Configs.epgEnable = true
        try {
            val source = mutableStateOf<EpgProgrammeRecent?>(null)
            var reads = 0
            var observed: EpgProgrammeRecent? = null
            compose.setContent {
                val recent = rememberEpgProgrammeRecent(
                    provider = { reads++; source.value },
                    workerDispatcher = Dispatchers.Unconfined,
                )
                SideEffect { observed = recent }
            }
            compose.waitForIdle()
            val initialReads = reads
            compose.mainClock.advanceTimeBy(5000)
            compose.runOnIdle { assertEquals(initialReads, reads); assertNull(observed) }
            val first = EpgProgrammeRecent(now = EpgProgramme(title = "first", endAt = Long.MAX_VALUE))
            compose.runOnIdle { source.value = first }
            compose.waitForIdle()
            compose.runOnIdle { assertEquals(first, observed) }
            val second = EpgProgrammeRecent(now = EpgProgramme(title = "second", endAt = Long.MAX_VALUE))
            compose.runOnIdle { source.value = second }
            compose.waitForIdle()
            compose.runOnIdle { assertEquals(second, observed) }
        } finally {
            Configs.epgEnable = original
        }
    }
}
