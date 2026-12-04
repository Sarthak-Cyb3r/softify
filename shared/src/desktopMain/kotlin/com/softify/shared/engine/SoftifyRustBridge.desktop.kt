package com.softify.shared.engine

import java.io.File

actual object SoftifyRustBridge {
    init {
        val libName = System.mapLibraryName("softify_native")
        val searchDirs = listOfNotNull(
            System.getProperty("softify.native.dir"),
            System.getProperty("compose.application.resources.dir")?.let { File(it).parentFile?.absolutePath },
            System.getProperty("compose.application.resources.dir")?.let { File(it).parentFile?.parentFile?.absolutePath },
            System.getProperty("jpackage.app-path")?.let { File(it).parentFile?.parentFile?.absolutePath },
            "${System.getProperty("user.home")}/.local/share/softify",
        )
        val candidate = searchDirs.asSequence().map { File(it, libName) }.firstOrNull { it.exists() }
        if (candidate != null) {
            System.load(candidate.absolutePath)
        } else {
            System.loadLibrary("softify_native")
        }
    }

    actual external fun scanDirectory(path: String): String
    actual external fun decryptSaavnUrl(encryptedB64: String, targetBitrate: Int): String
    actual external fun normalizeText(input: String): String
    actual external fun phoneticSimplify(input: String): String
    actual external fun parseTtml(trackId: String, ttml: String): String
    actual external fun parseLrc(trackId: String, lrc: String): String
    actual external fun computeLoudnessGain(
        profileName: String,
        trackLufs: Double,
        trackPeakLinear: Double,
        extraEqBoostDb: Double,
    ): Double
    actual external fun getEqPresetsJson(): String
    actual external fun classifySearchIntent(query: String): String
    actual external fun normalizeSearchText(query: String): String
    actual external fun rerankSearchJson(query: String, candidatesJson: String): String
    actual external fun rerankSearchOptionsJson(
        query: String,
        candidatesJson: String,
        collapseVariants: Boolean,
    ): String
    actual external fun rankRecommendationsJson(candidatesJson: String, weightsJson: String): String
    actual external fun applyMmrJson(tracksJson: String, maxPerArtist: Int, lambda: Double): String
    actual external fun exportM3u8(playlistName: String, tracksJson: String): String
    actual external fun parseM3u8Json(content: String): String

    actual external fun dspCreate(sampleRate: Double, channels: Int): Long
    actual external fun dspDestroy(handle: Long)
    actual external fun dspReset(handle: Long)
    actual external fun dspSetEq10Band(
        handle: Long,
        enabled: Boolean,
        gainsDb: DoubleArray,
        preampDb: Double,
    )
    actual external fun dspSetReverb(
        handle: Long,
        enabled: Boolean,
        mix: Float,
        roomSize: Float,
        damping: Float,
        wet: Float,
        dry: Float,
        width: Float,
        preDelayMs: Float,
    )
    actual external fun dspSetSpatialStage(
        handle: Long,
        enabled: Boolean,
        roomSize: Float,
        walls: Int,
        nodesFlat: FloatArray,
    )
    actual external fun dspSetLimiterEnabled(handle: Long, enabled: Boolean)
    actual external fun dspSetAudioModes(
        handle: Long,
        eightDEnabled: Boolean,
        eightDRateHz: Float,
        monoEnabled: Boolean,
        atmosEnabled: Boolean,
    )
    actual external fun dspProcessInterleaved(handle: Long, samples: FloatArray, sampleCount: Int)

    actual external fun computeEqResponseCurve(
        gainsDb: DoubleArray,
        preampDb: Double,
        sampleRate: Double,
        freqCount: Int,
    ): DoubleArray

    actual external fun computeSpectrum(samples: FloatArray, binCount: Int): FloatArray

    actual external fun trainSgdStepJson(
        weightsJson: String,
        featuresJson: String,
        positiveLabel: Boolean,
        learningRate: Double,
    ): String
}
