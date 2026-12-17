package com.nwverse.spatialkit.audio

/**
 * Android-free tracking of the spatial-audio topology currently applied to the
 * **live** AudioTrack.
 *
 * The bridge mutates this from the Media3 audio thread (track creation) and the
 * main thread (mode switch / pipeline stop). Keeping the rebuild decision in a
 * tiny pure class makes the "switch → rebuild → stop → switch back" window
 * unit-testable without Robolectric or the PICO SDK.
 *
 * Invariant: [applied] is non-null only when a track with that topology is
 * actually live. During a rebuild (after `onPipelineStopped` and before the new
 * track is created) it is null, so a stale topology from the old track can
 * never be compared against the new preference.
 */
class SpatialAudioPipelineState {

    @Volatile
    var applied: ResolvedSpatialAudio? = null
        private set

    /** A new AudioTrack has been created and configured with [resolved]. */
    fun onTrackCreated(resolved: ResolvedSpatialAudio) {
        applied = resolved
    }

    /**
     * The pipeline is about to be stopped for a rebuild. The old topology no
     * longer describes a live track, so clear it immediately.
     */
    fun onPipelineStopped() {
        applied = null
    }

    /**
     * Whether switching to [next] needs another AudioTrack rebuild.
     *
     * A null [applied] means there is no live track: either the first track has
     * not been created yet, or a rebuild is already in flight (whose new track
     * reads the latest preference at creation). In both cases no *additional*
     * rebuild is required.
     */
    fun shouldRebuild(next: ResolvedSpatialAudio): Boolean =
        SpatialAudioLogic.requiresTrackRebuild(applied, next)
}
