package com.github.mytv.android.ui.material

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebounceStateTest {
    @Test
    fun pendingEventsAreConflatedWithoutCreatingAnotherObserver() = runBlocking {
        var callbacks = 0
        val delivered = Channel<Int>(Channel.UNLIMITED)
        val state = DebounceState(wait = 0L) { delivered.trySend(++callbacks) }
        state.send()
        state.send()
        state.send()
        val observer = launch(start = CoroutineStart.UNDISPATCHED) { state.observe() }
        try {
            assertEquals(1, withTimeout(1_000) { delivered.receive() })
            state.send()
            assertEquals(2, withTimeout(1_000) { delivered.receive() })
        } finally {
            observer.cancelAndJoin()
            delivered.close()
        }
    }

    @Test
    fun cancelledPendingDebounceDoesNotPublishCallback() = runBlocking {
        val delivered = Channel<Unit>(Channel.UNLIMITED)
        val state = DebounceState(wait = 60_000L) { delivered.trySend(Unit) }
        state.send()
        val observer = launch(start = CoroutineStart.UNDISPATCHED) { state.observe() }
        observer.cancelAndJoin()
        assertTrue(delivered.tryReceive().isFailure)
        delivered.close()
        Unit
    }

    @Test
    fun cancellingObserverDoesNotConsumeAndCloseTheEventChannel() = runBlocking {
        val delivered = Channel<Unit>(Channel.UNLIMITED)
        val state = DebounceState(wait = 0L) { delivered.trySend(Unit) }
        val first = launch(start = CoroutineStart.UNDISPATCHED) { state.observe() }
        first.cancelAndJoin()

        state.send()
        val second = launch(start = CoroutineStart.UNDISPATCHED) { state.observe() }
        try {
            assertEquals(Unit, withTimeout(1_000) { delivered.receive() })
        } finally {
            second.cancelAndJoin()
            delivered.close()
        }
    }
}
