package com.github.mytv.android

import com.github.mytv.android.StandbyPolicy.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class StandbyPolicyTest {
    @Test fun foregroundScreenOffExitsEvenWithoutStop() {
        assertEquals(Action.EXIT, StandbyPolicy().decide(screenOff = true, interactive = false))
    }

    @Test fun homeThenSleepExitsOnlyAtSleep() {
        val p = StandbyPolicy()
        assertEquals(Action.IGNORE, p.decide(screenOff = false, interactive = true))
        assertEquals(Action.EXIT, p.decide(screenOff = true, interactive = false))
    }

    @Test fun switchingAppsDoesNotExit() {
        val p = StandbyPolicy()
        repeat(5) { assertEquals(Action.IGNORE, p.decide(false, true)) }
    }

    @Test fun stopDuringSleepThenBroadcastExitsOnce() {
        val p = StandbyPolicy()
        assertEquals(Action.EXIT, p.decide(false, false))
        assertEquals(Action.IGNORE, p.decide(true, false))
    }

    @Test fun screenOffBeforeStopExitsOnce() {
        val p = StandbyPolicy()
        assertEquals(Action.EXIT, p.decide(true, false))
        assertEquals(Action.IGNORE, p.decide(false, false))
    }

    @Test fun delayedBroadcastAfterWakeRebuildsWithoutClosingTask() {
        val p = StandbyPolicy()
        assertEquals(Action.IGNORE, p.decide(false, true))
        assertEquals(Action.REBUILD, p.decide(true, true))
        assertEquals(Action.IGNORE, p.decide(true, true))
    }

    @Test fun nextLaunchHasItsOwnStandbyCycle() {
        repeat(2) { assertEquals(Action.EXIT, StandbyPolicy().decide(true, false)) }
    }
}
