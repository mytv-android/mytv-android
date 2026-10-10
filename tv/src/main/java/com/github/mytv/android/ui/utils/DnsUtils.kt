package com.github.mytv.android.ui.utils

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xbill.DNS.ARecord
import org.xbill.DNS.Lookup
import org.xbill.DNS.SimpleResolver
import org.xbill.DNS.Type
import com.github.mytv.core.data.utils.Logger
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

object DnsUtils {
    private val log = Logger.create("DnsUtils")

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val expireTimeMs: Long,
    )

    private const val CACHE_TTL_MS = 5 * 60 * 1000L // 5 minutes
    private const val CACHE_MAX_SIZE = 200
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val refreshScope = CoroutineScope(Dispatchers.IO)

    private fun cleanupCache() {
        val now = System.currentTimeMillis()
        cache.entries.removeIf { now >= it.value.expireTimeMs }
        val overflow = cache.size - CACHE_MAX_SIZE
        if (overflow > 0) {
            val toRemove = cache.entries.sortedBy { it.value.expireTimeMs }.take(overflow)
            toRemove.forEach { cache.remove(it.key) }
        }
    }

    fun lookupCached(hostname: String, customDns: String): List<InetAddress>? {
        val key = "$hostname@$customDns"
        val entry = cache[key] ?: return null
        if (System.currentTimeMillis() < entry.expireTimeMs) {
            log.d("DNS cache hit: $hostname -> ${entry.addresses}")
            return entry.addresses
        }
        // Stale entry: return it but trigger async refresh
        log.d("DNS cache stale, returning old value and refreshing: $hostname")
        refreshScope.launch {
            try {
                val fresh = resolveInternal(hostname, customDns)
                if (fresh.isNotEmpty()) {
                    cache[key] = CacheEntry(fresh, System.currentTimeMillis() + CACHE_TTL_MS)
                    cleanupCache()
                }
            } catch (_: Exception) {}
        }
        return entry.addresses
    }

    suspend fun resolve(hostname: String, customDns: String): List<InetAddress> = withContext(Dispatchers.IO) {
        cleanupCache()
        val key = "$hostname@$customDns"
        val cached = cache[key]
        if (cached != null && System.currentTimeMillis() < cached.expireTimeMs) {
            log.d("DNS cache hit: $hostname -> ${cached.addresses}")
            return@withContext cached.addresses
        }
        val result = resolveInternal(hostname, customDns)
        if (result.isNotEmpty()) {
            cache[key] = CacheEntry(result, System.currentTimeMillis() + CACHE_TTL_MS)
        }
        return@withContext result
    }

    private fun resolveInternal(hostname: String, customDns: String): List<InetAddress> {
        try {
            val resolver = SimpleResolver(customDns)
            resolver.setTimeout(3)

            val lookup = Lookup(hostname, Type.A)
            lookup.setResolver(resolver)

            val records = lookup.run()

            if (lookup.result == Lookup.SUCCESSFUL && records != null) {
                return records
                    .filterIsInstance<ARecord>()
                    .map { it.address }
            } else {
                log.w("DNS lookup failed for $hostname using $customDns: ${lookup.errorString}")
            }
        } catch (e: Exception) {
            log.e("DNS resolve exception for $hostname using $customDns", e)
        }
        return emptyList()
    }

    fun clearCache() {
        cache.clear()
        log.d("DNS cache cleared")
    }
}
