import 'dart:io';

import '../../core/native/rust_backend_bridge.dart';
import '../../domain/entities/track.dart';
import '../../domain/ports/i_lyrics_provider.dart';
import 'curated_lyrics_provider.dart';
import 'genius_lyrics_provider.dart';
import 'kugou_lyrics_provider.dart';
import 'lrclib_lyrics_provider.dart';
import 'netease_lyrics_provider.dart';
import 'saavn_lyrics_provider.dart';
import 'spotify_lyrics_synchronizer.dart';

/// Multi-source lyrics engine combining Softify Verified Studio Master (Tier 0),
/// Spotify Color-Lyrics v2 (Primary), LRCLIB, NetEase, Kugou, JioSaavn, and Genius catalogs.
/// Ensures maximum global coverage, millisecond-accurate LRC synchronization,
/// syllable karaoke progression, and extensive plain fallback.
class CompositeLyricsProvider implements ILyricsProvider {
  final ILyricsProvider _curated;
  final ILyricsProvider? _spotify;
  final ILyricsProvider? _betterLyrics;
  final ILyricsProvider? _paxsenix;
  final ILyricsProvider? _lyricsPlus;
  final ILyricsProvider? _unison;
  final ILyricsProvider? _simpmusic;
  final ILyricsProvider _lrclib;
  final ILyricsProvider _netease;
  final ILyricsProvider _kugou;
  final ILyricsProvider _saavn;
  final ILyricsProvider _fallback;
  final Map<String, SyncedLyrics?> _cache = {};
  final Map<String, Future<SyncedLyrics?>> _inFlight = {};

  static const int maxCacheEntries = 150;

  CompositeLyricsProvider({
    ILyricsProvider? curated,
    ILyricsProvider? spotify,
    ILyricsProvider? betterLyrics,
    ILyricsProvider? paxsenix,
    ILyricsProvider? lyricsPlus,
    ILyricsProvider? unison,
    ILyricsProvider? simpmusic,
    ILyricsProvider? primary,
    ILyricsProvider? netease,
    ILyricsProvider? secondary,
    ILyricsProvider? saavn,
    ILyricsProvider? fallback,
    HttpClient? httpClient,
  })  : _curated = curated ?? CuratedLyricsProvider(),
        _spotify = spotify,
        _betterLyrics = betterLyrics,
        _paxsenix = paxsenix,
        _lyricsPlus = lyricsPlus,
        _unison = unison,
        _simpmusic = simpmusic,
        _lrclib = primary ?? LrclibLyricsProvider(httpClient: httpClient),
        _netease = netease ?? NeteaseLyricsProvider(httpClient: httpClient),
        _kugou = secondary ?? KugouLyricsProvider(httpClient: httpClient),
        _saavn = saavn ?? SaavnLyricsProvider(httpClient: httpClient),
        _fallback = fallback ?? GeniusLyricsProvider(httpClient: httpClient);

  @override
  Future<SyncedLyrics?> getLyrics(Track track) async {
    if (_cache.containsKey(track.id)) {
      return _cache[track.id];
    }

    final inFlight = _inFlight[track.id];
    if (inFlight != null) {
      return inFlight;
    }

    final future = _resolveLyricsWithTimeout(track);
    _inFlight[track.id] = future;

    try {
      final result = await future;
      _addToCache(track.id, result);
      return result;
    } finally {
      _inFlight.remove(track.id);
    }
  }

  Future<SyncedLyrics?> _resolveLyricsWithTimeout(Track track) async {
    try {
      return await _resolveLyrics(track).timeout(
        const Duration(seconds: 14),
        onTimeout: () => null,
      );
    } catch (_) {
      return null;
    }
  }

  Future<SyncedLyrics?> _resolveLyrics(Track track) async {
    // Tier -1: Rust sfy-lyrics engine when libsoftify_capi.so is active (synced results preferred immediately)
    final rustLyrics = RustBackendBridge.instance.fetchLyrics(track);
    if (rustLyrics != null && rustLyrics.isSynced && rustLyrics.lines.isNotEmpty) {
      return rustLyrics;
    }

    // Tier 0 (Gold Standard): Query Softify verified studio master catalog (0ms)
    try {
      final curatedResult = _sanitize(await _curated.getLyrics(track), track);
      if (curatedResult != null &&
          curatedResult.isSynced &&
          curatedResult.lines.isNotEmpty) {
        return curatedResult;
      }
    } catch (_) {}

    // Tier 1 (Fast Concurrent Query): LRCLIB, NetEase, and Kugou in parallel for synchronized lyrics
    final fastTierFuture = Future.wait([
      _lrclib
          .getLyrics(track)
          .timeout(const Duration(milliseconds: 6000), onTimeout: () => null)
          .catchError((_) => null),
      _netease
          .getLyrics(track)
          .timeout(const Duration(milliseconds: 3500), onTimeout: () => null)
          .catchError((_) => null),
      _kugou
          .getLyrics(track)
          .timeout(const Duration(milliseconds: 3500), onTimeout: () => null)
          .catchError((_) => null),
      if (_paxsenix != null)
        _paxsenix!
            .getLyrics(track)
            .timeout(const Duration(milliseconds: 1200), onTimeout: () => null)
            .catchError((_) => null)
      else
        Future<SyncedLyrics?>.value(null),
      if (_betterLyrics != null)
        _betterLyrics!
            .getLyrics(track)
            .timeout(const Duration(milliseconds: 1000), onTimeout: () => null)
            .catchError((_) => null)
      else
        Future<SyncedLyrics?>.value(null),
      if (_lyricsPlus != null)
        _lyricsPlus!
            .getLyrics(track)
            .timeout(const Duration(milliseconds: 2600), onTimeout: () => null)
            .catchError((_) => null)
      else
        Future<SyncedLyrics?>.value(null),
      if (_simpmusic != null)
        _simpmusic!
            .getLyrics(track)
            .timeout(const Duration(milliseconds: 2500), onTimeout: () => null)
            .catchError((_) => null)
      else
        Future<SyncedLyrics?>.value(null),
      if (_unison != null)
        _unison!
            .getLyrics(track)
            .timeout(const Duration(milliseconds: 2500), onTimeout: () => null)
            .catchError((_) => null)
      else
        Future<SyncedLyrics?>.value(null),
    ]);

    SyncedLyrics? lrclibResult;
    SyncedLyrics? neteaseResult;
    SyncedLyrics? kugouResult;
    SyncedLyrics? paxResult;
    SyncedLyrics? betterResult;
    SyncedLyrics? lyricsPlusResult;
    SyncedLyrics? simpmusicResult;
    SyncedLyrics? unisonResult;

    try {
      final fastResults = await fastTierFuture;
      lrclibResult = _sanitize(fastResults[0], track);
      neteaseResult = _sanitize(fastResults[1], track);
      kugouResult = _sanitize(fastResults[2], track);
      paxResult = _sanitize(fastResults[3], track);
      betterResult = _sanitize(fastResults[4], track);
      lyricsPlusResult = _sanitize(fastResults[5], track);
      simpmusicResult = _sanitize(fastResults[6], track);
      unisonResult = _sanitize(fastResults[7], track);

      // 1. Syllable/Karaoke sync preference (Paxsenix, BetterLyrics, Unison, LyricsPlus)
      if (paxResult != null &&
          paxResult.isSynced &&
          paxResult.lines.isNotEmpty &&
          paxResult.isSyllableSynced) {
        return paxResult;
      }

      if (betterResult != null &&
          betterResult.isSynced &&
          betterResult.lines.isNotEmpty &&
          betterResult.isSyllableSynced) {
        return betterResult;
      }

      if (unisonResult != null &&
          unisonResult.isSynced &&
          unisonResult.lines.isNotEmpty &&
          unisonResult.isSyllableSynced) {
        return unisonResult;
      }

      if (lyricsPlusResult != null &&
          lyricsPlusResult.isSynced &&
          lyricsPlusResult.lines.isNotEmpty &&
          lyricsPlusResult.isSyllableSynced) {
        return lyricsPlusResult;
      }

      // 2. Line-synced preference (LRCLIB, SimpMusic, Unison, NetEase, Kugou, Paxsenix, BetterLyrics, LyricsPlus)
      if (lrclibResult != null &&
          lrclibResult.isSynced &&
          lrclibResult.lines.isNotEmpty) {
        return lrclibResult;
      }

      if (simpmusicResult != null &&
          simpmusicResult.isSynced &&
          simpmusicResult.lines.isNotEmpty) {
        return simpmusicResult;
      }

      if (unisonResult != null &&
          unisonResult.isSynced &&
          unisonResult.lines.isNotEmpty) {
        return unisonResult;
      }

      if (neteaseResult != null &&
          neteaseResult.isSynced &&
          neteaseResult.lines.isNotEmpty) {
        return neteaseResult;
      }

      if (kugouResult != null &&
          kugouResult.isSynced &&
          kugouResult.lines.isNotEmpty) {
        return kugouResult;
      }

      if (paxResult != null &&
          paxResult.isSynced &&
          paxResult.lines.isNotEmpty) {
        return paxResult;
      }

      if (betterResult != null &&
          betterResult.isSynced &&
          betterResult.lines.isNotEmpty) {
        return betterResult;
      }

      if (lyricsPlusResult != null &&
          lyricsPlusResult.isSynced &&
          lyricsPlusResult.lines.isNotEmpty) {
        return lyricsPlusResult;
      }
    } catch (_) {}

    // Tier 2: Query Spotify official color-lyrics v2
    SyncedLyrics? spotifyResult;
    if (_spotify != null) {
      try {
        final rawSpotify = await _spotify!.getLyrics(track).timeout(
              const Duration(milliseconds: 2000),
              onTimeout: () => null,
            );
        spotifyResult = _sanitize(rawSpotify, track);
        if (spotifyResult != null &&
            spotifyResult.isSynced &&
            spotifyResult.lines.isNotEmpty) {
          return spotifyResult;
        }
      } catch (_) {}
    }

    // Tier 4: Fallback to verified plain lyrics across existing results
    final plainCandidates = [
      lrclibResult,
      unisonResult,
      simpmusicResult,
      neteaseResult,
      kugouResult,
      spotifyResult,
    ];

    final plainFallback = plainCandidates.firstWhere(
      (c) =>
          c != null &&
          ((c.plainLyrics != null && c.plainLyrics!.trim().isNotEmpty) ||
              c.lines.isNotEmpty),
      orElse: () => rustLyrics,
    );

    if (plainFallback != null) {
      return _ensurePacedFallback(plainFallback, track);
    }

    // Tier 4b: Fallback to JioSaavn for verified plain Indian/Bollywood lyrics
    try {
      final saavnResult = await _saavn.getLyrics(track).timeout(
            const Duration(seconds: 4),
            onTimeout: () => null,
          );
      if (saavnResult != null &&
          saavnResult.plainLyrics != null &&
          saavnResult.plainLyrics!.trim().isNotEmpty) {
        return _ensurePacedFallback(saavnResult, track);
      }
    } catch (_) {}

    // Tier 5: Query Genius for verified song lyrics
    try {
      final geniusResult = await _fallback.getLyrics(track).timeout(
            const Duration(seconds: 3),
            onTimeout: () => null,
          );
      if (geniusResult != null &&
          geniusResult.plainLyrics != null &&
          geniusResult.plainLyrics!.trim().isNotEmpty) {
        return _ensurePacedFallback(geniusResult, track);
      }
    } catch (_) {}

    // Tier 6: Strict Instrumental Detection
    final isExplicitInstrumental = RegExp(
      r'\b(?:instrumental|karaoke|backing track|minus one|white noise|relaxing sound|nature sounds|ambient rain)\b',
      caseSensitive: false,
    ).hasMatch(track.title);

    if (isExplicitInstrumental) {
      final instrumentalResult = SyncedLyrics(
        trackId: track.id,
        lines: const [
          LyricLine(timestamp: Duration.zero, text: '♪ Instrumental ♪'),
        ],
        plainLyrics: '♪ Instrumental ♪',
        syncType: 'LINE_SYNCED',
        providerName: 'Instrumental',
      );
      return instrumentalResult;
    }

    return null;
  }

  SyncedLyrics? _sanitize(SyncedLyrics? lyrics, Track track) {
    if (lyrics == null) return null;
    final targetDuration = track.duration;
    final targetSec = targetDuration.inSeconds;

    // 1. Reject clearly mismatched synced lyrics (wrong song duration) before adapting
    if (lyrics.isSynced && lyrics.lines.isNotEmpty && targetSec > 60) {
      final lastTs = lyrics.lines.last.timestamp.inSeconds;
      if (lastTs > targetSec + 45 || (lastTs > 0 && lastTs < 20)) {
        return null;
      }
      if (lastTs < targetSec * 0.55 && (targetSec - lastTs) > 60) {
        final adapted = SpotifyLyricsSynchronizer.adaptLrcToDuration(
          lyrics.lines,
          targetDuration,
        );
        return SyncedLyrics(
          trackId: lyrics.trackId,
          lines: adapted,
          plainLyrics: lyrics.plainLyrics,
          rawLrc: lyrics.rawLrc,
          syncType: 'LINE_SYNCED',
          providerName: '${lyrics.providerName} (Time-Adapted)',
        );
      }
    }

    return lyrics;
  }

  /// Synthesizes kinetic-paced lines ONLY as a last-resort fallback when NO provider
  /// returned genuinely time-synced lyrics (never shadows real synced lyrics in Tier 1).
  SyncedLyrics _ensurePacedFallback(SyncedLyrics lyrics, Track track) {
    final targetSec = track.duration.inSeconds;
    if ((!lyrics.isSynced || lyrics.lines.isEmpty) &&
        lyrics.plainLyrics != null &&
        lyrics.plainLyrics!.trim().isNotEmpty &&
        targetSec > 10) {
      final pacedLines = SpotifyLyricsSynchronizer.synthesizePacedLines(
        lyrics.plainLyrics!,
        track.duration,
      );
      if (pacedLines.isNotEmpty) {
        return SyncedLyrics(
          trackId: lyrics.trackId,
          lines: pacedLines,
          plainLyrics: lyrics.plainLyrics,
          syncType: 'LINE_SYNCED',
          providerName: '${lyrics.providerName} (Kinetic Paced)',
        );
      }
    }
    return lyrics;
  }

  void _addToCache(String key, SyncedLyrics? value) {
    if (_cache.length >= maxCacheEntries) {
      _cache.remove(_cache.keys.first);
    }
    _cache[key] = value;
  }
}
