package com.softify.shared.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin

enum class CrossmixMode(val label: String) {
    OFF("Off"),
    AUTO_CROSSFADE("Auto"),
    MANUAL_CROSSFADE("Manual"),
    CROSSMIX("Crossmix"),
}

enum class CrossmixLength(val label: String, val seconds: Float) {
    SHORT("Short", 4f),
    MEDIUM("Medium", 8f),
    LONG("Long", 12f),
}

enum class CrossmixTempoMatch(val label: String) {
    OFF("Off"),
    GENTLE("Gentle"),
    FULL("Full"),
}

enum class CrossmixStyle(
    val displayName: String,
    val defaultBars: Int,
    val supportsTempoMatch: Boolean,
) {
    SMOOTH_BLEND("Smooth Blend", defaultBars = 8, supportsTempoMatch = true),
    BASS_SWAP("Bass Swap", defaultBars = 8, supportsTempoMatch = true),
    ECHO_OUT("Echo Out", defaultBars = 4, supportsTempoMatch = true),
    TAPE_STOP("Tape Stop", defaultBars = 2, supportsTempoMatch = false),
    QUICK_CUT("Quick Cut", defaultBars = 1, supportsTempoMatch = false),
    VOCAL_YIELD("Vocal Yield", defaultBars = 6, supportsTempoMatch = true),
}

enum class CamelotMode {
    A, // Minor
    B, // Major
}

data class CamelotKey(
    val number: Int,
    val mode: CamelotMode,
) {
    init {
        require(number in 1..12) { "Camelot number must be in 1..12, got $number" }
    }

    /**
     * Computes harmonic distance on the Camelot Wheel:
     * - 0: exact match
     * - 1: adjacent hour (+/-1) in same mode, or relative major/minor (same number, A <-> B)
     * - higher: circular wheel steps + mode change penalty
     */
    fun distanceTo(other: CamelotKey): Int {
        val rawDiff = abs(number - other.number)
        val circularDiff = min(rawDiff, 12 - rawDiff)
        val modePenalty = if (mode == other.mode) 0 else 1
        return circularDiff + modePenalty
    }

    override fun toString(): String = "$number${mode.name}"

    companion object {
        fun parse(raw: String): CamelotKey? {
            val trimmed = raw.trim().uppercase()
            if (trimmed.length < 2) return null
            val modeChar = trimmed.last()
            val mode = when (modeChar) {
                'A' -> CamelotMode.A
                'B' -> CamelotMode.B
                else -> return null
            }
            val number = trimmed.dropLast(1).toIntOrNull() ?: return null
            if (number !in 1..12) return null
            return CamelotKey(number, mode)
        }
    }
}

data class CrossmixAnalysis(
    val trackId: String = "",
    val durationMs: Long,
    val bpm: Double,
    val beatGridMs: List<Long> = emptyList(),
    val camelotKey: CamelotKey? = null,
    val energyCurve: List<Float> = emptyList(),
    val vocalCurve: List<Float> = emptyList(),
    val beatsPerBar: Int = 4,
) {
    val beatDurationMs: Double
        get() = if (bpm > 0.0) 60_000.0 / bpm else 500.0

    val barDurationMs: Double
        get() = beatDurationMs * beatsPerBar.coerceAtLeast(1)

    fun barPositionsMs(): List<Long> {
        if (beatGridMs.isEmpty()) return emptyList()
        val step = beatsPerBar.coerceAtLeast(1)
        return beatGridMs.filterIndexed { index, _ -> index % step == 0 }
    }

    fun energyAt(positionMs: Long): Float = sampleCurve(energyCurve, positionMs, default = 0.5f)

    fun vocalAt(positionMs: Long): Float = sampleCurve(vocalCurve, positionMs, default = 0.0f)

    fun nearestBeatMs(positionMs: Long): Long? {
        if (beatGridMs.isEmpty()) return null
        var best = beatGridMs[0]
        var bestDist = abs(best - positionMs)
        for (i in 1 until beatGridMs.size) {
            val dist = abs(beatGridMs[i] - positionMs)
            if (dist < bestDist) {
                best = beatGridMs[i]
                bestDist = dist
            } else if (beatGridMs[i] > positionMs) {
                break
            }
        }
        return best
    }

    private fun sampleCurve(curve: List<Float>, positionMs: Long, default: Float): Float {
        if (curve.isEmpty() || durationMs <= 0L) return default
        if (curve.size == 1) return curve[0].coerceIn(0f, 1f)
        val norm = (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)
        val scaled = norm * (curve.size - 1)
        val low = scaled.toInt().coerceIn(0, curve.lastIndex)
        val high = (low + 1).coerceIn(0, curve.lastIndex)
        val frac = (scaled - low).toFloat()
        return (curve[low] * (1f - frac) + curve[high] * frac).coerceIn(0f, 1f)
    }

    companion object {
        fun generateBeatGrid(
            durationMs: Long,
            bpm: Double,
            downbeatOffsetMs: Long = 0L,
        ): List<Long> {
            if (durationMs <= 0L || bpm <= 0.0) return emptyList()
            val beatMs = 60_000.0 / bpm
            val beats = mutableListOf<Long>()
            var t = downbeatOffsetMs.coerceAtLeast(0L).toDouble()
            while (t <= durationMs.toDouble()) {
                beats.add(t.roundToLong())
                t += beatMs
            }
            return beats
        }
    }
}

data class CrossmixPlan(
    val outgoingExitMs: Long,
    val incomingLandingMs: Long,
    val transitionDurationMs: Long,
    val bars: Int,
    val tempoFactor: Float,
    val harmonicDistance: Int,
    val style: CrossmixStyle,
    val score: Float,
    val outgoingScore: Float,
    val incomingScore: Float,
)

object CrossmixPlanner {
    /**
     * 0.3% tempo deadzone: if the required speed ratio is within +/-0.3% of 1.0,
     * no pitch/tempo adjustment is applied.
     */
    const val TEMPO_DEADZONE_RATIO: Double = 0.003

    /**
     * Maximum pitch shift ratio (+/-15%) allowed for automatic beat matching.
     */
    const val MAX_TEMPO_SHIFT_RATIO: Double = 0.15

    fun computeTempoFactor(
        outgoingBpm: Double,
        incomingBpm: Double,
        maxPitchShift: Double = MAX_TEMPO_SHIFT_RATIO,
    ): Float {
        if (outgoingBpm <= 0.0 || incomingBpm <= 0.0) return 1.0f

        // Evaluate direct, half-time, and double-time BPM matches
        val candidates = listOf(incomingBpm, incomingBpm * 2.0, incomingBpm / 2.0)
        val bestBpm = candidates.minByOrNull { abs(outgoingBpm / it - 1.0) } ?: incomingBpm
        val ratio = outgoingBpm / bestBpm

        if (abs(ratio - 1.0) <= TEMPO_DEADZONE_RATIO) return 1.0f
        if (abs(ratio - 1.0) > maxPitchShift) return 1.0f
        return ratio.toFloat()
    }

    fun scoreOutgoingExit(
        analysis: CrossmixAnalysis,
        exitMs: Long,
        style: CrossmixStyle,
        barIndex: Int = 0,
    ): Float {
        if (analysis.durationMs <= 0L) return 0f
        val progress = (exitMs.toDouble() / analysis.durationMs.toDouble()).coerceIn(0.0, 1.0)

        // Prefer exits in the final 40% of the track (60%..95%), peaking around 80%..90%
        val positionScore = when {
            progress < 0.50 -> 0.1f
            progress <= 0.95 -> {
                val distFromIdeal = abs(progress - 0.85)
                (1.0 - (distFromIdeal / 0.35)).toFloat().coerceIn(0.2f, 1.0f)
            }
            else -> 0.15f
        }

        // Prefer lower energy on exit for smooth/echo transitions; higher energy acceptable for quick cut
        val energy = analysis.energyAt(exitMs)
        val energyScore = if (style == CrossmixStyle.QUICK_CUT) {
            0.5f + 0.5f * energy
        } else {
            1.0f - 0.6f * energy
        }

        // Penalize vocal presence on exit, especially for VOCAL_YIELD
        val vocal = analysis.vocalAt(exitMs)
        val vocalPenalty = if (style == CrossmixStyle.VOCAL_YIELD) vocal * 0.6f else vocal * 0.3f

        // Phrase alignment bonus (4-bar / 8-bar boundaries)
        val phraseBonus = when {
            barIndex % 8 == 0 -> 0.20f
            barIndex % 4 == 0 -> 0.10f
            else -> 0.0f
        }

        return (positionScore * 0.45f + energyScore * 0.35f + phraseBonus - vocalPenalty).coerceIn(0f, 1.2f)
    }

    fun scoreIncomingLanding(
        analysis: CrossmixAnalysis,
        landingMs: Long,
        style: CrossmixStyle,
        barIndex: Int = 0,
    ): Float {
        if (analysis.durationMs <= 0L) return 0f
        val progress = (landingMs.toDouble() / analysis.durationMs.toDouble()).coerceIn(0.0, 1.0)

        // Prefer landings in the first 30% of the incoming track
        val positionScore = when {
            progress <= 0.30 -> (1.0 - (progress / 0.35)).toFloat().coerceIn(0.25f, 1.0f)
            else -> 0.1f
        }

        // Prefer clean/moderate intro energy
        val energy = analysis.energyAt(landingMs)
        val energyScore = if (style == CrossmixStyle.QUICK_CUT) {
            0.4f + 0.6f * energy
        } else {
            1.0f - abs(energy - 0.35f)
        }.coerceIn(0f, 1f)

        val vocal = analysis.vocalAt(landingMs)
        val vocalPenalty = if (style == CrossmixStyle.VOCAL_YIELD) vocal * 0.45f else vocal * 0.25f

        val phraseBonus = when {
            barIndex % 8 == 0 -> 0.20f
            barIndex % 4 == 0 -> 0.10f
            else -> 0.0f
        }

        return (positionScore * 0.45f + energyScore * 0.35f + phraseBonus - vocalPenalty).coerceIn(0f, 1.2f)
    }

    fun planTransition(
        outgoing: CrossmixAnalysis,
        incoming: CrossmixAnalysis,
        style: CrossmixStyle = CrossmixStyle.SMOOTH_BLEND,
        barsOverride: Int? = null,
    ): CrossmixPlan {
        val bars = (barsOverride ?: style.defaultBars).coerceAtLeast(1)
        val transitionDurationMs = (outgoing.barDurationMs * bars).roundToLong().coerceAtLeast(500L)

        val outgoingBars = outgoing.barPositionsMs().ifEmpty {
            listOf((outgoing.durationMs * 0.80).roundToLong().coerceAtLeast(0L))
        }
        val incomingBars = incoming.barPositionsMs().ifEmpty {
            listOf(0L)
        }

        // Filter candidate exits so there is room for transitionDurationMs before track end
        val maxExitMs = (outgoing.durationMs - (transitionDurationMs / 2)).coerceAtLeast(0L)
        val validExits = outgoingBars.withIndex().filter { it.value <= maxExitMs }
            .ifEmpty { listOf(IndexedValue(outgoingBars.lastIndex, outgoingBars.last())) }

        val bestExit = validExits.maxByOrNull { (idx, ms) ->
            scoreOutgoingExit(outgoing, ms, style, idx)
        }!!

        val validLandings = incomingBars.withIndex().filter {
            it.value <= (incoming.durationMs * 0.40).roundToLong()
        }.ifEmpty { listOf(IndexedValue(0, incomingBars.first())) }

        val bestLanding = validLandings.maxByOrNull { (idx, ms) ->
            scoreIncomingLanding(incoming, ms, style, idx)
        }!!

        val outScore = scoreOutgoingExit(outgoing, bestExit.value, style, bestExit.index)
        val inScore = scoreIncomingLanding(incoming, bestLanding.value, style, bestLanding.index)

        val harmonicDistance = if (outgoing.camelotKey != null && incoming.camelotKey != null) {
            outgoing.camelotKey.distanceTo(incoming.camelotKey)
        } else {
            0
        }
        val harmonicBonus = when (harmonicDistance) {
            0 -> 0.20f
            1 -> 0.12f
            2 -> 0.04f
            else -> -0.05f * (harmonicDistance - 2)
        }

        val tempoFactor = if (style.supportsTempoMatch) {
            computeTempoFactor(outgoing.bpm, incoming.bpm)
        } else {
            1.0f
        }

        val totalScore = (outScore * 0.5f + inScore * 0.5f + harmonicBonus).coerceIn(0f, 1.5f)

        return CrossmixPlan(
            outgoingExitMs = bestExit.value,
            incomingLandingMs = bestLanding.value,
            transitionDurationMs = transitionDurationMs,
            bars = bars,
            tempoFactor = tempoFactor,
            harmonicDistance = harmonicDistance,
            style = style,
            score = totalScore,
            outgoingScore = outScore,
            incomingScore = inScore,
        )
    }
}

enum class CrossmixPhase {
    IDLE,
    ARMED,
    CROSSFADING,
    COMPLETED,
    CANCELLED,
}

data class CrossmixDirectorState(
    val phase: CrossmixPhase = CrossmixPhase.IDLE,
    val plan: CrossmixPlan? = null,
    val progress: Float = 0f,
    val outgoingGain: Float = 1f,
    val incomingGain: Float = 0f,
    val outgoingSpeed: Float = 1f,
    val incomingSpeed: Float = 1f,
    val beatLockErrorMs: Long = 0L,
    val isBeatLocked: Boolean = false,
)

class CrossmixDirector(
    private val beatLockToleranceMs: Long = 20L,
) {
    private val _state = MutableStateFlow(CrossmixDirectorState())
    val state: StateFlow<CrossmixDirectorState> = _state.asStateFlow()

    private var outgoingDeck: AudioPlayerEngine? = null
    private var incomingDeck: AudioPlayerEngine? = null
    private var outgoingAnalysis: CrossmixAnalysis? = null
    private var incomingAnalysis: CrossmixAnalysis? = null

    fun arm(
        plan: CrossmixPlan,
        outgoingDeck: AudioPlayerEngine,
        incomingDeck: AudioPlayerEngine,
        outgoingAnalysis: CrossmixAnalysis? = null,
        incomingAnalysis: CrossmixAnalysis? = null,
    ) {
        this.outgoingDeck = outgoingDeck
        this.incomingDeck = incomingDeck
        this.outgoingAnalysis = outgoingAnalysis
        this.incomingAnalysis = incomingAnalysis

        outgoingDeck.crossfadeGain(1.0f)
        outgoingDeck.setPlaybackSpeed(1.0f)

        incomingDeck.crossfadeGain(0.0f)
        incomingDeck.setPlaybackSpeed(plan.tempoFactor)

        _state.value = CrossmixDirectorState(
            phase = CrossmixPhase.ARMED,
            plan = plan,
            progress = 0f,
            outgoingGain = 1f,
            incomingGain = 0f,
            outgoingSpeed = 1f,
            incomingSpeed = plan.tempoFactor,
            beatLockErrorMs = 0L,
            isBeatLocked = false,
        )
    }

    fun tick(outgoingPositionMs: Long, incomingPositionMs: Long) {
        val current = _state.value
        val plan = current.plan ?: return
        if (current.phase != CrossmixPhase.ARMED && current.phase != CrossmixPhase.CROSSFADING) return

        if (outgoingPositionMs < plan.outgoingExitMs) {
            return
        }

        val elapsedMs = (outgoingPositionMs - plan.outgoingExitMs).coerceAtLeast(0L)
        val rawProgress = (elapsedMs.toFloat() / plan.transitionDurationMs.coerceAtLeast(1L).toFloat())
            .coerceIn(0f, 1f)

        val (outGain, inGain) = evaluateGains(plan.style, rawProgress)
        val (beatErrorMs, beatLocked, beatNudge) = evaluateBeatLock(
            plan = plan,
            outgoingPositionMs = outgoingPositionMs,
            incomingPositionMs = incomingPositionMs,
        )
        val (outSpeed, inSpeed) = evaluateSpeeds(plan, rawProgress, beatNudge)

        outgoingDeck?.crossfadeGain(outGain)
        outgoingDeck?.setPlaybackSpeed(outSpeed)
        incomingDeck?.crossfadeGain(inGain)
        incomingDeck?.setPlaybackSpeed(inSpeed)

        val nextPhase = if (rawProgress >= 1.0f) CrossmixPhase.COMPLETED else CrossmixPhase.CROSSFADING
        if (nextPhase == CrossmixPhase.COMPLETED) {
            outgoingDeck?.pause()
            incomingDeck?.crossfadeGain(1.0f)
            incomingDeck?.setPlaybackSpeed(1.0f)
        }

        _state.value = current.copy(
            phase = nextPhase,
            progress = rawProgress,
            outgoingGain = outGain,
            incomingGain = inGain,
            outgoingSpeed = outSpeed,
            incomingSpeed = inSpeed,
            beatLockErrorMs = beatErrorMs,
            isBeatLocked = beatLocked,
        )
    }

    fun cancel() {
        val current = _state.value
        if (current.phase == CrossmixPhase.IDLE || current.phase == CrossmixPhase.COMPLETED) return

        outgoingDeck?.crossfadeGain(1.0f)
        outgoingDeck?.setPlaybackSpeed(1.0f)
        incomingDeck?.crossfadeGain(0.0f)
        incomingDeck?.setPlaybackSpeed(1.0f)

        _state.value = current.copy(
            phase = CrossmixPhase.CANCELLED,
            outgoingGain = 1f,
            incomingGain = 0f,
            outgoingSpeed = 1f,
            incomingSpeed = 1f,
            isBeatLocked = false,
        )
    }

    fun reset() {
        outgoingDeck = null
        incomingDeck = null
        outgoingAnalysis = null
        incomingAnalysis = null
        _state.value = CrossmixDirectorState()
    }

    internal fun evaluateGains(style: CrossmixStyle, progress: Float): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val halfPi = (PI / 2.0)
        return when (style) {
            CrossmixStyle.SMOOTH_BLEND -> {
                val outG = cos(p * halfPi).toFloat().coerceIn(0f, 1f)
                val inG = sin(p * halfPi).toFloat().coerceIn(0f, 1f)
                outG to inG
            }
            CrossmixStyle.BASS_SWAP -> {
                // Hold outgoing slightly higher before midpoint swap, then hand off cleanly
                val outG = if (p < 0.5f) 1f - 0.35f * (p / 0.5f) else (0.65f * (1f - (p - 0.5f) / 0.5f))
                val inG = if (p < 0.5f) 0.45f * (p / 0.5f) else 0.45f + 0.55f * ((p - 0.5f) / 0.5f)
                outG.coerceIn(0f, 1f) to inG.coerceIn(0f, 1f)
            }
            CrossmixStyle.ECHO_OUT -> {
                val outG = (1f - p).toDouble().pow(1.8).toFloat().coerceIn(0f, 1f)
                val inG = sin(min(1f, p * 1.15f) * halfPi).toFloat().coerceIn(0f, 1f)
                outG to inG
            }
            CrossmixStyle.TAPE_STOP -> {
                val outG = if (p < 0.65f) 1f - 0.3f * (p / 0.65f) else (0.7f * (1f - (p - 0.65f) / 0.35f))
                val inG = if (p < 0.40f) 0f else ((p - 0.40f) / 0.60f)
                outG.coerceIn(0f, 1f) to inG.coerceIn(0f, 1f)
            }
            CrossmixStyle.QUICK_CUT -> {
                val outG = if (p < 0.45f) 1f else if (p > 0.55f) 0f else 1f - (p - 0.45f) / 0.10f
                val inG = if (p < 0.45f) 0f else if (p > 0.55f) 1f else (p - 0.45f) / 0.10f
                outG.coerceIn(0f, 1f) to inG.coerceIn(0f, 1f)
            }
            CrossmixStyle.VOCAL_YIELD -> {
                val outG = (1f - p).toDouble().pow(1.5).toFloat().coerceIn(0f, 1f)
                val inG = sin(p * halfPi).toFloat().coerceIn(0f, 1f)
                outG to inG
            }
        }
    }

    internal fun evaluateSpeeds(
        plan: CrossmixPlan,
        progress: Float,
        beatNudge: Float,
    ): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val outSpeed = if (plan.style == CrossmixStyle.TAPE_STOP) {
            (1.0f - 0.75f * p).coerceIn(0.25f, 1.0f)
        } else {
            1.0f
        }

        val baseInSpeed = if (plan.style.supportsTempoMatch) {
            // Ramp incoming tempo from tempoFactor back to 1.0f in the second half of transition
            if (p <= 0.5f) {
                plan.tempoFactor
            } else {
                val ramp = (p - 0.5f) / 0.5f
                plan.tempoFactor + (1.0f - plan.tempoFactor) * ramp
            }
        } else {
            1.0f
        }

        val inSpeed = (baseInSpeed + beatNudge).coerceIn(0.80f, 1.25f)
        return outSpeed to inSpeed
    }

    private fun evaluateBeatLock(
        plan: CrossmixPlan,
        outgoingPositionMs: Long,
        incomingPositionMs: Long,
    ): Triple<Long, Boolean, Float> {
        if (!plan.style.supportsTempoMatch) {
            return Triple(0L, false, 0f)
        }

        val outBeatMs = outgoingAnalysis?.beatDurationMs ?: 500.0
        val outElapsed = (outgoingPositionMs - plan.outgoingExitMs).toDouble()
        val inElapsed = (incomingPositionMs - plan.incomingLandingMs).toDouble() * plan.tempoFactor.toDouble()

        val outPhase = ((outElapsed % outBeatMs) + outBeatMs) % outBeatMs
        val inPhase = ((inElapsed % outBeatMs) + outBeatMs) % outBeatMs

        var error = outPhase - inPhase
        if (error > outBeatMs / 2.0) error -= outBeatMs
        if (error < -outBeatMs / 2.0) error += outBeatMs

        val errorMs = error.roundToLong()
        val locked = abs(errorMs) <= beatLockToleranceMs

        // Micro-nudge incoming speed (max +/-2%) when drift exceeds tolerance
        val nudge = if (locked) {
            0f
        } else {
            ((error / outBeatMs) * 0.04).toFloat().coerceIn(-0.02f, 0.02f)
        }

        return Triple(errorMs, locked, nudge)
    }
}
