package com.softify.shared.engine

/**
 * Platform JNI bridge into the compiled Rust `softify_native` engine.
 */
expect object SoftifyRustBridge {
    fun scanDirectory(path: String): String
    fun decryptSaavnUrl(encryptedB64: String, targetBitrate: Int): String
    fun normalizeText(input: String): String
    fun phoneticSimplify(input: String): String
    fun parseTtml(trackId: String, ttml: String): String
    fun parseLrc(trackId: String, lrc: String): String
    fun computeLoudnessGain(
        profileName: String,
        trackLufs: Double,
        trackPeakLinear: Double,
        extraEqBoostDb: Double,
    ): Double
    fun getEqPresetsJson(): String
    fun classifySearchIntent(query: String): String
    fun normalizeSearchText(query: String): String
    fun rerankSearchJson(query: String, candidatesJson: String): String
    fun rerankSearchOptionsJson(query: String, candidatesJson: String, collapseVariants: Boolean): String
    fun rankRecommendationsJson(candidatesJson: String, weightsJson: String): String
    fun applyMmrJson(tracksJson: String, maxPerArtist: Int, lambda: Double): String
    fun exportM3u8(playlistName: String, tracksJson: String): String
    fun parseM3u8Json(content: String): String
}
