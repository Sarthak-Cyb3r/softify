import '../../domain/entities/track.dart';

/// Cross-service track matcher inspired by Redomi (https://github.com/acszo/Redomi)
/// and Mochy's `TrackMatcher`. Scores candidate tracks across providers using
/// normalized titles, artist overlap, original-version preference, and duration proximity.
class RedomiTrackMatcher {
  static final _noiseRe = RegExp(
    r'\s*[\(\[](?:official\s*(?:music\s*)?(?:video|audio|lyric|visualizer)|lyrics?|audio|hd|4k|hq|remaster(?:ed)?(?:\s*\d{4})?|feat\.?[^\]\)]*|ft\.?[^\]\)]*)[\]\)]',
    caseSensitive: false,
  );
  static final _dashSuffixRe = RegExp(
    r'\s*-\s*(?:remaster(?:ed)?(?:\s*\d{4})?|single\s*version|radio\s*edit|original\s*mix|from\s+["“].+).*$',
    caseSensitive: false,
  );
  static final _nonWordRe = RegExp(r'[^a-z0-9\s]+');
  static final _wsRe = RegExp(r'\s+');

  /// Returns a clean canonical title stripped of featuring tags and YouTube noise.
  static String coreTitle(String raw) {
    var s = raw.toLowerCase();
    s = s.replaceAll(_noiseRe, ' ');
    s = s.replaceAll(_dashSuffixRe, ' ');
    s = s.replaceAll(_nonWordRe, ' ');
    return s.replaceAll(_wsRe, ' ').trim();
  }

  static Set<String> _tokens(String raw) =>
      coreTitle(raw).split(' ').where((t) => t.length > 1).toSet();

  /// Scores how well [candidate] matches `(title, artist, duration)` on a 0.0–1.0 scale.
  static double score({
    required String title,
    required String artist,
    Duration? duration,
    required Track candidate,
  }) {
    final targetCore = coreTitle(title);
    final candCore = coreTitle(candidate.title);
    if (targetCore.isEmpty || candCore.isEmpty) return 0.0;

    // Title score (0..0.55)
    double titleScore = 0.0;
    if (targetCore == candCore) {
      titleScore = 0.55;
    } else {
      final tTok = _tokens(title);
      final cTok = _tokens(candidate.title);
      if (tTok.isNotEmpty && cTok.isNotEmpty) {
        final overlap = tTok.intersection(cTok).length;
        final jaccard = overlap / tTok.union(cTok).length;
        titleScore = 0.55 * jaccard;
      }
    }

    // Artist score (0..0.30)
    double artistScore = 0.0;
    final tArt = coreTitle(artist.split(',').first);
    final cArt = coreTitle(candidate.artist);
    if (tArt.isNotEmpty && cArt.isNotEmpty) {
      if (cArt.contains(tArt) || tArt.contains(cArt)) {
        artistScore = 0.30;
      } else {
        final tATok = _tokens(artist);
        final cATok = _tokens(candidate.artist);
        if (tATok.isNotEmpty && cATok.isNotEmpty) {
          final overlap = tATok.intersection(cATok).length;
          artistScore = 0.30 * (overlap / tATok.length);
        }
      }
    }

    // Duration proximity (0..0.15)
    double durScore = 0.075;
    if (duration != null &&
        duration.inSeconds > 0 &&
        candidate.duration.inSeconds > 0) {
      final diff = (duration.inSeconds - candidate.duration.inSeconds).abs();
      if (diff <= 2) {
        durScore = 0.15;
      } else if (diff <= 5) {
        durScore = 0.12;
      } else if (diff <= 12) {
        durScore = 0.07;
      } else {
        durScore = 0.0;
      }
    }

    // Mild penalty for covers/slowed/reverb unless requested
    double penalty = 0.0;
    final tLower = title.toLowerCase();
    final cLower = candidate.title.toLowerCase();
    for (final tag in const ['slowed', 'reverb', 'sped up', 'nightcore', 'cover', 'karaoke', '8d']) {
      if (cLower.contains(tag) && !tLower.contains(tag)) {
        penalty += 0.25;
      }
    }

    return (titleScore + artistScore + durScore - penalty).clamp(0.0, 1.0);
  }

  /// Returns candidates ranked best-first, filtered by [minScore].
  static List<Track> rank({
    required String title,
    required String artist,
    Duration? duration,
    required List<Track> candidates,
    double minScore = 0.45,
  }) {
    final scored = <(Track, double)>[];
    for (final c in candidates) {
      final s = score(
        title: title,
        artist: artist,
        duration: duration,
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
    required List<Track> candidates,
    double minScore = 0.50,
  }) {
    final ranked = rank(
      title: title,
      artist: artist,
      duration: duration,
      candidates: candidates,
      minScore: minScore,
    );
    return ranked.isEmpty ? null : ranked.first;
  }
}
