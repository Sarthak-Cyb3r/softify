import 'package:flutter_test/flutter_test.dart';
import 'package:softify/data/lyrics/composite_lyrics_provider.dart';
import 'package:softify/domain/entities/track.dart';
import 'package:softify/domain/ports/i_lyrics_provider.dart';

class _StubLyricsProvider implements ILyricsProvider {
  final SyncedLyrics? value;
  const _StubLyricsProvider(this.value);

  @override
  Future<SyncedLyrics?> getLyrics(Track track) async => value;
}

void main() {
  const princeTrack = Track(
    id: 'spotify_prince',
    sourceId: 'spotify_prince',
    title: 'Tere Liye',
    artist: 'Sachin Gupta, Atif Aslam, Shreya Ghoshal',
    album: 'Prince',
    duration: Duration(milliseconds: 279826),
  );

  test('plain lyrics in Tier 1 NEVER shadow real synced lyrics from another provider', () async {
    final provider = CompositeLyricsProvider(
      curated: const _StubLyricsProvider(null),
      primary: const _StubLyricsProvider(
        SyncedLyrics(
          trackId: 'spotify_prince',
          lines: [],
          plainLyrics: 'Wrong plain fallback line 1\nLine 2',
          syncType: 'UNSYNCED',
          providerName: 'LRCLIB-Plain',
        ),
      ),
      netease: const _StubLyricsProvider(
        SyncedLyrics(
          trackId: 'spotify_prince',
          lines: [
            LyricLine(timestamp: Duration(seconds: 12), text: 'Real synced line 1'),
            LyricLine(timestamp: Duration(seconds: 260), text: 'Real synced outro'),
          ],
          rawLrc: '[00:12.00]Real synced line 1\n[04:20.00]Real synced outro',
          syncType: 'LINE_SYNCED',
          providerName: 'NetEase',
        ),
      ),
      secondary: const _StubLyricsProvider(null),
      saavn: const _StubLyricsProvider(null),
      fallback: const _StubLyricsProvider(null),
    );

    final result = await provider.getLyrics(princeTrack);
    expect(result, isNotNull);
    expect(result!.providerName, 'NetEase');
    expect(result.isSynced, isTrue);
  });

  test('synced lyrics with wildly mismatched duration are rejected', () async {
    final provider = CompositeLyricsProvider(
      curated: const _StubLyricsProvider(null),
      primary: const _StubLyricsProvider(
        SyncedLyrics(
          trackId: 'spotify_prince',
          lines: [
            LyricLine(timestamp: Duration(seconds: 5), text: 'Veer-Zaara line'),
            LyricLine(timestamp: Duration(seconds: 340), text: 'Way too long outro'),
          ],
          rawLrc: '[00:05.00]Veer-Zaara line\n[05:40.00]Way too long outro',
          syncType: 'LINE_SYNCED',
          providerName: 'LRCLIB-Wrong',
        ),
      ),
      netease: const _StubLyricsProvider(null),
      secondary: const _StubLyricsProvider(null),
      saavn: const _StubLyricsProvider(null),
      fallback: const _StubLyricsProvider(null),
    );

    final result = await provider.getLyrics(princeTrack);
    expect(result, isNull);
  });

  test('plain fallback is kinetic-paced only when zero providers have synced lyrics', () async {
    final provider = CompositeLyricsProvider(
      curated: const _StubLyricsProvider(null),
      primary: const _StubLyricsProvider(null),
      netease: const _StubLyricsProvider(null),
      secondary: const _StubLyricsProvider(null),
      saavn: const _StubLyricsProvider(
        SyncedLyrics(
          trackId: 'spotify_prince',
          lines: [],
          plainLyrics: 'Line one\nLine two\nLine three',
          syncType: 'UNSYNCED',
          providerName: 'JioSaavn',
        ),
      ),
      fallback: const _StubLyricsProvider(null),
    );

    final result = await provider.getLyrics(princeTrack);
    expect(result, isNotNull);
    expect(result!.providerName, contains('Kinetic Paced'));
    expect(result.lines, isNotEmpty);
  });
}
