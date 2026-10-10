package com.github.mytv.android.ui.screensold.videoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.android.ui.screensold.videoplayer.player.VideoPlayer

class PlayerAudioPreferenceTest {
    @Test
    fun audioScreensaverWaitsUntilTracksAreKnown() {
        val noVideo = emptyList<VideoPlayer.Metadata.Video>()
        // 轨道还没探测出来时不触发，避免起播瞬间误判正常频道。
        assertFalse(shouldShowAudioScreensaver(enabled = true, videoTracks = noVideo, tracksReady = false))
        assertTrue(shouldShowAudioScreensaver(enabled = true, videoTracks = noVideo, tracksReady = true))
        // 有视频轨，或开关关闭，都不触发。
        assertFalse(
            shouldShowAudioScreensaver(
                enabled = true,
                videoTracks = listOf(VideoPlayer.Metadata.Video()),
                tracksReady = true,
            ),
        )
        assertFalse(shouldShowAudioScreensaver(enabled = false, videoTracks = noVideo, tracksReady = true))
    }

    @Test
    fun aacPreferenceRecognizesBothMimeForms() {
        val ac3 = VideoPlayer.Metadata.Audio(mimeType = "audio/ac3")
        val media3Aac = VideoPlayer.Metadata.Audio(mimeType = "audio/mp4a-latm")
        val ijkAac = VideoPlayer.Metadata.Audio(mimeType = "aac")
        val tracks = listOf(ac3, media3Aac, ijkAac)

        // 多条 AAC 时取第一条；Media3 的 audio/mp4a-latm 与 IJK 的裸 aac 都认。
        assertEquals(media3Aac, tracks.preferredAacTrack())
        assertEquals(ijkAac, listOf(ac3, ijkAac).preferredAacTrack())
        // 没有 AAC（含 VLC 不带编码的轨道）返回 null，保持播放器默认选择。
        assertNull(listOf(ac3, VideoPlayer.Metadata.Audio(mimeType = null)).preferredAacTrack())
        assertNull(emptyList<VideoPlayer.Metadata.Audio>().preferredAacTrack())
    }
}
