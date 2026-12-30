import 'dart:math' as math;

import 'package:ffi/ffi.dart';

import '../../core/native/rust_engines_ffi.dart';
import '../../domain/entities/track.dart';

/// Multi-signal cross-service track matcher combining Redomi (https://github.com/acszo/Redomi)
/// and Mochy Music's `TrackMatcher` (`mochypck`, GPL-3.0):
/// - Diacritic/accent folding + smart-quote/fullwidth/NBSP normalization
/// - ISRC exact match short-circuit (`1.0`)
/// - Blended title similarity: token F1 + character bigram Dice + Levenshtein ratio
/// - Multi-artist splitting with `(feat. ...)` extraction & lead-artist weighting
/// - Gaussian duration proximity + album match bonus
/// - Separate conflict penalties for version words (0.24) vs edition words (0.04)
class RedomiTrackMatcher {
  static const _versionWords = <String>[
    'remix', 'live', 'acoustic', 'instrumental', 'karaoke', 'sped up',
    'speed up', 'slowed', 'nightcore', 'demo', 'cover', 'edit', 'mix',
    'version', 'unplugged', 'orchestral', 'piano', 'acapella', 'a cappella',
    'mashup', 'reverb', '8d', 'lofi', 'lo-fi', 'stripped', 'commentary',
    'interview', 'intro', 'outro', 'skit', 'extended', 'radio edit',
  ];
  static final _versionPatterns =
      _versionWords.map((w) => RegExp('\\b${RegExp.escape(w)}\\b')).toList();

  static const _editionWords = <String>[
    'clean', 'explicit', 'censored', 'single', 'deluxe',
  ];
  static final _editionPatterns =
      _editionWords.map((w) => RegExp('\\b${RegExp.escape(w)}\\b')).toList();

  static const _stopWords = <String>{'the', 'and', 'a', 'an'};

  static final _featParensRe = RegExp(
    r'[\(\[](?:feat|ft|featuring|with|prod)\.?\s[^)\]]*[\)\]]',
    caseSensitive: false,
  );
  static final _featExtractRe = RegExp(
    r'[\(\[](?:feat|ft|featuring|with)\.?\s+([^)\]]+)[\)\]]|\b(?:feat|ft|featuring)\.?\s+(.+)$',
    caseSensitive: false,
  );
  static final _dashDecorRe = RegExp(
    r'\s[-–—]\s.*\b(?:remaster(?:ed)?|official|video|audio|lyrics?|visuali[sz]er|mv|m/v|hd|4k|hq|topic)\b.*$',
    caseSensitive: false,
  );
  static final _parensDecorRe = RegExp(
    r'[\(\[][^)\]]*\b(?:remaster(?:ed)?|official|video|audio|lyrics?|visuali[sz]er|mv|m/v|explicit|clean|hd|4k|hq|bonus\s+track|deluxe(?:\s+edition)?)\b[^)\]]*[\)\]]',
    caseSensitive: false,
  );
  static final _featTailRe = RegExp(
    r'\b(?:feat|ft|featuring)\.?\s.*$',
    caseSensitive: false,
  );
  static final _artistSplitRe = RegExp(
    r'\s*(?:,|&|\+|/|×|\bx\b|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bwith\b|\band\b)\s*',
    caseSensitive: false,
  );
  static final _nonWordRe = RegExp(r'[^a-z0-9\s]+');
  static final _wsRe = RegExp(r'\s+');

  static const _diacritics = <String, String>{
    'à': 'a', 'á': 'a', 'â': 'a', 'ã': 'a', 'ä': 'a', 'å': 'a', 'ā': 'a', 'ă': 'a', 'ą': 'a',
    'ç': 'c', 'ć': 'c', 'č': 'c', 'ď': 'd', 'đ': 'd',
    'è': 'e', 'é': 'e', 'ê': 'e', 'ë': 'e', 'ē': 'e', 'ė': 'e', 'ę': 'e', 'ě': 'e',
    'ì': 'i', 'í': 'i', 'î': 'i', 'ï': 'i', 'ī': 'i', 'į': 'i',
    'ñ': 'n', 'ń': 'n', 'ň': 'n',
    'ò': 'o', 'ó': 'o', 'ô': 'o', 'õ': 'o', 'ö': 'o', 'ø': 'o', 'ō': 'o', 'ő': 'o',
    'ù': 'u', 'ú': 'u', 'û': 'u', 'ü': 'u', 'ū': 'u', 'ů': 'u', 'ű': 'u',
    'ý': 'y', 'ÿ': 'y', 'ź': 'z', 'ż': 'z', 'ž': 'z', 'ś': 's', 'š': 's', 'ş': 's',
    'ł': 'l', 'ß': 'ss', 'æ': 'ae', 'œ': 'oe',
  };

  /// Folds diacritics, smart quotes, dashes, NBSP, and case for reliable cross-catalog matching.
  static String foldText(String text) {
    final buf = StringBuffer();
    final lower = text.toLowerCase();
    for (var i = 0; i < lower.length; i++) {
      final ch = lower[i];
      switch (ch) {
        case '\u2018':
        case '\u2019':
          buf.write("'");
          break;
        case '\u201C':
        case '\u201D':
          buf.write('"');
          break;
        case '\u2013':
        case '\u2014':
          buf.write('-');
          break;
        case '\u00A0':
        case '\u2000':
        case '\u2001':
        case '\u2002':
        case '\u2003':
        case '\u2009':
        case '\u200B':
        case '\u202F':
        case '\u3000':
          buf.write(' ');
          break;
        default:
          buf.write(_diacritics[ch] ?? ch);
      }
    }
    return buf.toString().trim();
  }

  static List<String> _words(String raw) => foldText(raw)
      .replaceAll(_nonWordRe, ' ')
      .replaceAll(_wsRe, ' ')
      .trim()
      .split(' ')
      .where((w) => w.isNotEmpty)
      .toList();

  /// Returns a clean canonical title stripped of featuring tags and catalog decorations.
  static String coreTitle(String raw) {
    var t = foldText(raw);
    t = t.replaceAll(_featParensRe, ' ');
    t = t.replaceAll(_dashDecorRe, ' ');
    t = t.replaceAll(_parensDecorRe, ' ');
    t = t.replaceAll(_featTailRe, ' ');
    return _words(t).join(' ');
  }

  static Set<String> _tokens(String raw) =>
      _words(raw).where((t) => t.length > 1 && !_stopWords.contains(t)).toSet();

  static Set<String> _bigrams(String s) {
    final clean = s.replaceAll(' ', '');
    if (clean.length < 2) return clean.isEmpty ? const {} : {clean};
    final out = <String>{};
    for (var i = 0; i < clean.length - 1; i++) {
      out.add(clean.substring(i, i + 2));
    }
    return out;
  }

  static double _levenshteinRatio(String a, String b) {
    if (a == b) return 1.0;
    if (a.isEmpty || b.isEmpty) return 0.0;
    final m = a.length;
    final n = b.length;
    var prev = List<int>.generate(n + 1, (j) => j);
    var curr = List<int>.filled(n + 1, 0);
    for (var i = 1; i <= m; i++) {
      curr[0] = i;
      final ca = a.codeUnitAt(i - 1);
      for (var j = 1; j <= n; j++) {
        final cost = ca == b.codeUnitAt(j - 1) ? 0 : 1;
        curr[j] = math.min(
          math.min(curr[j - 1] + 1, prev[j] + 1),
          prev[j - 1] + cost,
        );
      }
      final tmp = prev;
      prev = curr;
      curr = tmp;
    }
    return 1.0 - (prev[n] / math.max(m, n));
  }

  static double _titleSimilarity(String a, String b) {
    if (a.isEmpty || b.isEmpty) return 0.0;
    if (a == b) return 1.0;

    final ta = _tokens(a);
    final tb = _tokens(b);
    double tokenF1 = 0.0;
    if (ta.isNotEmpty && tb.isNotEmpty) {
      final inter = ta.intersection(tb).length;
      tokenF1 = (2.0 * inter) / (ta.length + tb.length);
    }

    final ba = _bigrams(a);
    final bb = _bigrams(b);
    double bigramDice = 0.0;
    if (ba.isNotEmpty && bb.isNotEmpty) {
      final inter = ba.intersection(bb).length;
      bigramDice = (2.0 * inter) / (ba.length + bb.length);
    }

    final lev = _levenshteinRatio(a, b);
    return (0.45 * tokenF1 + 0.35 * bigramDice + 0.20 * lev).clamp(0.0, 1.0);
  }

  static List<String> _extractArtists(String rawArtist, String rawTitle) {
    final parts = <String>[];
    void addFrom(String src) {
      for (final p in foldText(src).split(_artistSplitRe)) {
        final clean = _words(p).join(' ');
        if (clean.isNotEmpty && !parts.contains(clean)) parts.add(clean);
      }
    }

    addFrom(rawArtist);
    for (final m in _featExtractRe.allMatches(rawTitle)) {
      final seg = m.group(1) ?? m.group(2) ?? '';
      if (seg.isNotEmpty) addFrom(seg);
    }
    return parts;
  }

  static double _artistSimilarity(List<String> qArtists, List<String> sArtists) {
    if (qArtists.isEmpty || sArtists.isEmpty) return 0.5;
    final leadQ = qArtists.first;
    final leadS = sArtists.first;
    double bestLead = 0.0;
    for (final sa in sArtists) {
      if (sa == leadQ || sa.contains(leadQ) || leadQ.contains(sa)) {
        bestLead = 1.0;
        break;
      }
      bestLead = math.max(bestLead, _levenshteinRatio(leadQ, sa));
    }
    if (qArtists.length == 1) return bestLead;

    var matched = 0;
    for (final qa in qArtists) {
      if (sArtists.any((sa) => sa == qa || _levenshteinRatio(qa, sa) >= 0.84)) {
        matched++;
      }
    }
    final overlap = matched / qArtists.length;
    final leadBonus = leadQ == leadS ? 0.08 : 0.0;
    return (0.55 * bestLead + 0.45 * overlap + leadBonus).clamp(0.0, 1.0);
  }

  static double _durationScore(Duration? target, Duration? cand) {
    if (target == null || cand == null) return 0.65;
    final tMs = target.inMilliseconds;
    final cMs = cand.inMilliseconds;
    if (tMs <= 0 || cMs <= 0) return 0.65;
    final diffSec = (tMs - cMs).abs() / 1000.0;
    // Gaussian decay (sigma = 8s): ~0.94 at 3s diff, ~0.50 at 9.4s diff, ~0.06 at 19s diff
    return math.exp(-(diffSec * diffSec) / (2.0 * 8.0 * 8.0)).clamp(0.0, 1.0);
  }

  static double _albumBonus(String? qAlbum, String? sAlbum) {
    if (qAlbum == null || sAlbum == null) return 0.0;
    final qa = coreTitle(qAlbum);
    final sa = coreTitle(sAlbum);
    if (qa.isEmpty || sa.isEmpty) return 0.0;
    if (qa == sa) return 1.0;
    if (qa.contains(sa) || sa.contains(qa)) return 0.7;
    return 0.0;
  }

  /// Scores how well `(candTitle, candArtist, candDuration, candAlbum)` matches the target (0.0..1.0).
  /// Executes inside Rust (`sfy_match_track_score`) when `libsoftify_capi.so` is loaded.
  static double scoreRaw({
    required String targetTitle,
    required String targetArtist,
    Duration? targetDuration,
    String? targetAlbum,
    String? targetIsrc,
    required String candTitle,
    required String candArtist,
    Duration? candDuration,
    String? candAlbum,
    String? candIsrc,
  }) {
    final ffi = RustEnginesFfi.instance..ensureLoaded();
    final fn = ffi.scoreTrack;
    if (fn != null) {
      final p1 = targetTitle.toNativeUtf8();
      final p2 = targetArtist.toNativeUtf8();
      final p3 = (targetAlbum ?? '').toNativeUtf8();
      final p4 = (targetIsrc ?? '').toNativeUtf8();
      final p5 = candTitle.toNativeUtf8();
      final p6 = candArtist.toNativeUtf8();
      final p7 = (candAlbum ?? '').toNativeUtf8();
      final p8 = (candIsrc ?? '').toNativeUtf8();
      try {
        return fn(
          p1, p2, targetDuration?.inMilliseconds ?? 0, p3, p4,
          p5, p6, candDuration?.inMilliseconds ?? 0, p7, p8,
        ).clamp(0.0, 1.0);
      } finally {
        calloc.free(p1);
        calloc.free(p2);
        calloc.free(p3);
        calloc.free(p4);
        calloc.free(p5);
        calloc.free(p6);
        calloc.free(p7);
        calloc.free(p8);
      }
    }

    final tIsrc = (targetIsrc ?? '').trim();
    if (tIsrc.isNotEmpty && tIsrc.toLowerCase() == (candIsrc ?? '').trim().toLowerCase()) {
      return 1.0;
    }

    final qCore = coreTitle(targetTitle);
    final sCore = coreTitle(candTitle);
    final titleSim = _titleSimilarity(qCore, sCore);
    if (titleSim < 0.52) return 0.0;

    final qArtists = _extractArtists(targetArtist, targetTitle);
    final sArtists = _extractArtists(candArtist, candTitle);
    final artistSim = _artistSimilarity(qArtists, sArtists);
    if (artistSim < 0.45) return 0.0;

    final durScore = _durationScore(targetDuration, candDuration);
    final albBonus = _albumBonus(targetAlbum, candAlbum);

    final qRaw = foldText(targetTitle);
    final sRaw = foldText(candTitle);
    final versionMismatch = _versionPatterns
        .where((re) => re.hasMatch(qRaw) != re.hasMatch(sRaw))
        .length;
    final editionMismatch = _editionPatterns
        .where((re) => re.hasMatch(qRaw) != re.hasMatch(sRaw))
        .length;
    final penalty = 0.24 * versionMismatch + 0.04 * editionMismatch;

    final base = 0.48 * titleSim + 0.30 * artistSim + 0.18 * durScore + 0.04 * albBonus;
    return (base - penalty).clamp(0.0, 1.0);
  }

  /// Scores how well [candidate] matches `(title, artist, duration, album)` on a 0.0–1.0 scale.
  static double score({
    required String title,
    required String artist,
    Duration? duration,
    String? album,
    required Track candidate,
  }) {
    return scoreRaw(
      targetTitle: title,
      targetArtist: artist,
      targetDuration: duration,
      targetAlbum: album,
      candTitle: candidate.title,
      candArtist: candidate.artist,
      candDuration: candidate.duration,
      candAlbum: candidate.album,
    );
  }

  /// Returns candidates ranked best-first, filtered by [minScore] (default `0.68`, Mochy standard).
  static List<Track> rank({
    required String title,
    required String artist,
    Duration? duration,
    String? album,
    required List<Track> candidates,
    double minScore = 0.68,
  }) {
    final scored = <(Track, double)>[];
    for (final c in candidates) {
      final s = score(
        title: title,
        artist: artist,
        duration: duration,
        album: album,
        candidate: c,
      );
      if (s >= minScore) scored.add((c, s));
    }
    scored.sort((a, b) => b.$2.compareTo(a.$2));
    return scored.map((e) => e.$1).toList();
  }

  static Track? bestMatch({
    required String title,
    required String artist,
    Duration? duration,
    String? album,
    required List<Track> candidates,
    double minScore = 0.68,
  }) {
    final ranked = rank(
      title: title,
      artist: artist,
      duration: duration,
      album: album,
      candidates: candidates,
      minScore: minScore,
    );
    return ranked.isEmpty ? null : ranked.first;
  }
}
