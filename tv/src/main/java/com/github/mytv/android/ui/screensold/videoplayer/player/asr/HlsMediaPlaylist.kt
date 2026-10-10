package com.github.mytv.android.ui.screensold.videoplayer.player.asr

data class HlsMediaPlaylist(
    val mediaSequence: Long,
    val targetDurationUs: Long?,
    val hasEndList: Boolean,
    val segments: List<HlsMediaSegment>,
    val unsupportedReason: String? = null,
) {
    val isSupported: Boolean get() = unsupportedReason == null
}

data class HlsMediaSegment(
    val url: String,
    val sequence: Long,
    val durationUs: Long,
    val startOffsetUs: Long,
    val programDateTimeUs: Long?,
    val byteRange: HlsByteRange?,
    val initSegment: HlsInitSegment?,
    val encryption: HlsEncryption?,
) {
    val endOffsetUs: Long get() = startOffsetUs + durationUs
}

data class HlsByteRange(
    val length: Long,
    val offset: Long?,
)

data class HlsInitSegment(
    val url: String,
    val byteRange: HlsByteRange?,
)

data class HlsEncryption(
    val method: String,
)
