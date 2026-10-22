package com.github.mytv.android.ui.utils

import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvSourcePreviewRequestsTest {
    @Test
    fun repeatedSourceDoesNotStartAnotherLoad() = runBlocking<Unit> {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        var loads = 0
        val requests = IptvSourcePreviewRequests(scope) {
            loads++
            IptvSourcePreview(ChannelGroupList(), it)
        }
        repeat(20) { requests.select(request("A"), {}, {}, {}) }
        assertEquals(1, loads)
        scope.cancel()
    }

    @Test
    fun cancellationDoesNotPublishFailure() = runBlocking<Unit> {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val gate = CompletableDeferred<Unit>()
        var failures = 0
        var published = 0
        val requests = IptvSourcePreviewRequests(scope) {
            gate.await()
            IptvSourcePreview(ChannelGroupList(), it)
        }
        requests.select(request("A"), {}, { published++ }, { failures++ })
        requests.cancel()
        gate.complete(Unit)
        assertEquals(0, failures)
        assertEquals(0, published)
        scope.cancel()
    }

    @Test
    fun lateFailureDoesNotClearNewSource() = runBlocking<Unit> {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val stale = CompletableDeferred<Unit>()
        val published = mutableListOf<String>()
        var failures = 0
        val requests = IptvSourcePreviewRequests(scope) {
            if (it.source.name == "A") {
                withContext(NonCancellable) { stale.await() }
                throw IllegalStateException("late failure")
            }
            IptvSourcePreview(ChannelGroupList(), it)
        }
        requests.select(request("A"), {}, { published += it.request.source.name }, { failures++ })
        requests.select(request("B"), {}, { published += it.request.source.name }, { failures++ })
        stale.complete(Unit)
        assertEquals(listOf("B"), published)
        assertEquals(0, failures)
        scope.cancel()
    }

    @Test
    fun aToBToAOnlyLatestRequestPublishes() = runBlocking<Unit> {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val gates = List(3) { CompletableDeferred<Unit>() }
        val published = mutableListOf<Int>()
        var started = 0
        val requests = IptvSourcePreviewRequests(scope) { input ->
            val index = started++
            withContext(NonCancellable) { gates[index].await() }
            IptvSourcePreview(ChannelGroupList(), input)
        }
        requests.select(request("A"), {}, { published += 0 }, {})
        requests.select(request("B"), {}, { published += 1 }, {})
        requests.select(request("A"), {}, { published += 2 }, {})
        gates[2].complete(Unit)
        gates[0].complete(Unit)
        gates[1].complete(Unit)
        assertEquals(3, started)
        assertEquals(listOf(2), published)
        scope.cancel()
    }

    @Test
    fun sourceDeletionAndConfigurationChangesRejectReuseEligibility() {
        val original = request("A")
        val preview = IptvSourcePreview(ChannelGroupList(), original)
        val sources = listOf(original.source)
        assertTrue(preview.matches(original, sources))
        assertFalse(preview.matches(original, emptyList()))
        assertFalse(preview.matches(original.copy(cacheTime = 0), sources))
        assertFalse(preview.matches(original.copy(channelAlias = "new aliases"), sources))
        assertFalse(preview.matches(original.copy(globalProxy = "http://new-proxy"), sources))
        assertFalse(preview.matches(original.copy(proxyRules = "new rules"), sources))
        assertFalse(preview.matches(original.copy(source = original.source.copy(port = 8443)), sources))
    }

    private fun request(name: String) = IptvSourcePreviewRequest(
        IptvSource(name, "https://example.test/$name.m3u"), 60_000L, "", "", "",
    )
}
