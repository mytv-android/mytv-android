package com.github.mytv.android.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.AheadAsrState
import com.github.mytv.android.ui.screensold.videoplayer.player.asr.HlsAheadStateMachine

/**
 * Tests for the VLC ahead adapter pure helpers. Not run locally; deferred CI command:
 * `./gradlew :tv:testOriginalDebugUnitTest --tests "*.VlcAheadAdapterTest"`
 */
class VlcAheadAdapterTest {
    @Test
    fun audioObservationPreservesNativeTrackIdAndLanguageWhenExposed() {
        val observation = VlcAudioTrackIdentity(
            nativeTrackId = "3",
            label = "English",
            language = "en",
        ).toObservation(generation = 9L)

        // VLC TrackDescription only exposes id/name; HLS rendition fields stay null.
        assertNull(observation.playlistUri)
        assertNull(observation.audioGroupId)
        assertNull(observation.renditionName)
        assertNull(observation.channelCount)
        assertNull(observation.codec)
        assertNull(observation.bitrate)
        assertEquals("3", observation.nativeTrackId)
        assertEquals("en", observation.language)
        assertEquals("English", observation.label)
        assertEquals(9L, observation.generation)
    }

    @Test
    fun audioObservationLeavesLanguageNullWhenCallerDoesNotExposeIt() {
        // LibVLC 3.x TrackDescription surfaces only id/name; language is opt-in.
        val observation = VlcAudioTrackIdentity(
            nativeTrackId = "5",
            label = "Commentary",
            language = null,
        ).toObservation(generation = 1L)

        assertNull(observation.language)
        assertEquals("5", observation.nativeTrackId)
        assertEquals("Commentary", observation.label)
    }

    @Test
    fun selectedTrackMetadataMapsToIdentity() {
        val tracks = listOf(
            VlcAudioTrackMetadata(id = 1, name = "Stereo", language = "en"),
            VlcAudioTrackMetadata(id = 3, name = "Commentary", language = null),
        )

        val selected = selectedVlcAudioTrackIdentity(tracks, selectedTrackId = 3)

        assertEquals("3", selected?.nativeTrackId)
        assertEquals("Commentary", selected?.label)
        assertNull(selected?.language)
    }

    @Test
    fun vlcPlaybackPositionMillisecondsConvertToMicrosecondsAndClampsNegative() {
        assertEquals(1_234_000L, vlcPlaybackPositionUs(1_234L))
        assertEquals(0L, vlcPlaybackPositionUs(0L))
        assertEquals(0L, vlcPlaybackPositionUs(-1L))
        assertEquals(0L, vlcPlaybackPositionUs(-5_000L))
    }

    @Test
    fun staleNativeSourceEventsAreRejected() {
        assertTrue(acceptsVlcSourceEvent(activeSourceToken = 4L, currentSourceToken = 4L))
        assertFalse(acceptsVlcSourceEvent(activeSourceToken = 3L, currentSourceToken = 4L))
        assertFalse(
            acceptsVlcSourceEvent(
                activeSourceToken = Long.MIN_VALUE,
                currentSourceToken = Long.MIN_VALUE,
            ),
        )
    }

    @Test
    fun eligibleMedia3SidecarRequiresAllPreconditions() {
        assertTrue(
            isVlcSidecarEligible(
                sourceTapPreferred = true,
                isHttp = true,
                media3SourceEvidence = true,
                hasLicenseOrDrm = false,
            ),
        )
        assertFalse(
            isVlcSidecarEligible(
                sourceTapPreferred = true,
                isHttp = true,
                media3SourceEvidence = true,
                hasLicenseOrDrm = true,
            ),
        )
        assertFalse(
            isVlcSidecarEligible(
                sourceTapPreferred = true,
                isHttp = false,
                media3SourceEvidence = true,
                hasLicenseOrDrm = false,
            ),
        )
        assertFalse(
            isVlcSidecarEligible(
                sourceTapPreferred = false,
                isHttp = true,
                media3SourceEvidence = true,
                hasLicenseOrDrm = false,
            ),
        )
    }

    @Test
    fun vlcNeverAdvertisesNoOpFallback() {
        assertFalse(vlcFallbackAvailable())
    }

    @Test
    fun adapterPermanentFailureBecomesUnavailableWhenFallbackIsNotAvailable() {
        // VLC has no public PCM callback, so fallbackAvailable is always false.
        // A permanent failure in STARTING_AHEAD or AHEAD_ACTIVE must land in UNAVAILABLE.
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation

        sm.onAheadActive(gen)
        val snapshot = sm.onPermanentFailure(gen, fallbackAvailable = false)

        assertNotNull(snapshot)
        assertEquals(AheadAsrState.UNAVAILABLE, snapshot?.state)
        assertFalse(snapshot?.fallbackStarted == true)
    }

    @Test
    fun adapterPermanentFailureFromStartingAheadAlsoBecomesUnavailableWithoutFallback() {
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation

        // Permanent failure before AHEAD_ACTIVE (still in STARTING_AHEAD).
        val snapshot = sm.onPermanentFailure(gen, fallbackAvailable = false)

        assertNotNull(snapshot)
        assertEquals(AheadAsrState.UNAVAILABLE, snapshot?.state)
        assertFalse(snapshot?.fallbackStarted == true)
    }

    @Test
    fun adapterNeverEntersFallbackStateForVlc() {
        // Sanity: with fallback unavailable, the state machine must never report
        // FALLBACK_STARTING or FALLBACK_ACTIVE for VLC.
        val sm = HlsAheadStateMachine()
        val gen = sm.newGeneration(enabled = true).generation
        sm.onAheadActive(gen)

        val snapshot = sm.onPermanentFailure(gen, fallbackAvailable = false)
        val terminal = snapshot?.state
        assertNotEquals(AheadAsrState.FALLBACK_STARTING, terminal)
        assertNotEquals(AheadAsrState.FALLBACK_ACTIVE, terminal)
        assertEquals(AheadAsrState.UNAVAILABLE, terminal)
    }

    private val trackA = VlcAudioTrackIdentity(nativeTrackId = "1", label = "Stereo", language = "en")
    private val trackB = VlcAudioTrackIdentity(nativeTrackId = "3", label = "Commentary", language = null)

    @Test
    fun initialExplicitDisabledSelectionPreventsAheadStart() {
        assertFalse(
            shouldStartVlcAheadOnPrepare(
                sourceAheadEligible = true,
                audioSelectionExplicitlyDisabled = true,
            ),
        )
        assertTrue(
            shouldStartVlcAheadOnPrepare(
                sourceAheadEligible = true,
                audioSelectionExplicitlyDisabled = false,
            ),
        )
    }

    @Test
    fun activeExplicitDisabledSelectionStopsEvenWhenIdentityWasUnknown() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = true,
            sourceAheadEligible = true,
            audioSelectionExplicitlyDisabled = true,
            previousIdentity = null,
            newIdentity = null,
        )

        assertEquals(VlcAudioReconcileAction.STOP_FOR_DISABLED_AUDIO, action)
    }

    @Test
    fun unknownNullSelectionKeepsRunningAhead() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = true,
            sourceAheadEligible = true,
            audioSelectionExplicitlyDisabled = false,
            previousIdentity = null,
            newIdentity = null,
        )

        assertEquals(VlcAudioReconcileAction.KEEP, action)
    }

    @Test
    fun validTrackAfterExplicitDisableStartsNewGeneration() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = false,
            sourceAheadEligible = true,
            audioSelectionExplicitlyDisabled = false,
            previousIdentity = null,
            newIdentity = trackA,
        )

        assertEquals(VlcAudioReconcileAction.START_FOR_REENABLED_AUDIO, action)
    }

    @Test
    fun changedRealTrackUpdatesCurrentGeneration() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = true,
            sourceAheadEligible = true,
            audioSelectionExplicitlyDisabled = false,
            previousIdentity = trackA,
            newIdentity = trackB,
        )

        assertEquals(VlcAudioReconcileAction.UPDATE_CURRENT_GENERATION, action)
    }

    @Test
    fun unchangedRealTrackKeepsCurrentGeneration() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = true,
            sourceAheadEligible = true,
            audioSelectionExplicitlyDisabled = false,
            previousIdentity = trackA,
            newIdentity = trackA,
        )

        assertEquals(VlcAudioReconcileAction.KEEP, action)
    }

    @Test
    fun terminalEndPolicyStopsAheadAndKeepsEndedCallback() {
        val policy = vlcTerminalPlaybackPolicy(VlcTerminalPlaybackEvent.END_REACHED)

        assertTrue(policy.stopAhead)
        assertTrue(policy.notifyPlaybackEnded)
        assertFalse(policy.notifyPlaybackError)
    }

    @Test
    fun terminalErrorPolicyStopsAheadAndKeepsErrorCallback() {
        val policy = vlcTerminalPlaybackPolicy(VlcTerminalPlaybackEvent.ENCOUNTERED_ERROR)

        assertTrue(policy.stopAhead)
        assertFalse(policy.notifyPlaybackEnded)
        assertTrue(policy.notifyPlaybackError)
    }

}
