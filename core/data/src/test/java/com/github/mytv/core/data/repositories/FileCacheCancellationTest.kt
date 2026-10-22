package com.github.mytv.core.data.repositories

import com.github.mytv.core.data.utils.Globals
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream

class FileCacheCancellationTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun cancelledRefreshDoesNotReturnOldRawCache() = runBlocking<Unit> {
        Globals.cacheDir = folder.root
        File(folder.root, "raw.txt").writeText("old")
        val repository = TestCache()
        var calls = 0
        try {
            repository.refresh {
                calls++
                throw CancellationException("cancel refresh")
            }
            throw AssertionError("must not return old raw data on cancellation")
        } catch (_: CancellationException) {
            assertEquals(1, calls)
        }
    }

    @Test
    fun legacyStreamRemainsOpenUntilCallerClosesIt() = runBlocking<Unit> {
        Globals.cacheDir = folder.root
        val file = File(folder.root, "raw.txt").apply { writeText("cached"); setLastModified(1_000L) }
        val stream = TestCache().open()
        assertEquals(file.readText(), stream.use { it.readBytes().toString(Charsets.UTF_8) })
        assertClosed(stream)
    }

    @Test
    fun expirationFailureClosesProbeStreamAndReleasesLock() = runBlocking<Unit> {
        Globals.cacheDir = folder.root
        File(folder.root, "raw.txt").apply { writeText("cached"); setLastModified(1_000L) }
        val repository = TestCache()
        var probe: InputStream? = null
        try {
            repository.failExpiration { probe = it }
            throw AssertionError("expiration failure must escape")
        } catch (_: IOException) {
            assertClosed(probe!!)
        }
        assertEquals("cached", repository.open().use { it.readBytes().toString(Charsets.UTF_8) })
    }

    @Test
    fun cancelledReadCallbackClosesStreamAndReleasesLock() = runBlocking<Unit> {
        Globals.cacheDir = folder.root
        File(folder.root, "raw.txt").writeText("cached")
        val repository = TestCache()
        var opened: InputStream? = null
        try {
            repository.failRead { opened = it }
            throw AssertionError("cancellation must escape")
        } catch (_: CancellationException) {
            assertClosed(opened!!)
        }
        assertEquals("cached", repository.open().use { it.readBytes().toString(Charsets.UTF_8) })
    }

    @Test
    fun fullPathStringCacheDoesNotRequireSiblingLockOrRevision() = runBlocking<Unit> {
        Globals.cacheDir = folder.newFolder("cache")
        val external = folder.newFile("external.txt").apply { writeText("local") }
        val repository = TestCache(external.path, fullPath = true)
        assertEquals("local", repository.cached())
        repository.save("updated")
        assertEquals("updated", external.readText())
        assertFalse(File("${external.path}.lock").exists())
        assertFalse(File("${external.path}.revision").exists())
    }

    @Test
    fun failedRawRefreshDoesNotExposeFreshReadVersion() = runBlocking<Unit> {
        Globals.cacheDir = folder.root
        val repository = TestCache(versioned = true)
        repository.save("old")
        assertEquals("old", repository.cached())
        assertTrue(repository.hasReadVersion())
        assertEquals("old", repository.refresh { throw IOException("offline") })
        assertFalse(repository.hasReadVersion())
    }

    @Test
    fun versionedWritesChangeRevisionEvenForIdenticalContent() = runBlocking<Unit> {
        Globals.cacheDir = folder.root
        val repository = TestCache(versioned = true)
        repository.save("same")
        val revision = File(folder.root, "raw.txt.revision").readText()
        repository.save("same")
        assertTrue(revision != File(folder.root, "raw.txt.revision").readText())
        assertEquals("same", repository.cached())
    }

    private fun assertClosed(stream: InputStream) {
        try {
            stream.read()
            throw AssertionError("stream should be closed")
        } catch (_: IOException) { }
    }

    private class TestCache(
        path: String = "raw.txt",
        fullPath: Boolean = false,
        versioned: Boolean = false,
    ) : FileCacheRepository(path, fullPath, Dispatchers.Unconfined, versioned) {
        fun hasReadVersion(): Boolean = lastReadVersion != null
        suspend fun refresh(load: suspend () -> String): String = getOrRefresh(0, load)
        suspend fun cached(): String = getOrRefresh(Long.MAX_VALUE) { error("must use cache") }
        suspend fun save(value: String) { setCacheData(value) }
        suspend fun open(): InputStream = getOrRefreshInputStream(Long.MAX_VALUE) { error("must use cache") }
        suspend fun failExpiration(capture: (InputStream) -> Unit): InputStream = getOrRefreshInputStream(
            { _, data -> capture(data!!); throw IOException("expired check failed") },
            { error("must not refresh") },
        )
        suspend fun failRead(capture: (InputStream) -> Unit): Unit = readOrRefreshCache(
            { _, _ -> false },
            { error("must use cache") },
        ) { stream, _ ->
            capture(stream)
            throw CancellationException("cancel read")
        }
    }
}
