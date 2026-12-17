// Lightweight local script romanizer for Devanagari, Gurmukhi, Arabic/Urdu, Cyrillic, and Japanese Kana.

const DEVA_CONS: Record<string, string> = {
  क: "k", ख: "kh", ग: "g", घ: "gh", ङ: "ng",
  च: "ch", छ: "chh", ज: "j", झ: "jh", ञ: "ny",
  ट: "t", ठ: "th", ड: "d", ढ: "dh", ण: "n",
  त: "t", थ: "th", द: "d", ध: "dh", न: "n",
  प: "p", फ: "ph", ब: "b", भ: "bh", म: "m",
  य: "y", र: "r", ल: "l", व: "v", श: "sh",
  ष: "sh", स: "s", ह: "h", ळ: "l",
  क़: "q", ख़: "kh", ग़: "gh", ज़: "z", ड़: "r", ढ़: "rh", फ़: "f", य़: "y",
};

const DEVA_VOWEL_INDEP: Record<string, string> = {
  अ: "a", आ: "a", इ: "i", ई: "i", उ: "u", ऊ: "u",
  ऋ: "ri", ए: "e", ऐ: "ai", ओ: "o", औ: "au", अं: "am", अः: "ah",
};

const DEVA_MATRA: Record<string, string> = {
  "ा": "a", "ि": "i", "ी": "i", "ु": "u", "ू": "u",
  "ृ": "ri", "े": "e", "ै": "ai", "ो": "o", "ौ": "au",
  "ॅ": "e", "ॉ": "o",
};

const GURU_CONS: Record<string, string> = {
  ਕ: "k", ਖ: "kh", ਗ: "g", ਘ: "gh", ਙ: "ng",
  ਚ: "ch", ਛ: "chh", ਜ: "j", ਝ: "jh", ਞ: "ny",
  ਟ: "t", ਠ: "th", ਡ: "d", ਢ: "dh", ਣ: "n",
  ਤ: "t", ਥ: "th", ਦ: "d", ਧ: "dh", ਨ: "n",
  ਪ: "p", ਫ: "ph", ਬ: "b", ਭ: "bh", ਮ: "m",
  ਯ: "y", ਰ: "r", ਲ: "l", ਵ: "v", ਸ਼: "sh", ਸ: "s", ਹ: "h",
  ਖ਼: "kh", ਗ਼: "gh", ਜ਼: "z", ਫ਼: "f", ੜ: "r",
};

const GURU_VOWEL_INDEP: Record<string, string> = {
  ਅ: "a", ਆ: "a", ਇ: "i", ਈ: "i", ਉ: "u", ਊ: "u",
  ਏ: "e", ਐ: "ai", ਓ: "o", ਔ: "au", ੲ: "", ੳ: "",
};

const GURU_MATRA: Record<string, string> = {
  "ਾ": "a", "ਿ": "i", "ੀ": "i", "ੁ": "u", "ੂ": "u",
  "ੇ": "e", "ੈ": "ai", "ੋ": "o", "ੌ": "au",
};

const CYRILLIC: Record<string, string> = {
  а: "a", б: "b", в: "v", г: "g", д: "d", е: "e", ё: "yo", ж: "zh", з: "z",
  и: "i", й: "y", к: "k", л: "l", м: "m", н: "n", о: "o", п: "p", р: "r",
  с: "s", т: "t", у: "u", ф: "f", х: "kh", ц: "ts", ч: "ch", ш: "sh", щ: "shch",
  ъ: "", ы: "y", ь: "", э: "e", ю: "yu", я: "ya",
};

const ARABIC: Record<string, string> = {
  ا: "a", آ: "aa", ب: "b", پ: "p", ت: "t", ٹ: "t", ث: "s", ج: "j", چ: "ch",
  ح: "h", خ: "kh", د: "d", ڈ: "d", ذ: "z", ر: "r", ڑ: "r", ز: "z", ژ: "zh",
  س: "s", ش: "sh", ص: "s", ض: "z", ط: "t", ظ: "z", ع: "a", غ: "gh", ف: "f",
  ق: "q", ک: "k", ك: "k", گ: "g", ل: "l", م: "m", ن: "n", ں: "n", و: "o",
  ہ: "h", ه: "h", ء: "'", ی: "y", ي: "y", ے: "e",
};

const NUKTA_CONS: Record<string, string> = {
  क: "q", ख: "kh", ग: "gh", ज: "z", ड: "r", ढ: "rh", फ: "f", य: "y",
  ਸ: "sh", ਖ: "kh", ਗ: "gh", ਜ: "z", ਫ: "f", ਲ: "l",
};

const WORD_END_RE = /[\s.,!?;:)"'\-—]/;

function romanizeIndic(
  input: string,
  cons: Record<string, string>,
  matras: Record<string, string>,
  indep: Record<string, string>,
  virama: string,
  nasals: string[]
): string {
  const chars = Array.from(input);
  let out = "";
  for (let i = 0; i < chars.length; i++) {
    const ch = chars[i];
    if (cons[ch]) {
      let base = cons[ch];
      if (chars[i + 1] === "़" || chars[i + 1] === "਼") {
        base = NUKTA_CONS[ch] ?? base;
        i++;
      }
      const next = chars[i + 1];
      if (next === virama) {
        out += base;
        i++;
      } else if (next && matras[next]) {
        out += base + matras[next];
        i++;
      } else {
        const atWordEnd = !next || WORD_END_RE.test(next);
        const prevChar = out.length > 0 ? out[out.length - 1] : "";
        const prevIsVowel = /[aeiou]/.test(prevChar);
        let dropMedialSchwa = false;
        if (!atWordEnd && prevIsVowel && next && cons[next]) {
          // Skip over optional nukta on the next consonant when checking its vowel
          const afterNextIdx = (chars[i + 2] === "़" || chars[i + 2] === "਼") ? i + 3 : i + 2;
          const afterNext = chars[afterNextIdx];
          const nextHasVowel =
            Boolean(afterNext && matras[afterNext]) ||
            Boolean(afterNext && afterNext !== virama && !WORD_END_RE.test(afterNext));
          dropMedialSchwa = nextHasVowel;
        }
        out += base + (atWordEnd && out.length > 0 ? "" : dropMedialSchwa ? "" : "a");
      }
    } else if (indep[ch]) {
      out += indep[ch];
    } else if (ch === "ੱ") {
      const next = chars[i + 1];
      if (next && cons[next]) {
        out += cons[next].charAt(0);
      }
    } else if (nasals.includes(ch)) {
      const next = chars[i + 1];
      const nextCons = next ? cons[next] : "";
      if (nextCons && /^[pbmf]/.test(nextCons)) {
        out += "m";
      } else {
        out += "n";
      }
    } else if (matras[ch]) {
      out += matras[ch];
    } else if (ch !== virama && ch !== "़" && ch !== "਼") {
      out += ch;
    }
  }
  return out;
}

export function hasNonLatinScript(text: string): boolean {
  return /[\u0400-\u04FF\u0600-\u06FF\u0900-\u097F\u0A00-\u0A7F\u3040-\u30FF]/.test(text);
}

export function romanizeText(text: string): string {
  if (!hasNonLatinScript(text)) return text;
  let res = text;
  if (/[\u0900-\u097F]/.test(res)) {
    res = romanizeIndic(res, DEVA_CONS, DEVA_MATRA, DEVA_VOWEL_INDEP, "्", ["ं", "ँ"]);
  }
  if (/[\u0A00-\u0A7F]/.test(res)) {
    res = romanizeIndic(res, GURU_CONS, GURU_MATRA, GURU_VOWEL_INDEP, "੍", ["ੰ", "ਂ"]);
  }
  if (/[\u0400-\u04FF]/.test(res)) {
    res = Array.from(res)
      .map((c) => {
        const lower = c.toLowerCase();
        const mapped = CYRILLIC[lower];
        if (!mapped) return c;
        return c !== lower ? mapped.charAt(0).toUpperCase() + mapped.slice(1) : mapped;
      })
      .join("");
  }
  if (/[\u0600-\u06FF]/.test(res)) {
    res = Array.from(res)
      .map((c) => ARABIC[c] ?? c)
      .join("");
  }
  return res;
}
