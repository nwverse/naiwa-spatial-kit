package com.nwverse.spatialkit.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round-1 review regression: the bridge must not keep a stale `applied`
 * topology across a pipeline stop, otherwise a rapid
 * SCREEN_ANCHOR → AUTO → SCREEN_ANCHOR sequence can misjudge the second switch
 * as "no rebuild needed" while the old track is being torn down.
 */
class SpatialAudioPipelineStateTest {

    private val stereo = 2
    private val title = "M7 烈焰交锋"

    @Test
    fun switch_rebuild_stop_switchBack_stateStaysConsistent() {
        val state = SpatialAudioPipelineState()

        val anchor = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.SCREEN_ANCHOR, stereo, title,
        )
        val autoStereo = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.AUTO, stereo, title,
        )

        // Live OBJECT track.
        state.onTrackCreated(anchor)
        assertEquals(anchor, state.applied)

        // Switch to AUTO (stereo -> CHANNEL): topology changes -> rebuild.
        assertTrue(state.shouldRebuild(autoStereo))

        // Controller stops the pipeline for the rebuild.
        state.onPipelineStopped()
        assertNull("applied must be cleared immediately on stop", state.applied)

        // Switch back to SCREEN_ANCHOR while the rebuild is in flight. There is
        // no live track to compare against, so no *additional* rebuild is
        // needed; the in-flight rebuild reads the latest preference when it
        // creates the new AudioTrack. Crucially the stale OBJECT is gone.
        assertFalse(state.shouldRebuild(anchor))

        // The in-flight rebuild creates its track with the final preference.
        state.onTrackCreated(anchor)
        assertEquals(anchor, state.applied)

        // Once the new track is live, a real topology change is detected again.
        assertTrue(state.shouldRebuild(autoStereo))
    }

    @Test
    fun stopThenSurroundSwitch_isDetectedOnNextTrackCreation() {
        val state = SpatialAudioPipelineState()
        val anchor = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.SCREEN_ANCHOR, stereo, title,
        )
        val surround = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.AUTO, 6, "Movie.5.1.mkv",
        )

        state.onTrackCreated(anchor)
        state.onPipelineStopped()
        assertNull(state.applied)

        // A brand-new track resolving to AMBIENT is recorded as applied.
        state.onTrackCreated(surround)
        assertEquals(SpatialAudioSdkTarget.AMBIENT, state.applied?.target)
        assertTrue(state.applied?.enabled == true)
        assertFalse(state.applied?.isAmbisonic == true)

        // Switching back to OBJECT now is a genuine change.
        assertTrue(state.shouldRebuild(anchor))
    }

    @Test
    fun firstTrack_hasNoApplied_andDoesNotForceRebuild() {
        val state = SpatialAudioPipelineState()
        assertNull(state.applied)
        val anchor = SpatialAudioLogic.resolve(
            SpatialAudioModePreference.SCREEN_ANCHOR, stereo, title,
        )
        // No previous live topology -> requiresTrackRebuild(null, ..) is false;
        // the controller builds the first track directly.
        assertFalse(state.shouldRebuild(anchor))
    }
}
