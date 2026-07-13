package top.yogiczy.mytv.tv.ui.screensold.videoplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.AheadAsrState
import top.yogiczy.mytv.tv.ui.screensold.videoplayer.player.asr.HlsAheadStateMachine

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
    fun selectedTrackMetadataMapsToIdentityAndReducerReportsRealChanges() {
        val tracks = listOf(
            VlcAudioTrackMetadata(id = 1, name = "Stereo", language = "en"),
            VlcAudioTrackMetadata(id = 3, name = "Commentary", language = null),
        )

        val selected = selectedVlcAudioTrackIdentity(tracks, selectedTrackId = 3)
        val initial = reduceVlcSelectedAudioObservation(null, selected, generation = 0L)
        val repeated = reduceVlcSelectedAudioObservation(initial.identity, selected, initial.generation)

        assertEquals("3", selected?.nativeTrackId)
        assertEquals("Commentary", selected?.label)
        assertNull(selected?.language)
        assertTrue(initial.changed)
        assertFalse(repeated.changed)
    }

    @Test
    fun selectedIdentityReducerAdvancesOnlyForActualTrackTransitions() {
        val first = VlcAudioTrackIdentity(nativeTrackId = "1", label = "Stereo", language = "en")
        val other = VlcAudioTrackIdentity(nativeTrackId = "3", label = "Commentary", language = null)

        val initial = reduceVlcSelectedAudioObservation(null, first, generation = 0L)
        assertTrue(initial.changed)
        assertEquals(1L, initial.generation)

        val repeated = reduceVlcSelectedAudioObservation(initial.identity, first, initial.generation)
        assertFalse(repeated.changed)
        assertEquals(1L, repeated.generation)

        val changed = reduceVlcSelectedAudioObservation(repeated.identity, other, repeated.generation)
        assertTrue(changed.changed)
        assertEquals(2L, changed.generation)
    }

    @Test
    fun selectedIdentityReducerDistinguishesLanguageOnlyTransitions() {
        // Same track id/name but language exposure changed (caller started exposing it).
        val withoutLang = VlcAudioTrackIdentity(nativeTrackId = "1", label = "Stereo", language = null)
        val withLang = VlcAudioTrackIdentity(nativeTrackId = "1", label = "Stereo", language = "en")

        val initial = reduceVlcSelectedAudioObservation(null, withoutLang, generation = 0L)
        assertTrue(initial.changed)

        val transition = reduceVlcSelectedAudioObservation(initial.identity, withLang, initial.generation)
        assertTrue(transition.changed)

        val stable = reduceVlcSelectedAudioObservation(transition.identity, withLang, transition.generation)
        assertFalse(stable.changed)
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
    fun eligibleHlsAheadRequiresAllPreconditions() {
        assertTrue(
            isVlcHlsAheadEligible(
                sourceTapPreferred = true,
                isHttp = true,
                hasHlsEvidence = true,
                hasLicenseOrDrm = false,
            ),
        )
        assertFalse(
            isVlcHlsAheadEligible(
                sourceTapPreferred = true,
                isHttp = true,
                hasHlsEvidence = true,
                hasLicenseOrDrm = true,
            ),
        )
        assertFalse(
            isVlcHlsAheadEligible(
                sourceTapPreferred = true,
                isHttp = false,
                hasHlsEvidence = true,
                hasLicenseOrDrm = false,
            ),
        )
        assertFalse(
            isVlcHlsAheadEligible(
                sourceTapPreferred = false,
                isHttp = true,
                hasHlsEvidence = true,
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

    // ---- reconcileVlcAudioSelection tests ----

    private val trackA = VlcAudioTrackIdentity(nativeTrackId = "1", label = "Stereo", language = "en")
    private val trackB = VlcAudioTrackIdentity(nativeTrackId = "3", label = "Commentary", language = null)

    @Test
    fun reconcileStopsForDisabledAudioWhenAheadIsRunning() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = true,
            sourceAheadEligible = true,
            previousIdentity = trackA,
            newIdentity = null,
        )
        assertEquals(VlcAudioReconcileAction.STOP_FOR_DISABLED_AUDIO, action)
    }

    @Test
    fun reconcileKeepsWhenDisabledAudioAndAheadNotRunning() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = false,
            sourceAheadEligible = true,
            previousIdentity = null,
            newIdentity = null,
        )
        assertEquals(VlcAudioReconcileAction.KEEP, action)
    }

    @Test
    fun reconcileStartsForReenabledAudioOnEligibleSource() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = false,
            sourceAheadEligible = true,
            previousIdentity = null,
            newIdentity = trackA,
        )
        assertEquals(VlcAudioReconcileAction.START_FOR_REENABLED_AUDIO, action)
    }

    @Test
    fun reconcileUpdatesCurrentGenerationWhenIdentityChangesWhileRunning() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = true,
            sourceAheadEligible = true,
            previousIdentity = trackA,
            newIdentity = trackB,
        )
        assertEquals(VlcAudioReconcileAction.UPDATE_CURRENT_GENERATION, action)
    }

    @Test
    fun reconcileKeepsWhenIdentityUnchangedWhileRunning() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = true,
            sourceAheadEligible = true,
            previousIdentity = trackA,
            newIdentity = trackA,
        )
        assertEquals(VlcAudioReconcileAction.KEEP, action)
    }

    @Test
    fun reconcileKeepsWhenSourceIsNotEligibleEvenWithRealTrack() {
        val action = reconcileVlcAudioSelection(
            aheadRunning = false,
            sourceAheadEligible = false,
            previousIdentity = null,
            newIdentity = trackA,
        )
        assertEquals(VlcAudioReconcileAction.KEEP, action)
    }

    @Test
    fun reconcileStartsWhenRunningFallsThroughToUpdateOnIdentityChange() {
        // When ahead is running and source is eligible, a real identity change
        // must UPDATE (not START) — verified separately above. Here verify that
        // a non-running pipeline on an eligible source with an unchanged identity
        // from null to a real track still triggers START.
        val action = reconcileVlcAudioSelection(
            aheadRunning = false,
            sourceAheadEligible = true,
            previousIdentity = trackB,
            newIdentity = trackB,
        )
        // aheadRunning is false but identity is unchanged from previous.
        // The source is eligible, so re-enabling should still start.
        assertEquals(VlcAudioReconcileAction.START_FOR_REENABLED_AUDIO, action)
    }

    @Test
    fun reconcileSeparatesEligibilityFromRunningState() {
        // Source is eligible but ahead is not running (e.g. after pause).
        // A disabled selection should not produce STOP (nothing to stop).
        assertEquals(
            VlcAudioReconcileAction.KEEP,
            reconcileVlcAudioSelection(
                aheadRunning = false,
                sourceAheadEligible = true,
                previousIdentity = null,
                newIdentity = null,
            ),
        )
        // Source is eligible, ahead is not running, real track selected → START.
        assertEquals(
            VlcAudioReconcileAction.START_FOR_REENABLED_AUDIO,
            reconcileVlcAudioSelection(
                aheadRunning = false,
                sourceAheadEligible = true,
                previousIdentity = null,
                newIdentity = trackA,
            ),
        )
    }

}
