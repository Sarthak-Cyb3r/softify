package com.softify.shared.audio.audiolab

import kotlinx.serialization.Serializable
import kotlin.math.pow

const val MinSpeed = 0.1f
const val MaxSpeed = 8.0f

@Serializable
enum class FilterType {
    PK,
    LSC,
    HSC,
    LPQ,
    HPQ,
}

@Serializable
data class ParametricEQBand(
    val frequency: Double,
    val gain: Double,
    val q: Double = 1.41,
    val filterType: FilterType = FilterType.PK,
    val enabled: Boolean = true,
)

@Serializable
data class ParametricEQ(
    val preamp: Double,
    val bands: List<ParametricEQBand>,
    val metadata: Map<String, String> = emptyMap(),
)

@Serializable
enum class HeadphoneForm {
    OverEar,
    InEar,
    OnEar,
}

@Serializable
data class AutoEqTuning(
    val bassDb: Double = 0.0,
    val midDb: Double = 0.0,
    val trebleDb: Double = 0.0,
)

@Serializable
data class AutoEqCorrection(
    val model: String,
    val source: String,
    val rig: String? = null,
    val form: HeadphoneForm = HeadphoneForm.OverEar,
    val tuning: AutoEqTuning = AutoEqTuning(),
    val filters: List<ParametricEQBand>,
    val preamp: Double,
)

@Serializable
data class EqPreset(
    val id: String,
    val name: String,
    val nodes: List<ParametricEQBand>,
    val preamp: Double = 0.0,
)

@Serializable
data class EqSettings(
    val enabled: Boolean = false,
    val nodes: List<ParametricEQBand> = EqPresets.flatNodes(),
    val preamp: Double = 0.0,
    val autoPreamp: Boolean = true,
    val presetId: String? = EqPresets.FlatId,
    val correction: AutoEqCorrection? = null,
    val correctionEnabled: Boolean = true,
) {
    val isFlat: Boolean
        get() = nodes.all { kotlin.math.abs(it.gain) < 0.05 } && kotlin.math.abs(preamp) < 0.05
}

object EqPresets {
    const val FlatId = "flat"
    val IsoFrequencies = listOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)

    fun flatNodes(): List<ParametricEQBand> = IsoFrequencies.mapIndexed { idx, freq ->
        val type = when (idx) {
            0 -> FilterType.LSC
            IsoFrequencies.lastIndex -> FilterType.HSC
            else -> FilterType.PK
        }
        ParametricEQBand(frequency = freq, gain = 0.0, q = 1.41, filterType = type)
    }

    private fun fromGains(id: String, name: String, gains: List<Double>, preamp: Double = 0.0): EqPreset =
        EqPreset(
            id = id,
            name = name,
            nodes = IsoFrequencies.mapIndexed { i, f ->
                ParametricEQBand(
                    frequency = f,
                    gain = gains.getOrElse(i) { 0.0 },
                    q = 1.41,
                    filterType = when (i) {
                        0 -> FilterType.LSC
                        IsoFrequencies.lastIndex -> FilterType.HSC
                        else -> FilterType.PK
                    },
                )
            },
            preamp = preamp,
        )

    val BuiltIn: List<EqPreset> = listOf(
        fromGains(FlatId, "Flat", listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)),
        fromGains("bass_boost", "Bass Boost", listOf(5.5, 4.5, 3.0, 1.5, 0.0, 0.0, 0.0, 0.5, 1.0, 1.0), -2.5),
        fromGains("vocal", "Vocal Clarity", listOf(-2.0, -1.5, -0.5, 1.5, 3.5, 4.5, 4.0, 2.5, 1.0, 0.0), -2.0),
        fromGains("harman", "Harman Target", listOf(3.2, 2.4, 0.8, -0.5, 0.0, 0.5, 2.2, 2.8, 1.5, -0.5), -1.5),
        fromGains("electronic", "Electronic", listOf(4.5, 3.8, 1.5, 0.0, -1.2, 1.0, 2.5, 3.5, 4.2, 4.8), -2.0),
        fromGains("acoustic", "Acoustic", listOf(1.5, 1.0, 1.8, 1.2, 0.5, 1.0, 2.5, 3.0, 2.5, 1.8), -1.2),
        fromGains("late_night", "Late Night", listOf(-2.5, -1.0, 1.5, 2.5, 2.0, 1.5, 1.0, 0.5, -1.0, -2.0), -1.0),
    )
}

@Serializable
data class ReverbSettings(
    val enabled: Boolean = false,
    val mix: Float = 0.5f,
    val roomSize: Float = 0.55f,
    val damping: Float = 0.45f,
    val wet: Float = 0.6f,
    val dry: Float = 1.0f,
    val width: Float = 1.0f,
    val preDelayMs: Float = 12.0f,
    val lowCutHz: Float = 180.0f,
    val presetId: String? = ReverbPresets.Default.id,
) {
    fun withPreset(preset: ReverbPresets.Preset) = copy(
        mix = preset.mix,
        roomSize = preset.roomSize,
        damping = preset.damping,
        wet = preset.wet,
        dry = 1.0f,
        width = preset.width,
        preDelayMs = preset.preDelayMs,
        lowCutHz = preset.lowCutHz,
        presetId = preset.id,
    )
}

object ReverbPresets {
    data class Preset(
        val id: String,
        val name: String,
        val mix: Float,
        val roomSize: Float,
        val damping: Float,
        val wet: Float,
        val width: Float,
        val preDelayMs: Float,
        val lowCutHz: Float,
    )

    val Default = Preset("room", "Room", 0.5f, 0.55f, 0.45f, 0.6f, 1.0f, 12.0f, 180.0f)

    val All = listOf(
        Default,
        Preset("studio", "Studio", 0.4f, 0.3f, 0.65f, 0.45f, 0.8f, 5.0f, 250.0f),
        Preset("bathroom", "Bathroom", 0.5f, 0.42f, 0.05f, 0.7f, 0.6f, 2.0f, 120.0f),
        Preset("plate", "Plate", 0.45f, 0.65f, 0.1f, 0.55f, 1.0f, 0.0f, 300.0f),
        Preset("hall", "Hall", 0.5f, 0.78f, 0.35f, 0.6f, 1.0f, 25.0f, 150.0f),
        Preset("cathedral", "Cathedral", 0.55f, 0.95f, 0.2f, 0.7f, 1.0f, 40.0f, 120.0f),
        Preset("stadium", "Stadium", 0.6f, 0.9f, 0.5f, 0.65f, 1.0f, 60.0f, 200.0f),
        Preset("dream", "Dreamy", 0.7f, 0.93f, 0.6f, 0.85f, 1.0f, 30.0f, 300.0f),
    )
}

@Serializable
data class LoudnessSettings(
    val enabled: Boolean = false,
    val boostDb: Float = 4.0f,
    val compression: Float = 0.3f,
)

@Serializable
enum class SpatialMode {
    Crossfeed,
    StereoExpand,
}

@Serializable
data class SpatialSettings(
    val enabled: Boolean = false,
    val mode: SpatialMode = SpatialMode.Crossfeed,
    val cutoffHz: Float = 700.0f,
    val feedDb: Float = 4.5f,
    val speakerAngle: Float = 30.0f,
    val amount: Float = 1.0f,
    val surround: Boolean = false,
    val mono: Boolean = false,
)

@Serializable
data class EightDSettings(
    val enabled: Boolean = false,
    val rotationSpeedHz: Float = 0.15f,
    val depth: Float = 0.85f,
    val reverbLevel: Float = 0.4f,
)

@Serializable
data class PlaybackSettings(
    val speed: Float = 1.0f,
    val preservePitch: Boolean = true,
    val pitchSemitones: Float = 0.0f,
) {
    val pitch: Float
        get() = if (preservePitch) 2.0f.pow(pitchSemitones / 12.0f) else speed

    val isNormal: Boolean
        get() = kotlin.math.abs(speed - 1.0f) < 0.01f && kotlin.math.abs(pitchSemitones) < 0.01f
}

@Serializable
data class VolumeSettings(
    val enabled: Boolean = false,
    val exponent: Float = 2.0f,
    val limit: Float = 1.0f,
)

@Serializable
enum class StageSource(val label: String) {
    Vocal("Vocal"),
    Center("Center"),
    Left("Left"),
    Right("Right"),
    Ambience("Ambience"),
    Sub("Sub"),
}

@Serializable
data class StageObject(
    val id: Int,
    val source: StageSource,
    val x: Float,
    val y: Float,
    val z: Float,
    val levelDb: Float = 0.0f,
    val muted: Boolean = false,
    val solo: Boolean = false,
    val width: Float = 0.6f,
)

@Serializable
data class StageListener(
    val x: Float = 0.0f,
    val y: Float = 0.4f,
    val z: Float = 0.0f,
    val yaw: Float = 0.0f,
)

@Serializable
enum class StageWalls(val label: String, val absorption: Float, val damping: Float) {
    Soft("Soft", 0.45f, 0.7f),
    Wood("Wood", 0.22f, 0.45f),
    Concrete("Concrete", 0.08f, 0.15f),
}

@Serializable
enum class StageSpeakers(val label: String) {
    Off("Off"),
    Stereo("Stereo"),
    Keep3D("Keep 3D"),
}

data class StagePreset(
    val id: String,
    val name: String,
    val roomSize: Float,
    val walls: StageWalls,
    val roomAmount: Float,
    val listener: StageListener,
    val objects: List<StageObject>,
)

object StagePresets {
    const val DefaultId = "studio"

    val Studio = StagePreset(
        id = DefaultId,
        name = "Studio",
        roomSize = 0.35f,
        walls = StageWalls.Wood,
        roomAmount = 0.38f,
        listener = StageListener(0f, 0.4f, -0.15f, 0f),
        objects = listOf(
            StageObject(1, StageSource.Left, -0.58f, 0.42f, 0.55f),
            StageObject(2, StageSource.Right, 0.58f, 0.42f, 0.55f),
            StageObject(3, StageSource.Vocal, 0.0f, 0.45f, 0.62f, levelDb = 1.5f),
            StageObject(4, StageSource.Sub, 0.0f, 0.15f, 0.72f),
        ),
    )

    val ConcertHall = StagePreset(
        id = "concert_hall",
        name = "Concert Hall",
        roomSize = 0.85f,
        walls = StageWalls.Wood,
        roomAmount = 0.68f,
        listener = StageListener(0f, 0.4f, -0.3f, 0f),
        objects = listOf(
            StageObject(1, StageSource.Left, -0.7f, 0.5f, 0.65f),
            StageObject(2, StageSource.Right, 0.7f, 0.5f, 0.65f),
            StageObject(3, StageSource.Center, 0.0f, 0.48f, 0.7f),
            StageObject(4, StageSource.Ambience, 0.0f, 0.75f, 0.15f, width = 0.9f),
            StageObject(5, StageSource.Sub, 0.0f, 0.12f, 0.8f),
        ),
    )

    val Club = StagePreset(
        id = "club",
        name = "Club",
        roomSize = 0.55f,
        walls = StageWalls.Concrete,
        roomAmount = 0.52f,
        listener = StageListener(0f, 0.4f, -0.1f, 0f),
        objects = listOf(
            StageObject(1, StageSource.Left, -0.65f, 0.55f, 0.6f),
            StageObject(2, StageSource.Right, 0.65f, 0.55f, 0.6f),
            StageObject(3, StageSource.Sub, -0.35f, 0.1f, 0.75f, levelDb = 3.0f),
            StageObject(4, StageSource.Sub, 0.35f, 0.1f, 0.75f, levelDb = 3.0f),
        ),
    )

    val Intimate = StagePreset(
        id = "intimate",
        name = "Intimate",
        roomSize = 0.22f,
        walls = StageWalls.Soft,
        roomAmount = 0.28f,
        listener = StageListener(0f, 0.4f, 0.0f, 0f),
        objects = listOf(
            StageObject(1, StageSource.Vocal, 0.0f, 0.45f, 0.45f, levelDb = 2.0f),
            StageObject(2, StageSource.Left, -0.45f, 0.4f, 0.38f),
            StageObject(3, StageSource.Right, 0.45f, 0.4f, 0.38f),
        ),
    )

    val All = listOf(Studio, ConcertHall, Club, Intimate)
}

@Serializable
data class StageSettings(
    val enabled: Boolean = false,
    val presetId: String? = StagePresets.DefaultId,
    val objects: List<StageObject> = StagePresets.Studio.objects,
    val listener: StageListener = StagePresets.Studio.listener,
    val roomSize: Float = StagePresets.Studio.roomSize,
    val walls: StageWalls = StagePresets.Studio.walls,
    val roomAmount: Float = StagePresets.Studio.roomAmount,
    val levelDb: Float = 0.0f,
    val onSpeakers: StageSpeakers = StageSpeakers.Stereo,
) {
    fun toNodesFlat(): FloatArray {
        val out = FloatArray(objects.size * 5)
        objects.forEachIndexed { idx, obj ->
            val base = idx * 5
            out[base] = obj.x
            out[base + 1] = obj.y
            out[base + 2] = obj.z
            out[base + 3] = if (obj.muted) 0f else 10f.pow(obj.levelDb / 20f)
            out[base + 4] = if (obj.solo) 1f else 0f
        }
        return out
    }
}

data class FxPreset(
    val id: String,
    val name: String,
    val reverb: ReverbSettings = ReverbSettings(),
    val spatial: SpatialSettings = SpatialSettings(),
    val eightD: EightDSettings = EightDSettings(),
    val loudness: LoudnessSettings = LoudnessSettings(),
    val stage: StageSettings = StageSettings(),
    val playback: PlaybackSettings = PlaybackSettings(),
)

object FxPresets {
    val All = listOf(
        FxPreset(
            id = "clean",
            name = "Clean",
        ),
        FxPreset(
            id = "spatial_club",
            name = "Spatial Club",
            reverb = ReverbSettings(enabled = true, mix = 0.42f, roomSize = 0.62f, damping = 0.38f, wet = 0.55f, width = 0.95f, preDelayMs = 18f, presetId = "hall"),
            loudness = LoudnessSettings(enabled = true, boostDb = 3.5f, compression = 0.35f),
            spatial = SpatialSettings(enabled = true, surround = true),
        ),
        FxPreset(
            id = "atmos_stage",
            name = "3D Atmos Stage",
            spatial = SpatialSettings(enabled = true, surround = true, speakerAngle = 35f),
            stage = StageSettings(enabled = true, presetId = StagePresets.ConcertHall.id, roomSize = StagePresets.ConcertHall.roomSize, walls = StagePresets.ConcertHall.walls, roomAmount = StagePresets.ConcertHall.roomAmount, objects = StagePresets.ConcertHall.objects, listener = StagePresets.ConcertHall.listener),
        ),
        FxPreset(
            id = "dream_8d",
            name = "8D Orbit",
            eightD = EightDSettings(enabled = true, rotationSpeedHz = 0.16f, depth = 0.88f, reverbLevel = 0.45f),
            reverb = ReverbSettings(enabled = true, mix = 0.5f, roomSize = 0.78f, damping = 0.4f, wet = 0.6f, presetId = "dream"),
        ),
        FxPreset(
            id = "slowed_reverb",
            name = "Slowed + Reverb",
            reverb = ReverbSettings(enabled = true, mix = 0.65f, roomSize = 0.88f, damping = 0.55f, wet = 0.75f, preDelayMs = 28f, presetId = "dream"),
            playback = PlaybackSettings(speed = 0.85f, preservePitch = false),
        ),
    )
}

object AutoEqDatabase {
    val Profiles: List<AutoEqCorrection> = listOf(
        AutoEqCorrection(
            model = "Sony WH-1000XM5",
            source = "oratory1990",
            rig = "GRAS 45BC-10",
            form = HeadphoneForm.OverEar,
            preamp = -4.2,
            filters = listOf(
                ParametricEQBand(31.0, -3.5, 0.8, FilterType.LSC),
                ParametricEQBand(62.0, -2.8, 1.2, FilterType.PK),
                ParametricEQBand(125.0, -2.0, 1.4, FilterType.PK),
                ParametricEQBand(250.0, 0.5, 1.4, FilterType.PK),
                ParametricEQBand(500.0, 1.8, 1.4, FilterType.PK),
                ParametricEQBand(1000.0, 1.2, 1.4, FilterType.PK),
                ParametricEQBand(2000.0, 3.0, 1.6, FilterType.PK),
                ParametricEQBand(4000.0, 4.2, 1.8, FilterType.PK),
                ParametricEQBand(8000.0, 1.5, 1.4, FilterType.PK),
                ParametricEQBand(16000.0, -1.0, 0.8, FilterType.HSC),
            ),
        ),
        AutoEqCorrection(
            model = "Apple AirPods Pro 2",
            source = "Crinacle",
            rig = "B&K 5128",
            form = HeadphoneForm.InEar,
            preamp = -2.8,
            filters = listOf(
                ParametricEQBand(31.0, 1.2, 0.9, FilterType.LSC),
                ParametricEQBand(62.0, 0.8, 1.4, FilterType.PK),
                ParametricEQBand(125.0, -0.8, 1.4, FilterType.PK),
                ParametricEQBand(250.0, -0.5, 1.4, FilterType.PK),
                ParametricEQBand(500.0, 0.2, 1.4, FilterType.PK),
                ParametricEQBand(1000.0, -0.8, 1.4, FilterType.PK),
                ParametricEQBand(2000.0, 1.6, 1.5, FilterType.PK),
                ParametricEQBand(4000.0, 2.6, 1.6, FilterType.PK),
                ParametricEQBand(8000.0, 0.8, 1.4, FilterType.PK),
                ParametricEQBand(16000.0, 2.0, 0.9, FilterType.HSC),
            ),
        ),
        AutoEqCorrection(
            model = "Sennheiser HD 600",
            source = "oratory1990",
            rig = "GRAS 45BC-10",
            form = HeadphoneForm.OverEar,
            preamp = -5.5,
            filters = listOf(
                ParametricEQBand(31.0, 5.5, 0.7, FilterType.LSC),
                ParametricEQBand(62.0, 3.8, 1.2, FilterType.PK),
                ParametricEQBand(125.0, 1.0, 1.4, FilterType.PK),
                ParametricEQBand(250.0, -1.2, 1.4, FilterType.PK),
                ParametricEQBand(500.0, -0.5, 1.4, FilterType.PK),
                ParametricEQBand(1000.0, 0.0, 1.4, FilterType.PK),
                ParametricEQBand(2000.0, -1.0, 1.4, FilterType.PK),
                ParametricEQBand(4000.0, -1.5, 1.6, FilterType.PK),
                ParametricEQBand(8000.0, 1.2, 1.4, FilterType.PK),
                ParametricEQBand(16000.0, 2.5, 0.8, FilterType.HSC),
            ),
        ),
        AutoEqCorrection(
            model = "Moondrop Chu II",
            source = "Crinacle",
            rig = "GRAS 43AG-7",
            form = HeadphoneForm.InEar,
            preamp = -2.4,
            filters = listOf(
                ParametricEQBand(31.0, 1.5, 0.8, FilterType.LSC),
                ParametricEQBand(62.0, 1.0, 1.2, FilterType.PK),
                ParametricEQBand(125.0, -0.5, 1.4, FilterType.PK),
                ParametricEQBand(250.0, 0.0, 1.4, FilterType.PK),
                ParametricEQBand(500.0, 0.5, 1.4, FilterType.PK),
                ParametricEQBand(1000.0, 0.8, 1.4, FilterType.PK),
                ParametricEQBand(2000.0, 0.0, 1.4, FilterType.PK),
                ParametricEQBand(4000.0, -1.8, 1.5, FilterType.PK),
                ParametricEQBand(8000.0, 1.5, 1.4, FilterType.PK),
                ParametricEQBand(16000.0, 2.0, 0.8, FilterType.HSC),
            ),
        ),
        AutoEqCorrection(
            model = "Beyerdynamic DT 770 Pro (80 Ohm)",
            source = "oratory1990",
            rig = "GRAS 45BC-10",
            form = HeadphoneForm.OverEar,
            preamp = -4.0,
            filters = listOf(
                ParametricEQBand(31.0, 2.2, 0.8, FilterType.LSC),
                ParametricEQBand(62.0, 1.0, 1.2, FilterType.PK),
                ParametricEQBand(125.0, -1.8, 1.4, FilterType.PK),
                ParametricEQBand(250.0, -0.8, 1.4, FilterType.PK),
                ParametricEQBand(500.0, 1.5, 1.4, FilterType.PK),
                ParametricEQBand(1000.0, 0.5, 1.4, FilterType.PK),
                ParametricEQBand(2000.0, 1.2, 1.4, FilterType.PK),
                ParametricEQBand(4000.0, 2.8, 1.6, FilterType.PK),
                ParametricEQBand(8000.0, -4.5, 2.2, FilterType.PK),
                ParametricEQBand(16000.0, -1.5, 0.8, FilterType.HSC),
            ),
        ),
        AutoEqCorrection(
            model = "Samsung Galaxy Buds2 Pro",
            source = "Crinacle",
            rig = "B&K 5128",
            form = HeadphoneForm.InEar,
            preamp = -3.0,
            filters = listOf(
                ParametricEQBand(31.0, 0.5, 0.8, FilterType.LSC),
                ParametricEQBand(62.0, 0.0, 1.2, FilterType.PK),
                ParametricEQBand(125.0, -1.0, 1.4, FilterType.PK),
                ParametricEQBand(250.0, -0.5, 1.4, FilterType.PK),
                ParametricEQBand(500.0, 0.4, 1.4, FilterType.PK),
                ParametricEQBand(1000.0, 0.0, 1.4, FilterType.PK),
                ParametricEQBand(2000.0, 0.8, 1.4, FilterType.PK),
                ParametricEQBand(4000.0, -1.2, 1.6, FilterType.PK),
                ParametricEQBand(8000.0, -2.8, 1.8, FilterType.PK),
                ParametricEQBand(16000.0, 1.5, 0.8, FilterType.HSC),
            ),
        ),
    )
}

@Serializable
data class AudioLabState(
    val eq: EqSettings = EqSettings(),
    val userPresets: List<EqPreset> = emptyList(),
    val reverb: ReverbSettings = ReverbSettings(),
    val loudness: LoudnessSettings = LoudnessSettings(),
    val spatial: SpatialSettings = SpatialSettings(),
    val eightD: EightDSettings = EightDSettings(),
    val playback: PlaybackSettings = PlaybackSettings(),
    val volume: VolumeSettings = VolumeSettings(),
    val stage: StageSettings = StageSettings(),
) {
    fun activeEffectNames(): List<String> = buildList {
        if (stage.enabled) add("3D Sims")
        if (reverb.enabled) add("Reverb")
        if (eightD.enabled) add("8D Audio")
        if (loudness.enabled) add("Loudness")
        if (spatial.enabled && !spatial.mono && !spatial.surround) add("Spatial")
        if (spatial.mono) add("Mono")
        if (spatial.surround) add("Atmos")
        if (!playback.isNormal) add("Speed")
        if (volume.enabled) add("Vol Curve")
    }
}
