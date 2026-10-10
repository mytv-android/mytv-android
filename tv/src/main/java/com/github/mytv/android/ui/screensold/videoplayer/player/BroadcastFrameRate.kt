package com.github.mytv.android.ui.screensold.videoplayer.player

/**
 * 按设备所在国家的广播电视制式给出兜底帧率。
 *
 * Media3 解析不出帧率时 [Format.frameRate] 为 [androidx.media3.common.Format.NO_VALUE]，
 * 解码器配置里就不会带 `MediaFormat.KEY_FRAME_RATE`，部分盒子的 Codec2 会按 30fps 默认。
 * 1080i 去隔行要靠这个帧率合场，30 对不上 25 帧的场序就会错帧卡顿，逐行内容不受影响。
 *
 * 制式与帧率的对应（依据中文维基「彩色電視廣播標準列表」）：
 * NTSC 系（含巴西 PAL-M）场频 60Hz，帧率 29.97；PAL、SECAM 及阿根廷/巴拉圭/乌拉圭的 PAL-N
 * 场频 50Hz，帧率 25。表中未列出或标注不详的国家按 50Hz 处理，与设备默认国家为空时一致。
 */
object BroadcastFrameRate {

    /** NTSC 系（60Hz 场频）的帧率。 */
    const val NTSC_FPS = 29.97f

    /** PAL / SECAM 系（50Hz 场频）的帧率。 */
    const val PAL_FPS = 25f

    /**
     * 采用 NTSC 系 60Hz 场频的国家与地区，ISO 3166-1 alpha-2。
     * 其余国家按 PAL / SECAM 的 50Hz 处理。
     */
    private val NTSC_COUNTRIES = setOf(
        // 东亚（日本、韩国、菲律宾、中国台湾为 NTSC；越南、也门 PAL 与 NTSC 并存，按 PAL 处理）
        "JP", "KR", "PH", "TW",
        // 北美
        "US", "CA", "MX",
        // 中美
        "BZ", "CR", "SV", "GT", "HN", "NI", "PA",
        // 加勒比
        "AG", "BS", "BB", "CU", "DM", "DO", "GD", "HT", "JM", "KN", "LC", "VC", "TT",
        // 南美（巴西 PAL-M 同为 60Hz；阿根廷、巴拉圭、乌拉圭为 PAL-N，50Hz，不在此列）
        "BR", "CL", "PE", "BO", "EC", "VE", "CO", "SR", "GY",
        // 大洋洲
        "MH", "NR", "PW",
    )

    /** 设备国家采用的广播电视帧率；国家未知时按 PAL 的 25fps。 */
    fun frameRateFor(countryCode: String?): Float =
        if (countryCode != null && countryCode.uppercase() in NTSC_COUNTRIES) NTSC_FPS else PAL_FPS
}
