import 'dart:convert';
import 'dart:io';

import '../../domain/entities/track.dart';
import '../../domain/ports/i_lyrics_provider.dart';
import '../../services/interop/redomi_track_matcher.dart';
import 'spotify_lyrics_synchronizer.dart';

/// Official JioSaavn verified lyrics provider.
/// Supplies verified studio lyrics for tens of millions of Indian, Bollywood, Punjabi,
/// Asian, and international tracks directly from JioSaavn's official catalog.
class SaavnLyricsProvider implements ILyricsProvider {
  final HttpClient _httpClient;
  final Map<String, SyncedLyrics?> _cache = {};

  static const String _userAgent =
      'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

  SaavnLyricsProvider({HttpClient? httpClient})
      : _httpClient = httpClient ??
            (HttpClient()
              ..idleTimeout = const Duration(seconds: 30)
              ..maxConnectionsPerHost = 6);

  @override
  Future<SyncedLyrics?> getLyrics(Track track) async {
    if (_cache.containsKey(track.id) && _cache[track.id] != null) {
      return _cache[track.id];
    }

    try {
      String? pid;
      if (track.sourceId.startsWith('saavn_')) {
        pid = track.sourceId.replaceFirst('saavn_', '').trim();
      } else {
        pid = await _resolvePid(track);
      }

      if (pid == null || pid.isEmpty) {
        return null;
      }

      final uri = Uri.parse(
        'https://www.jiosaavn.com/api.php?__call=lyrics.getLyrics&lyrics_id=$pid&ctx=web6dot0&api_version=4&_format=json',
      );

      final req = await _httpClient.getUrl(uri).timeout(const Duration(seconds: 6));
      req.headers.set('User-Agent', _userAgent);
      final res = await req.close().timeout(const Duration(seconds: 6));
      if (res.statusCode != 200) {
        return null;
      }

      final body = await res.transform(utf8.decoder).join().timeout(const Duration(seconds: 4));
      final json = jsonDecode(body) as Map<String, dynamic>;
      final rawLyrics = json['lyrics'] as String?;

      if (rawLyrics == null || rawLyrics.trim().isEmpty) {
        return null;
      }

      final cleanLyrics = _sanitizeLyrics(rawLyrics);
      if (cleanLyrics.isEmpty) {
        return null;
      }

      final result = SyncedLyrics(
        trackId: track.id,
        lines: const [],
        plainLyrics: cleanLyrics,
        syncType: 'UNSYNCED',
        providerName: 'JioSaavn',
      );

      _cache[track.id] = result;
      return result;
    } catch (_) {
      return null;
    }
  }

  Future<String?> _resolvePid(Track track) async {
    try {
      final cleanTitle = SpotifyLyricsSynchronizer.cleanTrackTitle(track.title);
      final cleanArtist = SpotifyLyricsSynchronizer.cleanArtistName(track.artist);
      final primaryArtist = cleanArtist.split(RegExp(r'[,&/]')).first.trim();

      final queries = [
        if (primaryArtist.isNotEmpty) '$cleanTitle $primaryArtist'.trim(),
        cleanTitle,
      ];

      for (final q in queries) {
        final searchUri = Uri.parse(
          'https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=8&p=1&q=${Uri.encodeComponent(q)}',
        );

        final req = await _httpClient.getUrl(searchUri).timeout(const Duration(seconds: 5));
        req.headers.set('User-Agent', _userAgent);
        final res = await req.close().timeout(const Duration(seconds: 5));
        if (res.statusCode != 200) continue;

        final body = await res.transform(utf8.decoder).join().timeout(const Duration(seconds: 4));
        final json = jsonDecode(body) as Map<String, dynamic>;
        final results = (json['results'] as List<dynamic>?)?.cast<Map<String, dynamic>>() ?? [];

        // Strict cross-service scoring (title + artist + duration + album + version guard)
        // prevents cross-movie collisions such as Prince "Tere Liye" vs Veer-Zaara "Tere Liye".
        double bestScore = -1.0;
        String? bestPid;
        for (final song in results) {
          final moreInfo = song['more_info'] as Map<String, dynamic>? ?? {};
          final rawTitle = _unescapeHtml((song['title'] ?? song['song'] ?? '').toString());
          final rawSubtitle = _unescapeHtml((song['subtitle'] ?? '').toString());
          final rawAlbum = _unescapeHtml((moreInfo['album'] ?? '').toString());
          final primaryArtists = (moreInfo['artistMap']?['primary_artists'] as List<dynamic>?)
                  ?.map((a) => _unescapeHtml((a['name'] ?? '').toString()))
                  .where((s) => s.isNotEmpty)
                  .join(', ') ??
              '';
          final featuredArtists = (moreInfo['artistMap']?['featured_artists'] as List<dynamic>?)
                  ?.map((a) => _unescapeHtml((a['name'] ?? '').toString()))
                  .where((s) => s.isNotEmpty)
                  .join(', ') ??
              '';
          final singers = (moreInfo['artistMap']?['artists'] as List<dynamic>?)
                  ?.where((a) => a is Map<String, dynamic> && a['role'] != 'starring')
                  .map((a) => _unescapeHtml((a['name'] ?? '').toString()))
                  .where((s) => s.isNotEmpty)
                  .join(', ') ??
              '';
          final fallbackArtist = rawSubtitle.contains(' - ')
              ? rawSubtitle.split(' - ').first.trim()
              : rawSubtitle;
          final candArtist = [
            primaryArtists,
            featuredArtists,
            singers,
            _unescapeHtml((song['primary_artists'] ?? song['singers'] ?? '').toString()),
            if (primaryArtists.isEmpty && singers.isEmpty) fallbackArtist,
          ].where((s) => s.trim().isNotEmpty).join(', ');

          final candDurSec = int.tryParse(moreInfo['duration']?.toString() ?? '') ?? 0;
          final score = RedomiTrackMatcher.scoreRaw(
            targetTitle: track.title,
            targetArtist: track.artist,
            targetDuration: track.duration > Duration.zero ? track.duration : null,
            targetAlbum: track.album,
            candTitle: rawTitle,
            candArtist: candArtist,
            candDuration: candDurSec > 0 ? Duration(seconds: candDurSec) : null,
            candAlbum: rawAlbum.isNotEmpty ? rawAlbum : null,
          );
          if (score < 0.68) continue;

          final hasLyrics = moreInfo['has_lyrics'] == 'true' ||
              moreInfo['has_lyrics'] == true ||
              song['has_lyrics'] == 'true' ||
              song['has_lyrics'] == true;
          final weighted = score + (hasLyrics ? 0.05 : 0.0);
          if (weighted > bestScore) {
            final lid = moreInfo['lyrics_id']?.toString().trim();
            final pid = (lid != null && lid.isNotEmpty && lid != 'null')
                ? lid
                : song['id']?.toString();
            if (pid != null && pid.isNotEmpty) {
              bestScore = weighted;
              bestPid = pid;
            }
          }
        }
        if (bestPid != null) return bestPid;
      }

      // Fallback: autocomplete endpoint (strictly validated; never blindly pick first result)
      final acUri = Uri.parse(
        'https://www.jiosaavn.com/api.php?__call=autocomplete.get&query=${Uri.encodeComponent(cleanTitle)}&_format=json&_marker=0&ctx=web6dot0',
      );
      final acReq = await _httpClient.getUrl(acUri).timeout(const Duration(seconds: 4));
      acReq.headers.set('User-Agent', _userAgent);
      final acRes = await acReq.close().timeout(const Duration(seconds: 4));
      if (acRes.statusCode == 200) {
        final acBody = await acRes.transform(utf8.decoder).join().timeout(const Duration(seconds: 4));
        final acJson = jsonDecode(acBody) as Map<String, dynamic>;
        final songsObj = acJson['songs'];
        if (songsObj is Map<String, dynamic>) {
          final songList = (songsObj['data'] as List<dynamic>?)?.cast<Map<String, dynamic>>() ?? [];
          double bestScore = -1.0;
          String? bestPid;
          for (final song in songList) {
            final moreInfo = song['more_info'] as Map<String, dynamic>? ?? {};
            final rawTitle = _unescapeHtml((song['title'] ?? '').toString());
            final rawArtist = _unescapeHtml(
              (moreInfo['primary_artists'] ?? moreInfo['singers'] ?? song['description'] ?? '').toString(),
            );
            final rawAlbum = _unescapeHtml((moreInfo['album'] ?? '').toString());
            final score = RedomiTrackMatcher.scoreRaw(
              targetTitle: track.title,
              targetArtist: track.artist,
              targetDuration: track.duration > Duration.zero ? track.duration : null,
              targetAlbum: track.album,
              candTitle: rawTitle,
              candArtist: rawArtist,
              candAlbum: rawAlbum.isNotEmpty ? rawAlbum : null,
            );
            if (score >= 0.72 && score > bestScore) {
              final pid = song['id']?.toString();
              if (pid != null && pid.isNotEmpty) {
                bestScore = score;
                bestPid = pid;
              }
            }
          }
          if (bestPid != null) return bestPid;
        }
      }

      return null;
    } catch (_) {
      return null;
    }
  }

  String _sanitizeLyrics(String raw) {
    return raw
        .replaceAll(RegExp(r'<br\s*/?>', caseSensitive: false), '\n')
        .replaceAll(RegExp(r'<[^>]+>'), '')
        .replaceAll('&quot;', '"')
        .replaceAll('&amp;', '&')
        .replaceAll('&#039;', "'")
        .replaceAll('&apos;', "'")
        .replaceAll('&lt;', '<')
        .replaceAll('&gt;', '>')
        .replaceAll(RegExp(r'\n{3,}'), '\n\n')
        .trim();
  }

  String _unescapeHtml(String raw) {
    return raw
        .replaceAll('&quot;', '"')
        .replaceAll('&amp;', '&')
        .replaceAll('&#039;', "'")
        .replaceAll('&apos;', "'")
        .replaceAll('&lt;', '<')
        .replaceAll('&gt;', '>')
        .replaceAll('&nbsp;', ' ')
        .trim();
  }
}
