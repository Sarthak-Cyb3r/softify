package com.softify.shared.engine

import com.softify.shared.domain.EqualizerPreset
import com.softify.shared.domain.LoudnessProfile
import com.softify.shared.domain.RecommendationCandidate
import com.softify.shared.domain.ScannedAudioTrack
import com.softify.shared.domain.SearchCandidate
import com.softify.shared.domain.SearchIntent
import com.softify.shared.domain.SyncedLyrics
import com.softify.shared.domain.Track
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * High-level Kotlin Multiplatform facade delegating DSP, search, lyrics,
 * recommendations, playlist serialization, and scanning to the Rust core engine.
 */
class SoftifyCoreService(
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    },
) {
    fun scanLocalDirectory(path: String): List<ScannedAudioTrack> =
        json.decodeFromString(SoftifyRustBridge.scanDirectory(path))

    fun decryptSaavnStreamUrl(encryptedB64: String, bitrateKbps: Int = 320): String =
        SoftifyRustBridge.decryptSaavnUrl(encryptedB64, bitrateKbps)

    fun normalizeText(input: String): String =
        SoftifyRustBridge.normalizeText(input)

    fun phoneticSimplify(input: String): String =
        SoftifyRustBridge.phoneticSimplify(input)

    fun parseTtmlLyrics(trackId: String, ttmlXml: String): SyncedLyrics =
        json.decodeFromString(SoftifyRustBridge.parseTtml(trackId, ttmlXml))

    fun parseLrcLyrics(trackId: String, lrcText: String): SyncedLyrics =
        json.decodeFromString(SoftifyRustBridge.parseLrc(trackId, lrcText))

    fun computeLoudnessGain(
        profile: LoudnessProfile,
        trackLufs: Double,
        trackPeakLinear: Double = 1.0,
        extraEqBoostDb: Double = 0.0,
    ): Double = SoftifyRustBridge.computeLoudnessGain(
        profile.wireName,
        trackLufs,
        trackPeakLinear,
        extraEqBoostDb,
    )

    fun getEqualizerPresets(): List<EqualizerPreset> =
        json.decodeFromString(SoftifyRustBridge.getEqPresetsJson())

    fun classifySearchIntent(query: String): SearchIntent =
        when (SoftifyRustBridge.classifySearchIntent(query)) {
            "artist" -> SearchIntent.ARTIST
            "mood" -> SearchIntent.MOOD
            "genre" -> SearchIntent.GENRE
            "mixed" -> SearchIntent.MIXED
            else -> SearchIntent.SONG
        }

    fun normalizeSearchQuery(query: String): String =
        SoftifyRustBridge.normalizeSearchText(query)

    fun rerankSearch(
        query: String,
        candidates: List<SearchCandidate>,
        collapseVariants: Boolean = true,
    ): List<SearchCandidate> {
        val payload = json.encodeToString(candidates)
        return json.decodeFromString(
            SoftifyRustBridge.rerankSearchOptionsJson(query, payload, collapseVariants),
        )
    }

    fun rankRecommendations(
        candidates: List<RecommendationCandidate>,
        weights: Map<String, Double> = emptyMap(),
    ): List<RecommendationCandidate> {
        val cPayload = json.encodeToString(candidates)
        val wPayload = json.encodeToString(weights)
        return json.decodeFromString(SoftifyRustBridge.rankRecommendationsJson(cPayload, wPayload))
    }

    fun applyMmrDiversity(
        tracks: List<Track>,
        maxPerArtist: Int = 2,
        lambda: Double = 0.7,
    ): List<Track> {
        val payload = json.encodeToString(tracks)
        return json.decodeFromString(SoftifyRustBridge.applyMmrJson(payload, maxPerArtist, lambda))
    }

    fun exportM3u8(playlistName: String, tracks: List<Track>): String =
        SoftifyRustBridge.exportM3u8(playlistName, json.encodeToString(tracks))

    fun importM3u8(content: String): List<Track> =
        json.decodeFromString(SoftifyRustBridge.parseM3u8Json(content))

    fun computeEqResponseCurve(
        gainsDb: List<Double>,
        preampDb: Double = 0.0,
        sampleRate: Double = 48_000.0,
        freqCount: Int = 64,
    ): List<Double> = SoftifyRustBridge.computeEqResponseCurve(
        gainsDb.toDoubleArray(),
        preampDb,
        sampleRate,
        freqCount,
    ).toList()

    fun computeSpectrum(samples: FloatArray, binCount: Int = 32): FloatArray =
        SoftifyRustBridge.computeSpectrum(samples, binCount)

    fun trainRecommendationSgdStep(
        weights: Map<String, Double>,
        features: Map<String, Double>,
        positiveLabel: Boolean,
        learningRate: Double = 0.05,
    ): Map<String, Double> {
        val wPayload = json.encodeToString(weights)
        val fPayload = json.encodeToString(features)
        return json.decodeFromString(
            SoftifyRustBridge.trainSgdStepJson(wPayload, fPayload, positiveLabel, learningRate),
        )
    }
}
