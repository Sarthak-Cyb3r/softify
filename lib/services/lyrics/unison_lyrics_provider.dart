import 'dart:convert';
import 'dart:io';

import '../../data/lyrics/lrclib_lyrics_provider.dart';
import '../../domain/entities/track.dart';
import '../../domain/ports/i_lyrics_provider.dart';
import 'ttml_parser.dart';

/// Crowdsourced lyrics provider backed by Better Lyrics Unison
/// (https://github.com/better-lyrics/unison — https://unison.betterlyrics.org).
///
/// Serves community-ranked syllable-synced TTML and line-synced LRC lyrics.
class UnisonLyricsProvider implements ILyricsProvider {
  static const _base = 'https://unison.betterlyrics.org';

  final HttpClient _client;

  UnisonLyricsProvider({HttpClient? httpClient})
      : _client = httpClient ??
            (HttpClient()
              ..connectionTimeout = const Duration(milliseconds: 2400)
              ..idleTimeout = const Duration(seconds: 20));

  @override
  Future<SyncedLyrics?> getLyrics(Track track) async {
    try {
      // 1. Direct YouTube videoId lookup when available
      final vid = _extractVideoId(track);
      if (vid != null) {
        final direct = await _query(
          Uri.parse('$_base/getLyrics').replace(queryParameters: {'v': vid}),
          track.id,
        );
        if (direct != null) return direct;
      }

      // 2. Title/artist/duration/album lookup
      final params = <String, String>{
        's': track.title.trim(),
        'a': track.artist.trim(),
      };
      if (track.duration.inSeconds > 0) {
        params['d'] = track.duration.inSeconds.toString();
      }
      final album = (track.album ?? '').trim();
      if (album.isNotEmpty) {
        params['album'] = album;
      }
      return await _query(
        Uri.parse('$_base/getLyrics').replace(queryParameters: params),
        track.id,
      );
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

  Future<SyncedLyrics?> _query(Uri uri, String trackId) async {
    final req =
        await _client.getUrl(uri).timeout(const Duration(milliseconds: 2500));
    req.headers.set('Accept', 'application/json');
    req.headers.set('User-Agent', 'Softify/5.0 (Unison client)');
    final resp = await req.close().timeout(const Duration(milliseconds: 2500));
    if (resp.statusCode != 200) {
      await resp.drain<void>();
      return null;
    }

    final body = await resp.transform(utf8.decoder).join();
    final json = jsonDecode(body);
    if (json is! Map) return null;

    final raw = (json['lyrics'] ?? '').toString();
    if (raw.trim().isEmpty) return null;
    final format = (json['format'] ?? '').toString().toLowerCase();

    if (format == 'ttml' || raw.contains('<tt') || raw.contains('<p ')) {
      final parsed = TTMLParser.parseTTML(raw);
      if (parsed.isNotEmpty) {
        return TTMLParser.toSyncedLyrics(
          trackId,
          parsed,
          providerName: 'Unison',
        );
      }
    }

    final lines = LrclibLyricsProvider.parseLrc(raw);
    if (lines.isNotEmpty) {
      return SyncedLyrics(
        trackId: trackId,
        lines: lines,
        rawLrc: raw,
        syncType: 'LINE_SYNCED',
        providerName: 'Unison',
      );
    }

    return SyncedLyrics(
      trackId: trackId,
      lines: const [],
      plainLyrics: raw.trim(),
      syncType: 'UNSYNCED',
      providerName: 'Unison',
    );
  }
}
