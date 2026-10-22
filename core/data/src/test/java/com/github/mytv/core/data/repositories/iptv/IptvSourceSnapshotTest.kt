package com.github.mytv.core.data.repositories.iptv

import com.github.mytv.core.data.entities.channel.Channel
import com.github.mytv.core.data.entities.channel.ChannelGroup
import com.github.mytv.core.data.entities.channel.ChannelGroupList
import com.github.mytv.core.data.entities.channel.ChannelLine
import com.github.mytv.core.data.entities.channel.ChannelLineList
import com.github.mytv.core.data.entities.channel.ChannelList
import com.github.mytv.core.data.entities.iptvsource.IptvSource
import com.github.mytv.core.data.repositories.FileCacheRepository
import com.github.mytv.core.data.utils.Globals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

class IptvSourceSnapshotTest {
    @get:Rule val folder = TemporaryFolder()
    private val ttl = 60_000L
    private val source = IptvSource("source", "https://example.test/live.m3u")
    private var decodes = 0
    private var decodedBytes = 0
    private val decode: (String) -> ChannelGroupList = {
        decodes++
        decodedBytes += it.toByteArray(Charsets.UTF_8).size
        Globals.json.decodeFromString<ChannelGroupList>(it)
    }

    @Test
    fun validPreviewAndCommitReadAndDecodeDirectoryOnce() = runBlocking<Unit> {
        val file = seed()
        val repo = IptvRepository(source, Dispatchers.Unconfined)
        val preview = repo.loadChannelGroupList(ttl, decode = decode)
        assertNotNull(preview.snapshot)
        val committed = repo.loadForCommit(ttl, preview.snapshot, decode)
        assertEquals(1, decodes)
        assertEquals(file.length().toInt(), decodedBytes)
        assertNotSame(preview.channels.first().channelList.first().lineList.first(), committed.first().channelList.first().lineList.first())
        assertNull(committed.first().channelList.first().lineList.first().proceedUrl)
        assertNull(repo.consumeSnapshot(preview.snapshot!!, ttl))
    }

    @Test
    fun changedRevisionFallsBackToSecondRealDecode() = runBlocking<Unit> {
        val file = seed()
        val repo = IptvRepository(source, Dispatchers.Unconfined)
        val preview = repo.loadChannelGroupList(ttl, decode = decode)
        File("${file.path}.revision").writeText(UUID.randomUUID().toString())
        repo.loadForCommit(ttl, preview.snapshot, decode)
        assertEquals(2, decodes)
        assertEquals(file.length().toInt() * 2, decodedBytes)
    }

    @Test
    fun changedRawVersionAndMissingProvenanceCannotReuse() = runBlocking<Unit> {
        val file = seed()
        val repo = IptvRepository(source, Dispatchers.Unconfined)
        val preview = repo.loadChannelGroupList(ttl, decode = decode)
        val raw = File(Globals.cacheDir, source.cacheFileName("txt"))
        File("${raw.path}.revision").writeText(UUID.randomUUID().toString())
        assertNull(repo.consumeSnapshot(preview.snapshot!!, ttl))
        assertNull(repo.loadChannelGroupList(ttl, decode = decode).snapshot)
        File("${file.path}.raw-revision").delete()
        assertNull(repo.loadChannelGroupList(ttl, decode = decode).snapshot)
    }

    @Test
    fun clearCacheInvalidatesPreviouslyIssuedSnapshot() = runBlocking<Unit> {
        seed()
        val repo = IptvRepository(source, Dispatchers.Unconfined)
        val preview = repo.loadChannelGroupList(ttl, decode = decode)
        repo.clearCache()
        assertNull(repo.consumeSnapshot(preview.snapshot!!, ttl))
    }

    @Test
    fun failedRefreshFallbackDoesNotIssueFreshSnapshot() = runBlocking<Unit> {
        seed()
        val repo = IptvRepository(source, Dispatchers.Unconfined, refreshChannelData = {
            throw java.io.IOException("offline")
        })
        val result = repo.loadChannelGroupList(0, decode = decode)
        assertEquals(1, decodes)
        assertNull(result.snapshot)
        // 回退文件还在 TTL 内，也不能在下次读取时被误签发为新鲜结果。
        assertNull(repo.loadChannelGroupList(ttl, decode = decode).snapshot)
    }

    @Test
    fun rawFileChangeWithoutRevisionChangeRejectsPreview() = runBlocking<Unit> {
        seed()
        val repo = IptvRepository(source, Dispatchers.Unconfined)
        val preview = repo.loadChannelGroupList(ttl, decode = decode)
        val raw = File(Globals.cacheDir, source.cacheFileName("txt"))
        raw.appendText("\n#changed")
        assertNull(repo.consumeSnapshot(preview.snapshot!!, ttl))
    }

    @Test
    fun unknownCacheProvenanceKeepsNormalLoadingWithoutReuse() = runBlocking<Unit> {
        val file = seed()
        File("${file.path}.raw-revision").delete()
        val repo = IptvRepository(source, Dispatchers.Unconfined)
        val preview = repo.loadChannelGroupList(ttl, decode = decode)
        assertNull(preview.snapshot)
        repo.loadForCommit(ttl, preview.snapshot, decode)
        assertEquals(2, decodes)
    }

    @Test
    fun brokenRevisionDoesNotBreakNormalDirectoryLoad() = runBlocking<Unit> {
        val file = seed()
        File("${file.path}.revision").writeText("broken")
        val result = IptvRepository(source, Dispatchers.Unconfined).loadChannelGroupList(ttl, decode = decode)
        assertEquals(1, decodes)
        assertEquals("channel", result.channels.first().channelList.first().name)
        assertNull(result.snapshot)
    }

    @Test
    fun cancellationFromDecodeIsNotRetriedOrConvertedToFallback() = runBlocking<Unit> {
        seed()
        var calls = 0
        try {
            IptvRepository(source, Dispatchers.Unconfined).loadChannelGroupList(ttl) {
                calls++
                throw CancellationException("cancel decode")
            }
            throw AssertionError("cancellation must escape")
        } catch (_: CancellationException) {
            assertEquals(1, calls)
        }
    }

    @Test
    fun expiredPreviewRefreshesAndDecodesAgain() = runBlocking<Unit> {
        val file = seed()
        var now = System.currentTimeMillis()
        var refreshes = 0
        val content = file.readBytes()
        val repo = IptvRepository(source, Dispatchers.Unconfined, refreshChannelData = {
            refreshes++
            content.inputStream()
        }, nowMillis = { now })
        val preview = repo.loadChannelGroupList(ttl, decode = decode)
        assertNotNull(preview.snapshot)
        now += ttl
        repo.loadForCommit(ttl, preview.snapshot, decode)
        assertEquals(2, decodes)
        assertEquals(1, refreshes)
    }

    @Test
    fun clearThenCommitLoadsAgainWithoutReusingOldDirectory() = runBlocking<Unit> {
        val content = seed().readBytes()
        val repo = IptvRepository(source, Dispatchers.Unconfined, refreshChannelData = { content.inputStream() })
        val preview = repo.loadChannelGroupList(ttl, decode = decode)
        repo.clearCache()
        repo.loadForCommit(ttl, preview.snapshot, decode)
        assertEquals(2, decodes)
    }

    @Test
    fun changedFullSourceConfigurationFallsBackEvenWhenCachePathIsUnchanged() = runBlocking<Unit> {
        seed()
        val preview = IptvRepository(source, Dispatchers.Unconfined).loadChannelGroupList(ttl, decode = decode)
        val changed = source.copy(port = 8443)
        assertEquals(source.cacheFileName("json"), changed.cacheFileName("json"))
        IptvRepository(changed, Dispatchers.Unconfined).loadForCommit(ttl, preview.snapshot, decode)
        assertEquals(2, decodes)
        assertNull(IptvRepository(changed, Dispatchers.Unconfined).loadChannelGroupList(ttl, decode = decode).snapshot)
    }

    @Test
    fun explicitRefreshInvalidatesOldSnapshotEvenWhenRefreshFails() = runBlocking<Unit> {
        seed()
        val repo = IptvRepository(source, Dispatchers.Unconfined, refreshChannelData = {
            throw java.io.IOException("offline")
        })
        val preview = repo.loadChannelGroupList(ttl, decode = decode)
        assertNull(repo.loadChannelGroupList(0, decode = decode).snapshot)
        assertNull(repo.consumeSnapshot(preview.snapshot!!, ttl))
    }

    @Test
    fun cancellationDuringRefreshDoesNotDecodeFallbackOrIssueSnapshot() = runBlocking<Unit> {
        seed()
        val repo = IptvRepository(source, Dispatchers.Unconfined, refreshChannelData = {
            throw CancellationException("cancel refresh")
        })
        try {
            repo.loadChannelGroupList(0, decode = decode)
            throw AssertionError("must propagate cancellation")
        } catch (_: CancellationException) {
            assertEquals(0, decodes)
        }
    }

    @Test
    fun ttlFullConfigurationAndCacheTimeAreValidatedAndConsumptionIsOnceOnly() {
        val version = FileCacheRepository.CacheVersion(UUID.randomUUID().toString(), 10, 1_000)
        fun snapshot() = IptvSourceSnapshot(source, 100, version, version, channels())
        assertNull(snapshot().takeIfValid(source, 100, version, version, 1_100))
        assertNull(snapshot().takeIfValid(source, 99, version, version, 1_050))
        // protocol/port 不在旧文件名 hash 内，但必须影响快照资格。
        assertNull(snapshot().takeIfValid(source.copy(port = 8443), 100, version, version, 1_050))
        val oneShot = snapshot()
        assertNull(oneShot.takeIfValid(source.copy(httpProxy = "http://proxy"), 100, version, version, 1_050))
        assertNull(oneShot.takeIfValid(source, 100, version, version, 1_050))
    }

    @Test
    fun mutablePlaybackUrlIsNeverSharedWithPreview() {
        val version = FileCacheRepository.CacheVersion(UUID.randomUUID().toString(), 10, 1_000)
        val preview = channels()
        val snapshot = IptvSourceSnapshot(source, 100, version, version, preview)
        preview.first().channelList.first().lineList.first().proceedUrl = "https://resolved-old"
        val committed = snapshot.takeIfValid(source, 100, version, version, 1_050)!!
        val line = committed.first().channelList.first().lineList.first()
        assertNull(line.proceedUrl)
        line.proceedUrl = "https://resolved-new"
        assertEquals("https://resolved-old", preview.first().channelList.first().lineList.first().proceedUrl)
    }

    @Test
    fun unsupportedSourcesNeverReceiveReusableCredentials() {
        assertTrue(IptvSourceSnapshot.supports(source))
        listOf(
            source.copy(sourceType = 1), source.copy(sourceType = 2),
            source.copy(sourceType = 3), source.copy(sourceType = 4),
            source.copy(protocol = "webdav"), source.copy(url = "file:///external/list.m3u"),
            source.copy(transformJs = "function main(x) { return x; }"),
        ).forEach { assertFalse(IptvSourceSnapshot.supports(it)) }
    }

    private fun seed(input: IptvSource = source): File {
        Globals.cacheDir = folder.root
        val raw = File(folder.root, input.cacheFileName("txt"))
        raw.parentFile!!.mkdirs()
        raw.writeText("#EXTM3U")
        val json = File(folder.root, input.cacheFileName("json"))
        json.writeText(Globals.json.encodeToString(ChannelGroupList.serializer(), channels()))
        val modified = System.currentTimeMillis() - 2_000
        raw.setLastModified(modified - 1_000)
        json.setLastModified(modified)
        val rawVersion = FileCacheRepository.CacheVersion(UUID.randomUUID().toString(), raw.length(), raw.lastModified())
        File("${raw.path}.revision").writeText(rawVersion.revision)
        val directoryVersion = FileCacheRepository.CacheVersion(UUID.randomUUID().toString(), json.length(), json.lastModified())
        File("${json.path}.revision").writeText(directoryVersion.revision)
        File("${json.path}.raw-revision").writeText(Globals.json.encodeToString(IptvCacheProvenance.serializer(), IptvCacheProvenance(directoryVersion, rawVersion, input)))
        return json
    }

    private fun channels() = ChannelGroupList(listOf(ChannelGroup(
        name = "group", channelList = ChannelList(listOf(Channel(
            name = "channel", lineList = ChannelLineList(listOf(ChannelLine("https://example.test/live.ts"))),
        ))),
    )))
}
