package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class BroadcastFrameRateTest {
    @Test
    fun palCountriesFallBackTo25() {
        listOf("CN", "HK", "MO", "VN", "GB", "FR", "DE", "RU", "AU", "IN", "AR", "PY", "UY")
            .forEach { country ->
                assertEquals(country, BroadcastFrameRate.PAL_FPS, BroadcastFrameRate.frameRateFor(country))
            }
    }

    @Test
    fun ntscCountriesFallBackTo2997() {
        listOf("US", "CA", "MX", "JP", "KR", "TW", "PH", "BR", "CL", "CO", "CU", "JM")
            .forEach { country ->
                assertEquals(country, BroadcastFrameRate.NTSC_FPS, BroadcastFrameRate.frameRateFor(country))
            }
    }

    @Test
    fun unknownCountryFallsBackToPal() {
        assertEquals(BroadcastFrameRate.PAL_FPS, BroadcastFrameRate.frameRateFor(null))
        assertEquals(BroadcastFrameRate.PAL_FPS, BroadcastFrameRate.frameRateFor(""))
    }

    @Test
    fun countryCodeIsCaseInsensitive() {
        assertEquals(BroadcastFrameRate.NTSC_FPS, BroadcastFrameRate.frameRateFor("us"))
        assertEquals(BroadcastFrameRate.PAL_FPS, BroadcastFrameRate.frameRateFor("cn"))
    }
}
