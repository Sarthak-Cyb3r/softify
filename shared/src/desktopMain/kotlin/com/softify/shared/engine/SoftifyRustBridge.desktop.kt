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
}
