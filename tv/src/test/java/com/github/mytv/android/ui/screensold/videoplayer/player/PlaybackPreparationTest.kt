package com.github.mytv.android.ui.screensold.videoplayer.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPreparationTest {
    @Test
    fun replacementInvalidatesEvenNonCancellableOldResolution() = runBlocking {
        val preparation = PlaybackPreparation(CoroutineScope(Dispatchers.Unconfined))
        val oldResult = CompletableDeferred<Unit>()
        val applied = mutableListOf<String>()
        preparation.launch { isCurrent ->
            withContext(NonCancellable) { oldResult.await() }
            if (isCurrent()) applied += "old"
        }
        preparation.launch { isCurrent -> if (isCurrent()) applied += "new" }
        oldResult.complete(Unit)
        assertEquals(listOf("new"), applied)
        preparation.cancel()
    }

    @Test
    fun stopInvalidatesCompletedGenerationAndCancelsPendingResolution() = runBlocking {
        val preparation = PlaybackPreparation(CoroutineScope(Dispatchers.Unconfined))
        var current: () -> Boolean = { false }
        preparation.launch { current = it }
        assertTrue(current())
        preparation.cancel()
        assertFalse(current())

        var cancelled = false
        val neverResolves = CompletableDeferred<Unit>()
        preparation.launch {
            try { neverResolves.await() } finally { cancelled = true }
        }
        preparation.cancel()
        assertTrue(cancelled)
    }

    @Test
    fun synchronousRetryKeepsOwnershipOfNewJob() = runBlocking {
        val preparation = PlaybackPreparation(CoroutineScope(Dispatchers.Unconfined))
        var retryCancelled = false
        val neverResolves = CompletableDeferred<Unit>()
        preparation.launch {
            preparation.launch {
                try { neverResolves.await() } finally { retryCancelled = true }
            }
        }
        preparation.cancel()
        assertTrue(retryCancelled)
    }
}
