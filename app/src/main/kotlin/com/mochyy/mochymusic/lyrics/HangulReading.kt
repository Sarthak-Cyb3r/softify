package com.mochyy.mochymusic.lyrics

// readings written in hangul instead of latin letters, for people who read korean: japanese romaji and chinese pinyin turned into how they sound in hangul
object HangulReading {

    // the reading of one ruby token or word in hangul, or the text untouched when the script has no hangul reading
    fun convert(reading: String, script: LyricsUtils.Script): String = when (script) {
        LyricsUtils.Script.KANA -> fromRomaji(reading)
        LyricsUtils.Script.HAN -> fromPinyin(reading)
        else -> reading
    }

    private const val NONE = -1

    // initial consonant indices in the hangul syllable block
    private const val G = 0; private const val N = 2; private const val D = 3; private const val R = 5
    private const val M = 6; private const val B = 7; private const val S = 9; private const val SS = 10
    private const val O = 11; private const val J = 12; private const val JJ = 13; private const val CH = 14
    private const val K = 15; private const val T = 16; private const val P = 17; private const val H = 18

    // final consonant indices
    private const val JONG_N = 4; private const val JONG_S = 19

    private fun syllable(cho: Int, jung: Int, jong: Int = 0): Char = (0xAC00 + (cho * 21 + jung) * 28 + jong).toChar()

    private fun vowelIndex(vowel: Char, glide: Char?): Int = when (glide) {
        'y' -> when (vowel) { 'a' -> 2; 'u' -> 17; 'o' -> 12; 'e' -> 7; else -> 20 }
        'w' -> when (vowel) { 'a' -> 9; 'i' -> 16; 'e' -> 15; 'o' -> 14; else -> 13 }
        else -> when (vowel) { 'a' -> 0; 'i' -> 20; 'u' -> 13; 'e' -> 5; else -> 8 }
    }

    // japanese hepburn as LyricsUtils writes it, onset by onset: kya -> 캬, tsu -> 츠, a small tsu (kk, tt) -> ㅅ under the syllable before, a lone n -> ㄴ
    fun fromRomaji(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        fun addJong(jong: Int): Boolean {
            val last = out.lastOrNull() ?: return false
            if (last !in '가'..'힣' || (last.code - 0xAC00) % 28 != 0) return false
            out.setCharAt(out.lastIndex, last + jong)
            return true
        }
        while (i < text.length) {
            val c = text[i]
            if (c !in 'a'..'z') {
                out.append(c); i++; continue
            }
            val next = text.getOrNull(i + 1)
            if (c == 'n' && (next == null || next !in "aiueoy")) {
                if (!addJong(JONG_N)) out.append('응')
                i++; continue
            }
            if (c !in "aiueo" && (c == next || (c == 't' && next == 'c'))) {
                addJong(JONG_S); i++; continue
            }
            if (c in "aiueo") {
                // ああ is sung twice, so a repeated vowel stays; long vowels come in as a dash and pass through as one
                out.append(syllable(O, vowelIndex(c, null)))
                i++; continue
            }
            val onset = ONSETS.firstOrNull { text.startsWith(it, i) } ?: run {
                out.append(c); i++; return@run null
            } ?: continue
            val vowel = text.getOrNull(i + onset.length)
            // a consonant with no vowel is a small tsu at the end of a word (待っ+て comes in as matt), said as ㅅ under the syllable before, never left as a latin letter
            if (vowel == null || vowel !in "aiueo") {
                addJong(JONG_S); i += onset.length; continue
            }
            var glide: Char? = if (onset.length == 2 && onset[1] in "yw") onset[1] else null
            val cho = when (onset[0]) {
                'k' -> K; 'g' -> G; 'z', 'j' -> J; 'd' -> D; 'n' -> N; 'h' -> H; 'b', 'v' -> B
                'p' -> P; 'm' -> M; 'r' -> R; 'y', 'w' -> O
                's' -> S
                't' -> if (onset == "ts") CH else T
                'c' -> CH
                'f' -> if (vowel == 'u') H else P
                else -> O
            }
            if (onset == "y" || onset == "w") glide = onset[0]
            // sh says shi as 시 and sha as 샤
            if (onset == "sh" && vowel != 'i') glide = 'y'
            val jung = if (vowel == 'u' && glide == null && onset in setOf("s", "z", "ts")) 18 else vowelIndex(vowel, glide)
            out.append(syllable(cho, jung))
            i += onset.length + 1
        }
        return out.toString()
    }

    private val ONSETS = listOf(
        "ts", "sh", "ch", "ky", "gy", "ny", "hy", "my", "ry", "by", "py", "dy", "ty", "fy", "vy", "kw", "gw",
        "k", "g", "s", "z", "j", "t", "d", "n", "h", "f", "b", "p", "m", "y", "r", "w", "v",
    )

    // chinese pinyin in hangul the way korean writes chinese (중국어 표기법), syllable by syllable: zhong -> 중, xue -> 쉐
    fun fromPinyin(text: String): String = PINYIN_SYLLABLE.replace(text.lowercase()) { m -> pinyinSyllable(m.value) ?: m.value }

    private val PINYIN_SYLLABLE = Regex("[a-zü]+")

    private val INITIALS = listOf(
        "zh" to J, "ch" to CH, "sh" to S, "b" to B, "p" to P, "m" to M, "f" to P, "d" to D, "t" to T,
        "n" to N, "l" to R, "g" to G, "k" to K, "h" to H, "j" to J, "q" to CH, "x" to S, "r" to R,
        "z" to JJ, "c" to CH, "s" to SS,
    )

    // finals written as if they had no initial, the initial replaces the ㅇ of the first syllable
    private val FINALS = mapOf(
        "a" to "아", "o" to "오", "e" to "어", "i" to "이", "u" to "우", "v" to "위", "ü" to "위",
        "ai" to "아이", "ei" to "에이", "ao" to "아오", "ou" to "어우", "an" to "안", "en" to "언",
        "ang" to "앙", "eng" to "엉", "ong" to "웅", "er" to "얼",
        "ia" to "야", "ie" to "예", "iao" to "야오", "iu" to "유", "ian" to "옌", "in" to "인",
        "iang" to "양", "ing" to "잉", "iong" to "융",
        "ua" to "와", "uo" to "워", "uai" to "와이", "ui" to "웨이", "uan" to "완", "un" to "운",
        "uang" to "왕", "ueng" to "웡", "ue" to "웨", "ve" to "웨", "üe" to "웨", "van" to "위안", "vn" to "윈",
    )

    // y and w syllables have no initial of their own
    private val WHOLE = mapOf(
        "ya" to "야", "ye" to "예", "yao" to "야오", "you" to "유", "yan" to "옌", "yin" to "인",
        "yang" to "양", "ying" to "잉", "yong" to "융", "yi" to "이", "yu" to "위", "yue" to "웨",
        "yuan" to "위안", "yun" to "윈", "wu" to "우", "wa" to "와", "wo" to "워", "wai" to "와이",
        "wei" to "웨이", "wan" to "완", "wen" to "원", "wang" to "왕", "weng" to "웡",
    )

    private fun pinyinSyllable(s: String): String? {
        WHOLE[s]?.let { return it }
        val (initial, cho) = INITIALS.firstOrNull { s.startsWith(it.first) } ?: return FINALS[s]
        var final = s.substring(initial.length)
        // j q x take ü, written u
        if (initial in setOf("j", "q", "x") && final.startsWith("u")) final = "v" + final.substring(1)
        // the buzzed i of zhi chi shi ri zi ci si is 으
        val body = if (final == "i" && initial in setOf("zh", "ch", "sh", "r", "z", "c", "s")) "으" else FINALS[final] ?: return null
        val first = body[0].code - 0xAC00
        var jung = (first % (21 * 28)) / 28
        // after ㅈ ㅉ ㅊ korean writes the plain vowel: jia 자, jie 제, jiu 주
        if (cho == J || cho == JJ || cho == CH) jung = when (jung) { 2 -> 0; 6 -> 4; 7 -> 5; 12 -> 8; 17 -> 13; else -> jung }
        return syllable(cho, jung, first % 28) + body.substring(1)
    }
}
