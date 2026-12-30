import 'dart:async';

import 'package:drift/native.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:softify/data/database/app_database.dart';
import 'package:softify/data/player/softify_audio_handler.dart';
import 'package:softify/data/repositories/drift_library_repository.dart';
import 'package:softify/domain/entities/stream_info.dart';
import 'package:softify/domain/entities/track.dart';

import 'test_fakes.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  late AppDatabase db;
  late DriftLibraryRepository repo;
  late AdversarialFakePlayer player;
  late ProgrammableStreamResolver resolver;
  late EmptyDownloadRepo downloads;

  const t1 = Track(id: 'r-1', sourceId: 'rs-1', title: 'Track 1', artist: 'A', duration: Duration(seconds: 200));
  const t2 = Track(id: 'r-2', sourceId: 'rs-2', title: 'Track 2', artist: 'B', duration: Duration(seconds: 200));
  const t3 = Track(id: 'r-3', sourceId: 'rs-3', title: 'Track 3', artist: 'C', duration: Duration(seconds: 200));
  const t4 = Track(id: 'r-4', sourceId: 'rs-4', title: 'Track 4', artist: 'D', duration: Duration(seconds: 200));

  setUp(() {
    db = AppDatabase(NativeDatabase.memory());
    repo = DriftLibraryRepository(db);
    player = AdversarialFakePlayer();
    resolver = ProgrammableStreamResolver();
    downloads = EmptyDownloadRepo();
  });

  tearDown(() async {
    // Allow unawaited best-effort saveQueueState writes to drain before closing in-memory SQLite.
    await Future<void>.delayed(const Duration(milliseconds: 80));
    await db.close();
  });

  test('retrying a new track never leaks previous track position onto it', () async {
    bool failedOnce = false;
    resolver.onResolve = (track, forceFresh) async {
      if (track.id == 'r-2' && !forceFresh && !failedOnce) {
        failedOnce = true;
        throw Exception('HTTP 403 expired');
      }
      return StreamInfo(
        url: Uri.parse('https://example.com/${track.id}.m4a'),
        container: 'm4a',
        bitrate: 320000,
        codec: 'aac',
        expiresAt: DateTime.now().add(const Duration(hours: 2)),
        providerName: 'fake',
      );
    };

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      autoRestoreState: false,
    );

    await handler.setQueue([t1, t2], startIndex: 0);
    player.setFakePosition(const Duration(seconds: 145));
    await handler.skipToNext();

    expect(handler.currentTrack?.id, 'r-2');
    expect(
      player.loadedInitialPositions.last,
      isNull,
      reason: 'new track retry must NOT inherit previous track position of 145s',
    );
    await handler.dispose();
  });

  test('three consecutive unrecoverable failures stop cleanly without infinite loop', () async {
    resolver.onResolve = (_, __) async => throw Exception('404 dead');

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      autoRestoreState: false,
    );

    await handler.setQueue([t1, t2, t3, t4], startIndex: 0);
    expect(player.playing, isFalse);
    // 3 tracks × (initial + forceFresh retry) = 6, plus at most 1 eager prefetch attempt = 7
    expect(resolver.calls.length, lessThanOrEqualTo(7));
    await handler.dispose();
  });

  test('rapid track switching discards stale in-flight resolution', () async {
    final slow = Completer<StreamInfo>();
    resolver.onResolve = (track, _) {
      if (track.id == 'r-1') return slow.future;
      return Future.value(
        StreamInfo(
          url: Uri.parse('https://example.com/${track.id}.m4a'),
          container: 'm4a',
          bitrate: 320000,
          codec: 'aac',
          expiresAt: DateTime.now().add(const Duration(hours: 2)),
          providerName: 'fake',
        ),
      );
    };

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      autoRestoreState: false,
    );

    final f1 = handler.playTrack(t1);
    await handler.playTrack(t2);
    slow.complete(
      StreamInfo(
        url: Uri.parse('https://example.com/r-1-stale.m4a'),
        container: 'm4a',
        bitrate: 320000,
        codec: 'aac',
        expiresAt: DateTime.now().add(const Duration(hours: 2)),
        providerName: 'fake',
      ),
    );
    await f1;

    expect(handler.currentTrack?.id, 'r-2');
    expect(player.loadedUrls, isNot(contains('https://example.com/r-1-stale.m4a')));
    await handler.dispose();
  });
}
