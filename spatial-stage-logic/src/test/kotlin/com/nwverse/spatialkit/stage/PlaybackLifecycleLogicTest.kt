package com.nwverse.spatialkit.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLifecycleLogicTest {

    @Test
    fun `backgrounding main window pauses active or buffering player and stops keep-alive`() {
        val s0 = PlaybackLifecycleState(mainVisible = true)
        assertTrue(PlaybackLifecycleLogic.shouldRunKeepAlive(inPlayerView = true, isPlaying = true, isAppVisible = s0.isAppVisible))

        val t1 = PlaybackLifecycleLogic.onMainWindowVisibilityChanged(s0, visible = false, inPlayerView = true)
        assertFalse(t1.next.isAppVisible)
        assertTrue(t1.pauseForBackground)
        assertFalse(t1.becameForeground)
        assertFalse(PlaybackLifecycleLogic.shouldRunKeepAlive(inPlayerView = true, isPlaying = true, isAppVisible = t1.next.isAppVisible))

        // Returning to foreground marks becameForeground without re-triggering background pause.
        val t2 = PlaybackLifecycleLogic.onMainWindowVisibilityChanged(t1.next, visible = true, inPlayerView = true)
        assertTrue(t2.next.isAppVisible)
        assertFalse(t2.pauseForBackground)
        assertTrue(t2.becameForeground)
    }

    @Test
    fun `entering and switching cinema stage never falsely pauses playback`() {
        val s0 = PlaybackLifecycleState(mainVisible = true)
        // Enter stage: stageEntering shields main window's transient onStop.
        val tEnter = PlaybackLifecycleLogic.onCinemaStageEntering(s0, entering = true, inPlayerView = true)
        assertFalse(tEnter.pauseForBackground)
        val tMainStop = PlaybackLifecycleLogic.onMainWindowVisibilityChanged(tEnter.next, visible = false, inPlayerView = true)
        assertFalse("entering cinema must not pause", tMainStop.pauseForBackground)
        assertTrue(tMainStop.next.isAppVisible)

        val tStageStart = PlaybackLifecycleLogic.onCinemaStageVisibilityChanged(tMainStop.next, visible = true, inPlayerView = true)
        assertFalse(tStageStart.pauseForBackground)
        assertTrue(tStageStart.next.stageVisible)
        // PICO OS 6 SpatialStubActivity emits a transient onStop during initial life=create->foreground:
        // Activity.onStop during stageEntering must be ignored so settle does not falsely pause.
        assertTrue(tStageStart.next.stageEntering)
        val tInitBounceStop = PlaybackLifecycleLogic.onCinemaStageVisibilityChanged(
            tStageStart.next,
            visible = false,
            inPlayerView = true,
            fromActivityStop = true,
        )
        assertFalse("initial stage create bounce must not pause", tInitBounceStop.pauseForBackground)
        assertTrue("stageVisible stays true across create bounce", tInitBounceStop.next.stageVisible)
        val tSettled = PlaybackLifecycleLogic.onCinemaStageEntering(tInitBounceStop.next, entering = false, inPlayerView = true)
        assertFalse("settling after create bounce must not pause", tSettled.pauseForBackground)
        assertFalse(tSettled.next.stageEntering)

        // Switching dark theater <-> passthrough sets stageEntering while closing/reopening stage.
        val tSwitchStart = PlaybackLifecycleLogic.onCinemaStageEntering(tSettled.next, entering = true, inPlayerView = true)
        val tOldStageStop = PlaybackLifecycleLogic.onCinemaStageVisibilityChanged(tSwitchStart.next, visible = false, inPlayerView = true)
        assertFalse("cinema env switch must not pause", tOldStageStop.pauseForBackground)
        val tNewStageStart = PlaybackLifecycleLogic.onCinemaStageVisibilityChanged(tOldStageStop.next, visible = true, inPlayerView = true)
        val tNewSettled = PlaybackLifecycleLogic.onCinemaStageEntering(tNewStageStart.next, entering = false, inPlayerView = true)
        assertFalse(tNewSettled.pauseForBackground)

        // Leaving cinema directly to Home / another Full-Space app MUST pause!
        val tHome = PlaybackLifecycleLogic.onCinemaStageVisibilityChanged(tNewSettled.next, visible = false, inPlayerView = true)
        assertFalse(tHome.next.isAppVisible)
        assertTrue("leaving cinema to Home must pause", tHome.pauseForBackground)
    }

    @Test
    fun `refused stage entry after main window stopped still pauses cleanly`() {
        val s0 = PlaybackLifecycleState(mainVisible = false, stageEntering = true)
        val tRefused = PlaybackLifecycleLogic.onCinemaStageEntering(s0, entering = false, inPlayerView = true)
        assertFalse(tRefused.next.isAppVisible)
        assertTrue(tRefused.pauseForBackground)
    }

    @Test
    fun `extra player windows pause when app goes to background even from browse screen`() {
        val s0 = PlaybackLifecycleState(mainVisible = true)
        val t = PlaybackLifecycleLogic.onMainWindowVisibilityChanged(
            s0,
            visible = false,
            inPlayerView = false,
            hasExtraPlayers = true,
        )
        assertTrue(t.pauseForBackground)
    }

    @Test
    fun `keep-alive service runs only when open, playing, and visible`() {
        assertTrue(PlaybackLifecycleLogic.shouldRunKeepAlive(inPlayerView = true, isPlaying = true, isAppVisible = true))
        assertFalse(PlaybackLifecycleLogic.shouldRunKeepAlive(inPlayerView = true, isPlaying = false, isAppVisible = true))
        assertFalse(PlaybackLifecycleLogic.shouldRunKeepAlive(inPlayerView = true, isPlaying = true, isAppVisible = false))
        assertFalse(PlaybackLifecycleLogic.shouldRunKeepAlive(inPlayerView = false, isPlaying = true, isAppVisible = true))
    }

    @Test
    fun `backgrounding cinema stage via Home pauses even if hidden main activity stays started`() {
        val sCinema = PlaybackLifecycleState(mainVisible = true, stageActive = true, stageVisible = true)
        val tStageStop = PlaybackLifecycleLogic.onCinemaStageVisibilityChanged(sCinema, visible = false, inPlayerView = true)
        assertFalse(tStageStop.next.isAppVisible)
        assertTrue("stopping cinema stage while stageActive must pause even if mainVisible=true", tStageStop.pauseForBackground)
    }

    @Test
    fun `exiting cinema stage back to main window never falsely pauses`() {
        val sCinema = PlaybackLifecycleState(mainVisible = false, stageActive = true, stageVisible = true)
        val tExit = PlaybackLifecycleLogic.onCinemaStageExiting(sCinema, exiting = true, inPlayerView = true)
        assertFalse(tExit.pauseForBackground)
        val tStageDispose = PlaybackLifecycleLogic.onCinemaStageVisibilityChanged(tExit.next, visible = false, inPlayerView = true)
        assertFalse("stage dispose during exitVrStage must not pause", tStageDispose.pauseForBackground)
        assertTrue(tStageDispose.next.isAppVisible)

        val tMainReturn = PlaybackLifecycleLogic.onMainWindowVisibilityChanged(tStageDispose.next, visible = true, inPlayerView = true)
        assertFalse(tMainReturn.pauseForBackground)
        assertFalse("main return clears stageExiting", tMainReturn.next.stageExiting)
        assertTrue(tMainReturn.next.isAppVisible)
    }

    @Test
    fun `exiting cinema stage still pauses if main window never returns`() {
        val sCinema = PlaybackLifecycleState(mainVisible = false, stageActive = true, stageVisible = true)
        val tExit = PlaybackLifecycleLogic.onCinemaStageExiting(sCinema, exiting = true, inPlayerView = true)
        val tStageDispose = PlaybackLifecycleLogic.onCinemaStageVisibilityChanged(tExit.next, visible = false, inPlayerView = true)
        val tTimeout = PlaybackLifecycleLogic.onCinemaStageExiting(tStageDispose.next, exiting = false, inPlayerView = true)
        assertFalse(tTimeout.next.isAppVisible)
        assertTrue("timeout without main window returning must pause", tTimeout.pauseForBackground)
    }

    @Test
    fun `keep-alive stop while starting defers stop until startForeground succeeds`() {
        val s0 = KeepAliveServiceState()
        val tStart = KeepAliveServiceLogic.onRequestStart(s0)
        assertEquals(KeepAliveServicePhase.STARTING, tStart.next.phase)
        assertEquals(KeepAliveServiceAction.CALL_START_FGS, tStart.action)

        // Rapid stop before onStartCommand runs MUST NOT issue stopService()!
        val tStop = KeepAliveServiceLogic.onRequestStop(tStart.next)
        assertEquals(KeepAliveServicePhase.STARTING, tStop.next.phase)
        assertFalse(tStop.next.desiredRunning)
        assertEquals(KeepAliveServiceAction.NONE, tStop.action)

        // Once onStartCommand runs startForeground(), it immediately stops self cleanly.
        val tStarted = KeepAliveServiceLogic.onStartForegroundSucceeded(tStop.next)
        assertEquals(KeepAliveServicePhase.STOPPING, tStarted.next.phase)
        assertEquals(KeepAliveServiceAction.STOP_SELF_AFTER_START_FOREGROUND, tStarted.action)

        val tDestroyed = KeepAliveServiceLogic.onServiceDestroyed(tStarted.next)
        assertEquals(KeepAliveServicePhase.IDLE, tDestroyed.next.phase)
        assertEquals(KeepAliveServiceAction.NONE, tDestroyed.action)
    }

    @Test
    fun `keep-alive restart during stopping relaunches cleanly on destroy`() {
        val sRunning = KeepAliveServiceState(phase = KeepAliveServicePhase.RUNNING, desiredRunning = true)
        val tStop = KeepAliveServiceLogic.onRequestStop(sRunning)
        assertEquals(KeepAliveServicePhase.STOPPING, tStop.next.phase)
        assertEquals(KeepAliveServiceAction.STOP_RUNNING_SERVICE, tStop.action)

        val tReStart = KeepAliveServiceLogic.onRequestStart(tStop.next)
        assertEquals(KeepAliveServicePhase.STOPPING, tReStart.next.phase)
        assertTrue(tReStart.next.desiredRunning)
        assertEquals(KeepAliveServiceAction.NONE, tReStart.action)

        val tDestroyed = KeepAliveServiceLogic.onServiceDestroyed(tReStart.next)
        assertEquals(KeepAliveServicePhase.STARTING, tDestroyed.next.phase)
        assertEquals(KeepAliveServiceAction.CALL_START_FGS, tDestroyed.action)
    }
}
