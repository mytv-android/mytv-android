package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tv.danmaku.ijk.media.player.IMediaPlayer

class IjkPlaybackErrorMappingTest {

    @Test
    fun `recognized what wins over unknown extra`() {
        val exception = ijkPlaybackException(
            what = IMediaPlayer.MEDIA_ERROR_IO,
            extra = IMediaPlayer.MEDIA_ERROR_UNKNOWN,
        )
        assertEquals("IJK_ERROR_IO", exception.errorCodeName)
        assertEquals(IMediaPlayer.MEDIA_ERROR_IO, exception.errorCode)
        assertNull(exception.detail)
    }

    @Test
    fun `unknown what falls back to recognized extra`() {
        val exception = ijkPlaybackException(
            what = IMediaPlayer.MEDIA_ERROR_UNKNOWN,
            extra = IMediaPlayer.MEDIA_ERROR_TIMED_OUT,
        )
        assertEquals("IJK_ERROR_TIMED_OUT", exception.errorCodeName)
        assertEquals(IMediaPlayer.MEDIA_ERROR_TIMED_OUT, exception.errorCode)
        assertNull(exception.detail)
    }

    @Test
    fun `unknown what with no extra stays unknown`() {
        val exception = ijkPlaybackException(
            what = IMediaPlayer.MEDIA_ERROR_UNKNOWN,
            extra = 0,
        )
        assertEquals("IJK_ERROR_UNKNOWN", exception.errorCodeName)
        assertEquals(IMediaPlayer.MEDIA_ERROR_UNKNOWN, exception.errorCode)
        assertNull(exception.detail)
    }

    @Test
    fun `unrecognized pair keeps raw what and surfaces extra as detail`() {
        val exception = ijkPlaybackException(what = 7, extra = -13)
        assertEquals("IJK_ERROR_WHAT_7", exception.errorCodeName)
        assertEquals(7, exception.errorCode)
        assertEquals("extra=-13", exception.detail)
    }

    @Test
    fun `unrecognized what without extra has no detail`() {
        val exception = ijkPlaybackException(what = 7, extra = 0)
        assertEquals("IJK_ERROR_WHAT_7", exception.errorCodeName)
        assertEquals(7, exception.errorCode)
        assertNull(exception.detail)
    }

    @Test
    fun `every known media error constant maps to a readable name`() {
        val codes = mapOf(
            IMediaPlayer.MEDIA_ERROR_SERVER_DIED to "IJK_ERROR_SERVER_DIED",
            IMediaPlayer.MEDIA_ERROR_NOT_VALID_FOR_PROGRESSIVE_PLAYBACK to
                "IJK_ERROR_NOT_VALID_FOR_PROGRESSIVE_PLAYBACK",
            IMediaPlayer.MEDIA_ERROR_IO to "IJK_ERROR_IO",
            IMediaPlayer.MEDIA_ERROR_MALFORMED to "IJK_ERROR_MALFORMED",
            IMediaPlayer.MEDIA_ERROR_UNSUPPORTED to "IJK_ERROR_UNSUPPORTED",
            IMediaPlayer.MEDIA_ERROR_TIMED_OUT to "IJK_ERROR_TIMED_OUT",
            IMediaPlayer.MEDIA_ERROR_UNKNOWN to "IJK_ERROR_UNKNOWN",
        )
        codes.forEach { (code, expectedName) ->
            assertEquals(expectedName, ijkPlaybackException(code, 0).errorCodeName)
            assertEquals(code, ijkPlaybackException(code, 0).errorCode)
        }
    }
}
