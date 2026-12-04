package com.softify.shared

import com.softify.shared.audio.AudioEngineState
import com.softify.shared.audio.AudioPlayerEngine
import com.softify.shared.audio.CamelotKey
import com.softify.shared.audio.CamelotMode
import com.softify.shared.audio.CrossmixAnalysis
import com.softify.shared.audio.CrossmixDirector
import com.softify.shared.audio.CrossmixPhase
import com.softify.shared.audio.CrossmixPlanner
import com.softify.shared.audio.CrossmixStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeAudioPlayerEngine : AudioPlayerEngine {
    override val state: StateFlow<AudioEngineState> = MutableStateFlow(AudioEngineState())
    var lastVolume: Float = 1.0f
    var lastGain: Float = 1.0f
    var lastSpeed: Float = 1.0f
    var paused: Boolean = false

    override fun playUri(uri: String, headers: Map<String, String>) {}
    override fun pause() { paused = true }
    override fun resume() { paused = false }
    override fun seekTo(positionMs: Long) {}
    override fun stop() {}
    override fun setVolume(volume: Float) { lastVolume = volume }
    override fun crossfadeGain(gain: Float) {
        lastGain = gain
        super.crossfadeGain(gain)
    }
    override fun setPlaybackSpeed(speed: Float) { lastSpeed = speed }
    override fun release() {}
}

class CrossmixEngineTest {

    @Test
    fun camelotWheelDistanceHandlesWrapAroundAndModeChange() {
        val k12a = CamelotKey.parse("12A")!!
        val k1a = CamelotKey.parse("1a")!!
        val k12b = CamelotKey(12, CamelotMode.B)

        assertEquals(0, k12a.distanceTo(k12a))
        assertEquals(1, k12a.distanceTo(k1a))
        assertEquals(1, k12a.distanceTo(k12b))
        assertEquals(2, k1a.distanceTo(k12b))
    }

    @Test
    fun tempoFactorRespectsDeadzoneAndHalfDoubleTime() {
        // Within 0.3% deadzone -> 1.0f
        assertEquals(1.0f, CrossmixPlanner.computeTempoFactor(120.0, 120.3))
        assertEquals(1.0f, CrossmixPlanner.computeTempoFactor(120.0, 119.7))

        // Outside 0.3% deadzone -> exact ratio
        val factor = CrossmixPlanner.computeTempoFactor(126.0, 120.0)
        assertTrue(abs(factor - 1.05f) < 0.001f, "Expected ~1.05f, got $factor")

        // Half/double time match -> 1.0f
        assertEquals(1.0f, CrossmixPlanner.computeTempoFactor(120.0, 60.0))
        assertEquals(1.0f, CrossmixPlanner.computeTempoFactor(60.0, 120.0))
    }

    @Test
    fun plannerSelectsBarAlignedExitAndLanding() {
        val outDuration = 180_000L
        val inDuration = 180_000L
        val outBeats = CrossmixAnalysis.generateBeatGrid(outDuration, 120.0)
        val inBeats = CrossmixAnalysis.generateBeatGrid(inDuration, 124.0)

        val outgoing = CrossmixAnalysis(
            trackId = "out",
            durationMs = outDuration,
            bpm = 120.0,
            beatGridMs = outBeats,
            camelotKey = CamelotKey(8, CamelotMode.A),
            energyCurve = listOf(0.8f, 0.9f, 0.7f, 0.2f),
        )
        val incoming = CrossmixAnalysis(
            trackId = "in",
            durationMs = inDuration,
            bpm = 124.0,
            beatGridMs = inBeats,
            camelotKey = CamelotKey(9, CamelotMode.A),
            energyCurve = listOf(0.2f, 0.5f, 0.8f, 0.7f),
        )

        val plan = CrossmixPlanner.planTransition(outgoing, incoming, CrossmixStyle.SMOOTH_BLEND)
        assertEquals(CrossmixStyle.SMOOTH_BLEND, plan.style)
        assertEquals(1, plan.harmonicDistance)
        assertTrue(plan.outgoingExitMs in outgoing.barPositionsMs())
        assertTrue(plan.incomingLandingMs in incoming.barPositionsMs())
        assertTrue(plan.tempoFactor < 1.0f)
    }

    @Test
    fun directorManagesCrossfadeStateMachineAndTapeStop() {
        val outBeats = CrossmixAnalysis.generateBeatGrid(120_000L, 120.0)
        val inBeats = CrossmixAnalysis.generateBeatGrid(120_000L, 125.0)
        val outgoing = CrossmixAnalysis("out", 120_000L, 120.0, outBeats)
        val incoming = CrossmixAnalysis("in", 120_000L, 125.0, inBeats)

        val plan = CrossmixPlanner.planTransition(outgoing, incoming, CrossmixStyle.SMOOTH_BLEND, barsOverride = 4)
        val outDeck = FakeAudioPlayerEngine()
        val inDeck = FakeAudioPlayerEngine()
        val director = CrossmixDirector()

        assertEquals(CrossmixPhase.IDLE, director.state.value.phase)

        director.arm(plan, outDeck, inDeck, outgoing, incoming)
        assertEquals(CrossmixPhase.ARMED, director.state.value.phase)
        assertEquals(plan.tempoFactor, inDeck.lastSpeed)

        // Before exit: remains ARMED
        director.tick(plan.outgoingExitMs - 500L, plan.incomingLandingMs)
        assertEquals(CrossmixPhase.ARMED, director.state.value.phase)

        // Midpoint: CROSSFADING & beat-locked when aligned
        val halfDur = plan.transitionDurationMs / 2L
        val alignedInPos = plan.incomingLandingMs + (halfDur / plan.tempoFactor).toLong()
        director.tick(plan.outgoingExitMs + halfDur, alignedInPos)
        assertEquals(CrossmixPhase.CROSSFADING, director.state.value.phase)
        assertTrue(director.state.value.isBeatLocked)
        assertTrue(outDeck.lastGain < 0.8f && inDeck.lastGain > 0.5f)

        // End: COMPLETED
        director.tick(plan.outgoingExitMs + plan.transitionDurationMs, plan.incomingLandingMs + plan.transitionDurationMs)
        assertEquals(CrossmixPhase.COMPLETED, director.state.value.phase)
        assertTrue(outDeck.paused)
        assertEquals(1.0f, inDeck.lastGain)
        assertEquals(1.0f, inDeck.lastSpeed)

        // Tape stop slows outgoing deck
        val tapePlan = CrossmixPlanner.planTransition(outgoing, incoming, CrossmixStyle.TAPE_STOP)
        director.arm(tapePlan, outDeck, inDeck, outgoing, incoming)
        director.tick(tapePlan.outgoingExitMs + tapePlan.transitionDurationMs / 2L, tapePlan.incomingLandingMs)
        assertTrue(outDeck.lastSpeed < 0.7f)
        assertFalse(director.state.value.isBeatLocked)
    }
}
