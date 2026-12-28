import 'dart:convert';
import 'dart:io';

import '../../domain/entities/track.dart';
import '../../domain/ports/i_lyrics_provider.dart';

/// LyricsPlus / YouLy+ multi-source provider (https://github.com/ibratabian17/LyricsPlus).
/// Returns word-timed / syllable-synced lyrics when available across public instances.
class LyricsPlusLyricsProvider implements ILyricsProvider {
  static const _instances = <String>[
    'https://lyricsplus.binimum.org',
    'https://lyricsplus.atomix.one',
    'https://lyricsplus-seven.vercel.app',
  ];

  final HttpClient _client;

  LyricsPlusLyricsProvider({HttpClient? httpClient})
      : _client = httpClient ??
            (HttpClient()..connectionTimeout = const Duration(milliseconds: 2200));

  @override
  Future<SyncedLyrics?> getLyrics(Track track) async {
    final title = Uri.encodeQueryComponent(track.title.trim());
    final artist = Uri.encodeQueryComponent(track.artist.trim());
    final album = Uri.encodeQueryComponent((track.album ?? '').trim());
    final durationSec = track.duration.inSeconds;

    for (final base in _instances) {
      try {
        final uri = Uri.parse(
          '$base/v2/lyrics/get?title=$title&artist=$artist&album=$album&duration=$durationSec',
        );
        final req = await _client.getUrl(uri).timeout(const Duration(milliseconds: 2400));
        req.headers.set('Accept', 'application/json');
        req.headers.set('User-Agent', 'Softify/5.0');
        final resp = await req.close().timeout(const Duration(milliseconds: 2400));
        if (resp.statusCode != 200) continue;

        final body = await resp.transform(utf8.decoder).join();
        final data = jsonDecode(body);
        if (data is! Map || data['lyrics'] is! List) continue;

        final rawLines = data['lyrics'] as List;
        final lines = <LyricLine>[];
        bool hasSyllables = false;

        for (final item in rawLines) {
          if (item is! Map) continue;
          final text = (item['text'] ?? '').toString().trim();
          final timeMs = (item['time'] as num?)?.toInt();
          if (timeMs == null || text.isEmpty) continue;

          final words = <LyricWord>[];
          final rawSyl = item['syllabus'];
          if (rawSyl is List && rawSyl.isNotEmpty) {
            hasSyllables = true;
            for (final s in rawSyl) {
              if (s is! Map) continue;
              final st = (s['text'] ?? '').toString();
              final sTime = (s['time'] as num?)?.toInt() ?? timeMs;
              final sDur = (s['duration'] as num?)?.toInt() ?? 0;
              words.add(
                LyricWord(
                  timestamp: Duration(milliseconds: sTime),
                  text: st,
                  duration: Duration(milliseconds: sDur),
                ),
              );
            }
          }

          lines.add(
            LyricLine(
              timestamp: Duration(milliseconds: timeMs),
              text: text,
              words: words.isNotEmpty ? words : null,
            ),
          );
        }

        if (lines.isNotEmpty) {
          return SyncedLyrics(
            trackId: track.id,
            lines: lines,
            syncType: hasSyllables ? 'SYLLABLE_SYNCED' : 'LINE_SYNCED',
            providerName: 'lyricsplus',
          );
        }
      } catch (_) {
        // Try next public instance
      }
    }
    return null;
  }
}
