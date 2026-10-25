package com.github.mytv.core.data.network

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.BufferedSource
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

/** No sockets or MockWebServer dependency: verify the probe's Call/Response contract. */
class LatencyProbeTest {
    @Test
    fun successClosesWithoutReadingBodyAndSetsWholeCallTimeout() = runBlocking {
        val call = RecordingCall()
        val probe = async(start = CoroutineStart.UNDISPATCHED) { call.probeHeaderLatency(250L) }
        assertEquals(TimeUnit.MILLISECONDS.toNanos(250L), call.timeout().timeoutNanos())
        call.respond(200)
        assertTrue(probe.await() > 0L)
        assertEquals(0, call.body.sourceRequests)
        assertTrue(call.body.closed)
        assertTrue(call.cancelledBeforeClose)
    }

    @Test
    fun unsuccessfulResponseIsClosedWithoutReadingBody() = runBlocking {
        val call = RecordingCall()
        val probe = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                call.probeHeaderLatency(250L)
                false
            } catch (_: IOException) {
                true
            }
        }
        call.respond(503)
        assertTrue(probe.await())
        assertEquals(0, call.body.sourceRequests)
        assertTrue(call.body.closed)
    }

    @Test
    fun cancellationCancelsPendingCallAndClosesLateResponse() = runBlocking {
        val call = RecordingCall()
        val probe = async(start = CoroutineStart.UNDISPATCHED) { call.probeHeaderLatency(250L) }
        probe.cancelAndJoin()
        assertTrue(call.isCanceled())
        call.respond(200)
        assertTrue(call.body.closed)
        assertEquals(0, call.body.sourceRequests)
        assertTrue(probe.isCancelled)
    }

    private class RecordingBody(private val onClose: () -> Unit) : ResponseBody() {
        var sourceRequests = 0
        var closed = false
        override fun contentType() = null
        override fun contentLength() = -1L
        override fun source(): BufferedSource {
            sourceRequests++
            throw AssertionError("Latency probe must not read the stream")
        }
        override fun close() {
            onClose()
            closed = true
        }
    }

    private class RecordingCall : Call {
        private val request = Request.Builder().url("https://example.invalid/live").build()
        private val timeout = Timeout()
        private var cancelled = false
        private var callback: Callback? = null
        var cancelledBeforeClose = false
        val body = RecordingBody { cancelledBeforeClose = cancelled }

        fun respond(status: Int) {
            callback!!.onResponse(this, Response.Builder()
                .request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message("test").body(body).build())
        }
        override fun request() = request
        override fun execute(): Response = error("Only asynchronous calls are allowed")
        override fun enqueue(responseCallback: Callback) { callback = responseCallback }
        override fun cancel() { cancelled = true }
        override fun isExecuted() = callback != null
        override fun isCanceled() = cancelled
        override fun timeout() = timeout
        override fun clone(): Call = RecordingCall()
    }
}
