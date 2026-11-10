package com.github.mytv.android.ui.screensold.videoplayer.player.asr

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 渐进式直播旁路的纯判定：首帧时钟检查、主地址能否旁路、换解码器判定 */
class ProgressiveLiveTeeTest {

    private val lengthUnset = C.LENGTH_UNSET.toLong()

    @Test
    fun clockCheckAcceptsFirstPtsFromOneSecondBehindToLeadPlus30SecondsAhead() {
        val leadUs = 3_000_000L
        assertTrue(ProgressiveTeeAheadDecoder.isClockConsistent(0L, 0L, leadUs))
        assertTrue(ProgressiveTeeAheadDecoder.isClockConsistent(5_000_000L, 5_500_000L, leadUs))
        assertTrue(ProgressiveTeeAheadDecoder.isClockConsistent(-1_000_000L, 0L, leadUs))
        assertTrue(ProgressiveTeeAheadDecoder.isClockConsistent(33_000_000L, 0L, leadUs))
        assertFalse(ProgressiveTeeAheadDecoder.isClockConsistent(-1_000_001L, 0L, leadUs))
        assertFalse(ProgressiveTeeAheadDecoder.isClockConsistent(33_000_001L, 0L, leadUs))
        // 旁路时间轴与可见播放器差了一整段（如 PTS 原值对上从 0 起算的位置）
        assertFalse(ProgressiveTeeAheadDecoder.isClockConsistent(3_600_000_000L, 2_000_000L, leadUs))
    }

    @Test
    fun clockCheckTreatsNegativeLeadAsZero() {
        assertTrue(ProgressiveTeeAheadDecoder.isClockConsistent(30_000_000L, 0L, -5L))
        assertFalse(ProgressiveTeeAheadDecoder.isClockConsistent(30_000_001L, 0L, -5L))
    }

    @Test
    fun clockCheckRejectsOverflowingDifferences() {
        assertFalse(ProgressiveTeeAheadDecoder.isClockConsistent(Long.MAX_VALUE, -1L, 0L))
        assertFalse(ProgressiveTeeAheadDecoder.isClockConsistent(Long.MIN_VALUE, 1L, 0L))
    }

    @Test
    fun liveMainRequestFromFirstByteCanBeTeed() {
        assertNull(ProgressiveLiveTee.rejectOpenReason(0L, lengthUnset, listOf("content-type", "server")))
        assertNull(ProgressiveLiveTee.rejectOpenReason(0L, lengthUnset, emptyList()))
    }

    @Test
    fun mainRequestIsNotTeedWhenOffsetLengthOrIcyMetadataWouldDesyncTheBytes() {
        assertNotNull(ProgressiveLiveTee.rejectOpenReason(1_024L, lengthUnset, emptyList()))
        assertNotNull(ProgressiveLiveTee.rejectOpenReason(0L, 4_096L, emptyList()))
        assertNotNull(ProgressiveLiveTee.rejectOpenReason(0L, lengthUnset, listOf("Icy-MetaInt")))
        assertNotNull(ProgressiveLiveTee.rejectOpenReason(0L, lengthUnset, listOf("icy-metaint")))
    }

    @Test
    fun decoderIsReusedOnlyForTheSameAudioConfiguration() {
        val aac = audioFormat(id = "1/257")
        assertTrue(ProgressiveLiveTee.isSameAudioConfig(aac, audioFormat(id = "1/258")))
        assertFalse(ProgressiveLiveTee.isSameAudioConfig(aac, audioFormat(sampleRate = 44_100)))
        assertFalse(ProgressiveLiveTee.isSameAudioConfig(aac, audioFormat(channelCount = 6)))
        assertFalse(ProgressiveLiveTee.isSameAudioConfig(aac, audioFormat(mimeType = MimeTypes.AUDIO_MPEG_L2)))
        assertFalse(
            ProgressiveLiveTee.isSameAudioConfig(
                aac,
                audioFormat(initializationData = byteArrayOf(0x11, 0x88.toByte())),
            ),
        )
    }

    private fun audioFormat(
        id: String = "1/257",
        mimeType: String = MimeTypes.AUDIO_AAC,
        sampleRate: Int = 48_000,
        channelCount: Int = 2,
        initializationData: ByteArray = byteArrayOf(0x11, 0x90.toByte()),
    ): Format = Format.Builder()
        .setId(id)
        .setSampleMimeType(mimeType)
        .setSampleRate(sampleRate)
        .setChannelCount(channelCount)
        .setInitializationData(listOf(initializationData))
        .build()
}
