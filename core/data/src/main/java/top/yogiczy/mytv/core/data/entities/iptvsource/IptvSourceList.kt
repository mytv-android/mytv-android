package top.yogiczy.mytv.core.data.entities.iptvsource

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * 订阅源列表
 */
@Serializable
@Immutable
data class IptvSourceList(
    val value: List<IptvSource> = emptyList(),
) : List<IptvSource> by value {
    companion object {
        val EXAMPLE = IptvSourceList(
            listOf(
                IptvSource(
                    name = "测试订阅源1",
                    url = "http://1.2.3.4/tv.txt",
                ),
                IptvSource(
                    name = "测试订阅源2",
                    url = "/path/Download/tv.txt",
                    sourceType = 1,
                )
            )
        )
    }
}

/**
 * 列表更新后解析当前源的索引：优先按身份（name+url）在新列表中找回原当前源
 * （源的其他字段被编辑过也能找回）；找不回（列表来自其他设备/云端，或该源已删除）时
 * 保留原索引并收敛到新列表的合法范围，绝不返回 -1 —— -1 会让当前源解析为 EMPTY，
 * 播放器误把"最近播放+历史+收藏"小列表当成完整频道目录，语音换台随之换源/报未找到。
 */
fun IptvSourceList.resolveCurrentSourceIdx(current: IptvSource, previousIdx: Int): Int {
    val byIdentity = indexOfFirst { it.name == current.name && it.url == current.url }
    if (byIdentity >= 0) return byIdentity
    return previousIdx.coerceIn(0, (size - 1).coerceAtLeast(0))
}