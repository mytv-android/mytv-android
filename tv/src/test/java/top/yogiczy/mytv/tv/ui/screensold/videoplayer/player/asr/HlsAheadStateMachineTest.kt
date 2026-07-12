package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for [HlsAheadStateMachine]. Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.HlsAheadStateMachineTest"`
 */
class HlsAheadStateMachineTest {
    @Test
    fun newGenerationEnabledStartsAheadStarting() {
        val sm = HlsAheadStateMachine()
        val snapshot = sm.newGeneration(enabled = true)

        assertEquals(AheadAsrState.STARTING_AHEAD, snapshot.state)
        assertTrue(snapshot.generation.value > 0L)
        assertFalse(snapshot.fallbackStarted)
    }

    @Test
    fun newGenerationDisabledStartsUnavailable() {
        val sm = HlsAheadStateMachine()
        val snapshot = sm.newGeneration(enabled = false)

        assertEquals(AheadAsrState.DISABLED, snapshot.state)
    }

    @Test
    fun staleGenerationCannotActivateAhead() {
        val sm = HlsAheadStateMachine()
        val first = sm.newGeneration(enabled = true)
        sm.newGeneration(enabled = true)

        assertFalse(sm.onAheadActive(first.generation))
    }

    @Test
    fun staleGenerationCannotActivateFallback() {
        val sm = HlsAheadStateMachine()
        val first = sm.newGeneration(enabled = true)
        sm.newGeneration(enabled = true)

        assertFalse(sm.onFallbackActive(first.generation))
    }

    @Test
    fun permanentFailureStartsFallbackOnlyOnce() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(gen)

        val first = sm.onPermanentFailure(gen, fallbackAvailable = true)
        assertEquals(AheadAsrState.FALLBACK_STARTING, first?.state)
        assertTrue(first?.fallbackStarted == true)

        val second = sm.onPermanentFailure(gen, fallbackAvailable = true)
        assertNull(second)
    }

    @Test
    fun permanentFailureWithoutFallbackBecomesUnavailable() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(gen)

        val snapshot = sm.onPermanentFailure(gen, fallbackAvailable = false)

        assertEquals(AheadAsrState.UNAVAILABLE, snapshot?.state)
        assertFalse(snapshot?.fallbackStarted == true)
    }

    @Test
    fun fallbackRequiresConfirmationToActivate() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(gen)
        sm.onPermanentFailure(gen, fallbackAvailable = true)

        assertEquals(AheadAsrState.FALLBACK_STARTING, sm.snapshot.state)
        assertFalse(sm.snapshot.state == AheadAsrState.FALLBACK_ACTIVE)

        assertTrue(sm.onFallbackActive(gen))
        assertEquals(AheadAsrState.FALLBACK_ACTIVE, sm.snapshot.state)
    }

    @Test
    fun fallbackUnavailableFromStartingTransitionsToUnavailable() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(gen)
        sm.onPermanentFailure(gen, fallbackAvailable = true)

        assertTrue(sm.onFallbackUnavailable(gen))
        assertEquals(AheadAsrState.UNAVAILABLE, sm.snapshot.state)
    }

    @Test
    fun newGenerationInvalidatesOldCallbacks() {
        val sm = HlsAheadStateMachine()
        val first = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(first)
        sm.newGeneration(enabled = true)

        assertFalse(sm.onPermanentFailure(first, fallbackAvailable = true) != null)
        assertFalse(sm.onFallbackActive(first))
        assertFalse(sm.onFallbackUnavailable(first))
    }

    @Test
    fun disableClearsLatchAndTransitionsToDisabled() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(gen)

        val snapshot = sm.disable()

        assertEquals(AheadAsrState.DISABLED, snapshot.state)
        assertFalse(snapshot.fallbackStarted)
    }

    @Test
    fun disableAfterFallbackStartedStillReportsDisabled() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(gen)
        sm.onPermanentFailure(gen, fallbackAvailable = true)

        val snapshot = sm.disable()

        assertEquals(AheadAsrState.DISABLED, snapshot.state)
    }

    @Test
    fun generationsIncreaseMonotonically() {
        val sm = HlsAheadStateMachine()
        val first = sm.newGeneration(enabled = true).generation
        val second = sm.newGeneration(enabled = true).generation
        val third = sm.newGeneration(enabled = true).generation

        assertTrue(second.value > first.value)
        assertTrue(third.value > second.value)
    }

    @Test
    fun aheadActiveOnCurrentGenerationReturnsTrueAndTransitions() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation

        assertTrue(sm.onAheadActive(gen))
        assertEquals(AheadAsrState.AHEAD_ACTIVE, sm.snapshot.state)
    }

    @Test
    fun aheadActiveAlreadyActiveReturnsFalse() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(gen)

        assertFalse(sm.onAheadActive(gen))
    }

    @Test
    fun fallbackUnavailableFromActiveTransitionsToUnavailable() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(gen)
        sm.onPermanentFailure(gen, fallbackAvailable = true)
        sm.onFallbackActive(gen)

        assertTrue(sm.onFallbackUnavailable(gen))
        assertEquals(AheadAsrState.UNAVAILABLE, sm.snapshot.state)
    }
}
