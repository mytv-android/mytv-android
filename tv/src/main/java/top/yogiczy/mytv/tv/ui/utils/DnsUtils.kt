package top.yogiczy.mytv.tv.ui.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xbill.DNS.ARecord
import org.xbill.DNS.Lookup
import org.xbill.DNS.SimpleResolver
import org.xbill.DNS.Type
import top.yogiczy.mytv.core.data.utils.Logger
import java.net.InetAddress

object DnsUtils {
    private val log = Logger.create("DnsUtils")

    suspend fun resolve(hostname: String, customDns: String): List<InetAddress> = withContext(Dispatchers.IO) {
        try {
            val resolver = SimpleResolver(customDns)
            // Timeout settings, optional but good for network resilience
            resolver.setTimeout(3)
            
            val lookup = Lookup(hostname, Type.A)
            lookup.setResolver(resolver)
            
            val records = lookup.run()

            if (lookup.result == Lookup.SUCCESSFUL && records != null) {
                return@withContext records
                    .filterIsInstance<ARecord>()
                    .map { it.address }
            } else {
                log.w("DNS lookup failed for $hostname using $customDns: ${lookup.errorString}")
            }
        } catch (e: Exception) {
            log.e("DNS resolve exception for $hostname using $customDns", e)
        }
        
        return@withContext emptyList()
    }
}
