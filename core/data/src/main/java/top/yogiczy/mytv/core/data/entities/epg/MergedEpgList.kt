package top.yogiczy.mytv.core.data.entities.epg

import top.yogiczy.mytv.core.data.entities.epgsource.EpgSource
import java.util.IdentityHashMap

/**
 * 合并多个节目单源的结果。
 *
 * [epgList] 是给匹配/UI 用的合并视图；[sourceOf] 给出合并视图里每个条目来自哪个源，
 * 供落库时把行归属到各自的源。
 *
 * 来源只在合并这一步有意义 —— 也是唯一会产生歧义的地方（两个源可能用同一个 id
 * 指代不同频道）—— 所以随合并结果一起产出，不塞进 [Epg]，也不进 JSON 缓存。
 *
 * 按对象身份索引：折叠后的条目是 [EpgList.mergeWithSources] 新建的对象，
 * 值相等但来自不同频道的两条不能互相顶掉。
 */
class MergedEpgList internal constructor(
    val epgList: EpgList,
    private val sourceByEpg: IdentityHashMap<Epg, EpgSource>,
) {
    /** 合并视图里出现过的源，供落库时逐个源清理旧数据。 */
    val sourceList: List<EpgSource> = sourceByEpg.values.distinct()

    /** 合并视图里的每个条目都由 [EpgList.mergeWithSources] 记录了归属源，所以不会为空。 */
    fun sourceOf(epg: Epg): EpgSource =
        checkNotNull(sourceByEpg[epg]) { "节目单条目缺少归属源：${epg.id}" }
}
