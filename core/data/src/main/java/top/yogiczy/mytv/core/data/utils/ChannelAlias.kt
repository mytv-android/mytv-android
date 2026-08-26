package top.yogiczy.mytv.core.data.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yogiczy.mytv.core.data.R
import kotlin.time.measureTimedValue

object ChannelAlias : Loggable("ChannelAlias") {

    /**
     * 可配置的默认频道名映射表内容（JSON 字符串）。
     * 由上层（tv 模块）注入，为空时回退到 R.raw.channel_name_alias。
     * 允许通过网页面板修改并参与云同步。
     */
    @Volatile
    var configuredDefaultAlias: String? = null

    private var _aliasMap = mapOf<String, List<String>>()
    val aliasMap get() = _aliasMap

    private val nameCache = LruMutableCache<String, String>(128)

    @Volatile
    private var _aliasLookupMap: Map<String, String>? = null
    private val aliasLookupMap: Map<String, String>
        get() = _aliasLookupMap ?: buildAliasLookupMap().also { _aliasLookupMap = it }

    @Volatile
    private var _cachedSuffixes: List<String>? = null

    @Volatile
    private var _defaultAlias: Map<String, List<String>>? = null
    private val defaultAlias: Map<String, List<String>>
        get() = _defaultAlias ?: loadDefaultAlias().also { _defaultAlias = it }

    private fun loadDefaultAlias(): Map<String, List<String>> {
        val source = configuredDefaultAlias?.takeIf { it.isNotBlank() }
            ?: Globals.resources.openRawResource(R.raw.channel_name_alias).bufferedReader()
                .use { it.readText() }
        return Globals.json.decodeFromString<Map<String, List<String>>>(source).also { map ->
            log.d("加载默认频道名映射表完成，共 ${map.values.sumOf { it.size }} 个映射")
        }
    }

    private fun buildAliasLookupMap(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for ((key, values) in defaultAlias) {
            if (key == "__suffix") continue
            map.putIfAbsent(key.lowercase(), key)
            for (v in values) map.putIfAbsent(v.lowercase(), key)
        }
        for ((key, values) in _aliasMap) {
            if (key == "__suffix") continue
            map[key.lowercase()] = key
            for (v in values) map[v.lowercase()] = key
        }
        return map
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        nameCache.evictAll()
        _aliasLookupMap = null
        _cachedSuffixes = null
        _defaultAlias = null
        log.d("频道名映射表已刷新")
    }

    fun standardChannelName(name: String): String {
        return nameCache.getOrPut(name) {
            measureTimedValue {
                val normalizedSuffixes = getNormalizedSuffixes()
                val nameWithoutSuffix =
                    normalizedSuffixes.fold(name) { acc, suffix -> acc.removeSuffix(suffix) }
                        .trim()

                findAliasName(nameWithoutSuffix) ?: nameWithoutSuffix
            }.let {
                if (it.value != name) {
                    log.d(
                        "standardChannelName(${nameCache.size()}): $name -> ${it.value}",
                        null,
                        it.duration
                    )
                }
                it.value
            }
        }
    }

    private fun getNormalizedSuffixes(): List<String> {
        return _cachedSuffixes ?: (defaultAlias.getOrElse("__suffix") { emptyList() }).also { _cachedSuffixes = it }
    }

    private fun findAliasName(name: String): String? {
        return aliasLookupMap[name.lowercase()]
    }
}
