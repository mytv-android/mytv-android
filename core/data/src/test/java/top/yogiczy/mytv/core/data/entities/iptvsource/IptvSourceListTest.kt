package top.yogiczy.mytv.core.data.entities.iptvsource

import org.junit.Assert.assertEquals
import org.junit.Test

class IptvSourceListTest {

    private val a1 = IptvSource(name = "源A", url = "http://a/tv.txt")
    private val a1Edited = IptvSource(name = "源A", url = "http://a/tv.txt", httpUserAgent = "UA")
    private val b = IptvSource(name = "源B", url = "http://b/tv.txt")
    private val c = IptvSource(name = "源C", url = "http://c/tv.txt")

    @Test
    fun resolveCurrentSourceIdx_identitySurvivesFieldEdits() {
        // 当前源的其他字段被编辑过（如换了UA），仍按 name+url 找回，而不是 indexOf 全字段比较
        val newList = IptvSourceList(listOf(b, a1Edited, c))

        assertEquals(1, newList.resolveCurrentSourceIdx(current = a1, previousIdx = 0))
    }

    @Test
    fun resolveCurrentSourceIdx_sameListKeepsIndex() {
        val list = IptvSourceList(listOf(a1, b, c))

        assertEquals(2, list.resolveCurrentSourceIdx(current = c, previousIdx = 2))
    }

    @Test
    fun resolveCurrentSourceIdx_deletedCurrentClampsIndex() {
        // 删除了当前源：保留原索引并收敛到新列表范围，绝不返回 -1
        val newList = IptvSourceList(listOf(a1, b))

        assertEquals(1, newList.resolveCurrentSourceIdx(current = c, previousIdx = 2))
    }

    @Test
    fun resolveCurrentSourceIdx_corruptedPreviousIdxSelfHeals() {
        // 历史 bug 写入的 -1：收敛到 0
        val newList = IptvSourceList(listOf(a1, b))

        assertEquals(0, newList.resolveCurrentSourceIdx(current = IptvSource.EMPTY, previousIdx = -1))
    }

    @Test
    fun resolveCurrentSourceIdx_emptyListReturnsZero() {
        assertEquals(0, IptvSourceList().resolveCurrentSourceIdx(current = a1, previousIdx = 0))
    }
}
