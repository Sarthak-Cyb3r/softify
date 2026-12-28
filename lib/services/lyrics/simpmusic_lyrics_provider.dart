import 'dart:convert';
import 'dart:io';

import '../../data/lyrics/lrclib_lyrics_provider.dart';
import '../../domain/entities/track.dart';
import '../../domain/ports/i_lyrics_provider.dart';

/// SimpMusic open lyrics provider (https://github.com/maxrave-dev/SimpMusic).
/// Supports direct YouTube videoId lookups and title/artist search fallback.
class SimpMusicLyricsProvider implements ILyricsProvider {
  static const _base = 'https://api-lyrics.simpmusic.org/v1';

  final HttpClient _client;

  SimpMusicLyricsProvider({HttpClient? httpClient})
      : _client = httpClient ??
            (HttpClient()..connectionTimeout = const Duration(milliseconds: 2500));

  @override
  Future<SyncedLyrics?> getLyrics(Track track) async {
    try {
      // 1. Direct videoId lookup when track originates from YT / YTM
      final vid = _extractVideoId(track);
      if (vid != null) {
        final direct = await _fetchJson(Uri.parse('$_base/$vid'));
        final parsed = _parseResponse(direct, track.id);
        if (parsed != null) return parsed;
      }

      // 2. Metadata search fallback
      final q = Uri.encodeQueryComponent('${track.title} ${track.artist}'.trim());
      final search = await _fetchJson(Uri.parse('$_base/search?q=$q&limit=5'));
      return _parseResponse(search, track.id);
    } catch (_) {
      return null;
    }
  }

  String? _extractVideoId(Track track) {
    final s = track.sourceId;
    if (s.startsWith('yt_')) return s.substring(3);
    if (s.startsWith('ytm_')) return s.substring(4);
    if (track.id.startsWith('ytm_')) return track.id.substring(4);
    return null;
  }

  Future<dynamic> _fetchJson(Uri uri) async {
    final req = await _client.getUrl(uri).timeout(const Duration(milliseconds: 2500));
    req.headers.set('Accept', 'application/json');
    req.headers.set('User-Agent', 'Softify/5.0');
    final resp = await req.close().timeout(const Duration(milliseconds: 2500));
    if (resp.statusCode != 200) return null;
    final body = await resp.transform(utf8.decoder).join();
    return jsonDecode(body);
  }

  SyncedLyrics? _parseResponse(dynamic json, String trackId) {
    final list = switch (json) {
      final List l => l,
      final Map m when m['data'] is List => m['data'] as List,
      final Map m when m['data'] is Map => [m['data']],
      final Map m => [m],
      _ => const [],
    };
    for (final item in list) {
      if (item is! Map) continue;
      final synced = (item['syncedLyrics'] ?? item['synced_lyrics']) as String?;
      final plain = (item['plainLyric'] ?? item['plainLyrics'] ?? item['plain_lyrics']) as String?;
      if (synced != null && synced.trim().isNotEmpty) {
        final lines = LrclibLyricsProvider.parseLrc(synced);
        if (lines.isNotEmpty) {
          return SyncedLyrics(
            trackId: trackId,
            lines: lines,
            plainLyrics: plain,
            rawLrc: synced,
            syncType: 'LINE_SYNCED',
            providerName: 'simpmusic',
          );
        }
      }
      if (plain != null && plain.trim().isNotEmpty) {
        return SyncedLyrics(
          trackId: trackId,
          lines: const [],
          plainLyrics: plain.trim(),
          syncType: 'UNSYNCED',
          providerName: 'simpmusic',
        );
      }
    }
    return null;
  }
}
