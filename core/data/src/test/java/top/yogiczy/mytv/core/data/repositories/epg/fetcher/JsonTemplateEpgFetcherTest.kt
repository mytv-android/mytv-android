package top.yogiczy.mytv.core.data.repositories.epg.fetcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class JsonTemplateEpgFetcherTest {
    /** 当日零时（本地时区）时间戳，具体日期不影响断言 */
    private val dayStart = 1_700_000_000_000L
    private val hour = 3_600_000L
    private val day = 24 * hour

    @Test
    fun parseSptv_usesSecondsFromMidnight() {
        val body = """
            {"CCTV1":{"program":[
                {"st":0,"et":1800,"t":"早间新闻","desc":"今日要闻"},
                {"st":1800,"et":3600,"t":"天气预报"}
            ]}}
        """.trimIndent()

        val programmes = JsonTemplateEpgFetcher.parseSptv(body, "CCTV1", dayStart)

        assertEquals(2, programmes.size)
        assertEquals(dayStart, programmes[0].startAt)
        assertEquals(dayStart + 1_800_000L, programmes[0].endAt)
        assertEquals("早间新闻", programmes[0].title)
        assertEquals("今日要闻", programmes[0].description)
        // 未提供简介时为 null
        assertEquals(null, programmes[1].description)
        assertEquals(dayStart + 1_800_000L, programmes[1].startAt)
        assertEquals(dayStart + 3_600_000L, programmes[1].endAt)
    }

    @Test
    fun parseSptv_treatsEndBeforeStartAsNextDay() {
        val body = """{"CCTV1":{"program":[{"st":82800,"et":0,"t":"深夜节目"}]}}"""

        val programmes = JsonTemplateEpgFetcher.parseSptv(body, "CCTV1", dayStart)

        assertEquals(1, programmes.size)
        assertEquals(dayStart + 82_800_000L, programmes[0].startAt)
        // et(0) < st(82800) 视为跨天：次日零时
        assertEquals(dayStart + 86_400_000L, programmes[0].endAt)
    }

    @Test
    fun parseSptv_wrapsValuesBeyondOneDay() {
        val body = """{"CCTV1":{"program":[{"st":86400,"et":90000,"t":"次日节目"}]}}"""

        val programmes = JsonTemplateEpgFetcher.parseSptv(body, "CCTV1", dayStart)

        assertEquals(dayStart + day, programmes[0].startAt)
        assertEquals(dayStart + day + 3_600_000L, programmes[0].endAt)
    }

    @Test
    fun parseSptv_fallsBackWhenEndMissing() {
        val body = """
            {"CCTV1":{"program":[
                {"st":0,"t":"无结束时间"},
                {"st":3600,"t":"最后一条"}
            ]}}
        """.trimIndent()

        val programmes = JsonTemplateEpgFetcher.parseSptv(body, "CCTV1", dayStart)

        // 缺失 et：借用下一条节目的开始时间
        assertEquals(dayStart + hour, programmes[0].endAt)
        // 没有下一条：按 1 小时计
        assertEquals(dayStart + hour, programmes[1].startAt)
        assertEquals(dayStart + 2 * hour, programmes[1].endAt)
    }

    @Test
    fun parseSptv_acceptsEpochTimesAndNumericStrings() {
        val body = """{"CCTV1":{"program":[{"st":"1700003600","et":1700007200,"t":"时间戳"}]}}"""

        val programmes = JsonTemplateEpgFetcher.parseSptv(body, "CCTV1", dayStart)

        assertEquals(1_700_003_600_000L, programmes[0].startAt)
        assertEquals(1_700_007_200_000L, programmes[0].endAt)
    }

    @Test
    fun parseSptv_fallsBackToFirstChannelWhenKeyMissing() {
        val body = """{"CCTV2":{"program":[{"st":0,"et":3600,"t":"节目"}]}}"""

        val programmes = JsonTemplateEpgFetcher.parseSptv(body, "CCTV1", dayStart)

        assertEquals(1, programmes.size)
        assertEquals("节目", programmes[0].title)
    }

    @Test
    fun hasDatePlaceholder_distinguishesBothSptvShapes() {
        // sptv://{host}/{name}：无日期占位符，每频道只抓当天
        assertFalse(JsonTemplateEpgFetcher.hasDatePlaceholder("sptv://1.2.3.4/{name}"))
        // sptv://{host}/{name}/{date}：按 previous=-6..next=+1 多天抓取
        assertTrue(JsonTemplateEpgFetcher.hasDatePlaceholder("sptv://1.2.3.4/{name}/{date}"))
        assertTrue(JsonTemplateEpgFetcher.hasDatePlaceholder("diyp://1.2.3.4/{name}/{date}"))
    }

    @Test
    fun dayStartMillis_usesMidnightOfSubstitutedDate() {
        val midnight = Calendar.getInstance().apply {
            clear()
            set(2020, Calendar.JANUARY, 2)
        }.timeInMillis

        assertEquals(midnight, JsonTemplateEpgFetcher.dayStartMillis("2020-01-02"))

        // {date} 路径按该日期的零时折算，而不是今天零时
        val body = """{"CCTV1":{"program":[{"st":3600,"et":7200,"t":"旧节目"}]}}"""
        val programmes = JsonTemplateEpgFetcher.parseSptv(body, "CCTV1", midnight)

        assertEquals(midnight + hour, programmes[0].startAt)
        assertEquals(midnight + 2 * hour, programmes[0].endAt)
    }

    @Test
    fun parseSptv_skipsInvalidItems() {
        // 非 json、无 program、缺少 st 的条目都应被忽略
        assertEquals(
            emptyList<Any>(),
            JsonTemplateEpgFetcher.parseSptv("not json", "CCTV1", dayStart).toList(),
        )
        assertEquals(
            emptyList<Any>(),
            JsonTemplateEpgFetcher.parseSptv("""{"CCTV1":{}}""", "CCTV1", dayStart).toList(),
        )
        assertEquals(
            emptyList<Any>(),
            JsonTemplateEpgFetcher.parseSptv(
                """{"CCTV1":{"program":[{"t":"缺时间"},{"st":"abc","t":"坏数据"}]}}""",
                "CCTV1",
                dayStart,
            ).toList(),
        )
    }
}
