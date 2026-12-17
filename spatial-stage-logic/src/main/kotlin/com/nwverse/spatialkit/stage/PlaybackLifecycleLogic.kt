package com.nwverse.spatialkit.stage

/**
 * Pure (Android-free) visibility & background-pause state machine for PICO OS 6 Spatial playback:
 *
 * - Shared-Space multi-window coexistence (focus moves to a sibling window while ours remains visible:
 *   `onPause` without `onStop`) keeps [PlaybackLifecycleState.mainVisible] true so playback continues.
 * - Entering or switching our own Full-Space Cinema (`VrImmersiveStage`) sets `stageEntering` -> `stageVisible`
 *   so any transient `onStop` on the planar main window never pauses playback.
 * - Truly leaving the app (Home, another Full-Space app, display sleep -> neither main window nor cinema stage
 *   is visible) pauses both active and buffering playback, saves VOD progress, and stops the foreground service.
 * - `PlaybackKeepAliveService` runs ONLY while the player is open, actively playing, AND visible in foreground.
 */
data class PlaybackLifecycleState(
    val mainVisible: Boolean = true,
    val stageActive: Boolean = false,
    val stageVisible: Boolean = false,
    val stageEntering: Boolean = false,
    val stageExiting: Boolean = false,
) {
    /**
     * While Full-Space Cinema (`stageActive`) owns playback, the planar main window is shrunk behind the
     * theater, so visibility is governed by the stage activity (plus enter/exit grace windows).
     */
    val isAppVisible: Boolean
        get() = if (stageActive) {
            stageVisible || stageEntering || stageExiting
        } else {
            mainVisible || stageVisible || stageEntering || stageExiting
        }
}

data class PlaybackLifecycleTransition(
    val next: PlaybackLifecycleState,
    val pauseForBackground: Boolean = false,
    val becameForeground: Boolean = false,
)

object PlaybackLifecycleLogic {
    fun onMainWindowVisibilityChanged(
        state: PlaybackLifecycleState,
        visible: Boolean,
        inPlayerView: Boolean,
        hasExtraPlayers: Boolean = false,
    ): PlaybackLifecycleTransition {
        val updated = if (visible) {
            state.copy(mainVisible = true, stageExiting = false)
        } else {
            state.copy(mainVisible = false)
        }
        return apply(state, updated, inPlayerView, hasExtraPlayers)
    }

    fun onCinemaStageEntering(
        state: PlaybackLifecycleState,
        entering: Boolean,
        inPlayerView: Boolean,
        hasExtraPlayers: Boolean = false,
    ): PlaybackLifecycleTransition {
        val updated = if (entering) {
            state.copy(stageActive = true, stageEntering = true, stageExiting = false)
        } else {
            state.copy(stageActive = state.stageVisible, stageEntering = false)
        }
        return apply(state, updated, inPlayerView, hasExtraPlayers)
    }

    fun onCinemaStageExiting(
        state: PlaybackLifecycleState,
        exiting: Boolean,
        inPlayerView: Boolean,
        hasExtraPlayers: Boolean = false,
    ): PlaybackLifecycleTransition {
        val updated = if (exiting) {
            state.copy(stageActive = false, stageExiting = true)
        } else {
            state.copy(stageExiting = false)
        }
        return apply(state, updated, inPlayerView, hasExtraPlayers)
    }

    fun onCinemaStageVisibilityChanged(
        state: PlaybackLifecycleState,
        visible: Boolean,
        inPlayerView: Boolean,
        hasExtraPlayers: Boolean = false,
        fromActivityStop: Boolean = false,
    ): PlaybackLifecycleTransition {
        // PICO OS 6's SpatialStubActivity emits a transient onCreate->onStop->onStart bounce (~200ms) while
        // the stage transitions from life=create to life=foreground. Ignore Activity.onStop during the brief
        // stageEntering settle window (real composition disposal passes fromActivityStop=false).
        if (!visible && fromActivityStop && state.stageEntering) {
            return PlaybackLifecycleTransition(next = state)
        }
        val updated = if (visible) {
            state.copy(stageActive = true, stageVisible = true, stageExiting = false)
        } else {
            state.copy(stageVisible = false)
        }
        return apply(state, updated, inPlayerView, hasExtraPlayers)
    }

    /** True only when the app is visible in foreground AND a player is open and actively playing. */
    fun shouldRunKeepAlive(
        inPlayerView: Boolean,
        isPlaying: Boolean,
        isAppVisible: Boolean,
    ): Boolean = inPlayerView && isPlaying && isAppVisible

    private fun apply(
        prev: PlaybackLifecycleState,
        next: PlaybackLifecycleState,
        inPlayerView: Boolean,
        hasExtraPlayers: Boolean,
    ): PlaybackLifecycleTransition {
        val wasVisible = prev.isAppVisible
        val nowVisible = next.isAppVisible
        return PlaybackLifecycleTransition(
            next = next,
            pauseForBackground = wasVisible && !nowVisible && (inPlayerView || hasExtraPlayers),
            becameForeground = !wasVisible && nowVisible,
        )
    }
}

/**
 * Pure (Android-free) state machine preventing Android 12+ `ForegroundServiceDidNotStartInTimeException`.
 *
 * Android requires every `Context.startForegroundService()` to be followed by `Service.startForeground()`
 * even if `stopService()` is called before `onStartCommand()` runs; calling `stopService()` while a start
 * is in flight tears down the service prematurely and crashes the process. This coordinator defers stops
 * requested during `STARTING` until `onStartCommand()` has satisfied `startForeground()`.
 */
enum class KeepAliveServicePhase { IDLE, STARTING, RUNNING, STOPPING }

enum class KeepAliveServiceAction {
    NONE,
    CALL_START_FGS,
    UPDATE_NOTIFICATION,
    STOP_RUNNING_SERVICE,
    STOP_SELF_AFTER_START_FOREGROUND,
}

data class KeepAliveServiceState(
    val phase: KeepAliveServicePhase = KeepAliveServicePhase.IDLE,
    val desiredRunning: Boolean = false,
)

data class KeepAliveServiceTransition(
    val next: KeepAliveServiceState,
    val action: KeepAliveServiceAction,
)

object KeepAliveServiceLogic {
    fun onRequestStart(state: KeepAliveServiceState): KeepAliveServiceTransition = when (state.phase) {
        KeepAliveServicePhase.IDLE -> KeepAliveServiceTransition(
            next = KeepAliveServiceState(phase = KeepAliveServicePhase.STARTING, desiredRunning = true),
            action = KeepAliveServiceAction.CALL_START_FGS,
        )
        KeepAliveServicePhase.STARTING -> KeepAliveServiceTransition(
            next = state.copy(desiredRunning = true),
            action = KeepAliveServiceAction.NONE,
        )
        KeepAliveServicePhase.RUNNING -> KeepAliveServiceTransition(
            next = state.copy(desiredRunning = true),
            action = KeepAliveServiceAction.UPDATE_NOTIFICATION,
        )
        KeepAliveServicePhase.STOPPING -> KeepAliveServiceTransition(
            next = state.copy(desiredRunning = true),
            action = KeepAliveServiceAction.NONE,
        )
    }

    fun onRequestStop(state: KeepAliveServiceState): KeepAliveServiceTransition = when (state.phase) {
        KeepAliveServicePhase.IDLE -> KeepAliveServiceTransition(
            next = state.copy(desiredRunning = false),
            action = KeepAliveServiceAction.NONE,
        )
        // Critical: NEVER call stopService() while STARTING; let onStartCommand satisfy startForeground() first.
        KeepAliveServicePhase.STARTING -> KeepAliveServiceTransition(
            next = state.copy(desiredRunning = false),
            action = KeepAliveServiceAction.NONE,
        )
        KeepAliveServicePhase.RUNNING -> KeepAliveServiceTransition(
            next = KeepAliveServiceState(phase = KeepAliveServicePhase.STOPPING, desiredRunning = false),
            action = KeepAliveServiceAction.STOP_RUNNING_SERVICE,
        )
        KeepAliveServicePhase.STOPPING -> KeepAliveServiceTransition(
            next = state.copy(desiredRunning = false),
            action = KeepAliveServiceAction.NONE,
        )
    }

    fun onStartFgsFailed(state: KeepAliveServiceState): KeepAliveServiceTransition = KeepAliveServiceTransition(
        next = KeepAliveServiceState(phase = KeepAliveServicePhase.IDLE, desiredRunning = false),
        action = KeepAliveServiceAction.NONE,
    )

    /** Called inside Service.onStartCommand() right AFTER startForeground() succeeds. */
    fun onStartForegroundSucceeded(state: KeepAliveServiceState): KeepAliveServiceTransition =
        if (state.desiredRunning) {
            KeepAliveServiceTransition(
                next = KeepAliveServiceState(phase = KeepAliveServicePhase.RUNNING, desiredRunning = true),
                action = KeepAliveServiceAction.NONE,
            )
        } else {
            KeepAliveServiceTransition(
                next = KeepAliveServiceState(phase = KeepAliveServicePhase.STOPPING, desiredRunning = false),
                action = KeepAliveServiceAction.STOP_SELF_AFTER_START_FOREGROUND,
            )
        }

    fun onStartForegroundFailed(state: KeepAliveServiceState): KeepAliveServiceTransition = KeepAliveServiceTransition(
        next = KeepAliveServiceState(phase = KeepAliveServicePhase.IDLE, desiredRunning = false),
        action = KeepAliveServiceAction.STOP_SELF_AFTER_START_FOREGROUND,
    )

    fun onServiceDestroyed(state: KeepAliveServiceState): KeepAliveServiceTransition =
        if (state.desiredRunning) {
            KeepAliveServiceTransition(
                next = KeepAliveServiceState(phase = KeepAliveServicePhase.STARTING, desiredRunning = true),
                action = KeepAliveServiceAction.CALL_START_FGS,
            )
        } else {
            KeepAliveServiceTransition(
                next = KeepAliveServiceState(phase = KeepAliveServicePhase.IDLE, desiredRunning = false),
                action = KeepAliveServiceAction.NONE,
            )
        }
}
