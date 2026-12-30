import 'package:drift/native.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:softify/data/database/app_database.dart';
import 'package:softify/data/player/softify_audio_handler.dart';
import 'package:softify/data/repositories/drift_library_repository.dart';
import 'package:softify/domain/entities/track.dart';

import 'test_fakes.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  late AppDatabase db;
  late DriftLibraryRepository repo;
  late AdversarialFakePlayer player;
  late ProgrammableStreamResolver resolver;
  late EmptyDownloadRepo downloads;

  const t1 = Track(id: 'q-1', sourceId: 'qs-1', title: 'One', artist: 'A', duration: Duration(seconds: 180));
  const t2 = Track(id: 'q-2', sourceId: 'qs-2', title: 'Two', artist: 'B', duration: Duration(seconds: 180));
  const t3 = Track(id: 'q-3', sourceId: 'qs-3', title: 'Three', artist: 'C', duration: Duration(seconds: 180));

  setUp(() {
    db = AppDatabase(NativeDatabase.memory());
    repo = DriftLibraryRepository(db);
    player = AdversarialFakePlayer();
    resolver = ProgrammableStreamResolver();
    downloads = EmptyDownloadRepo();
  });

  tearDown(() async => db.close());

  test('playTrack(single) resets _unshuffledQueue so shuffle toggle never resurrects old queue', () async {
    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      autoRestoreState: false,
    );

    await handler.setQueue([t1, t2, t3], startIndex: 0);
    await handler.playTrack(t2);
    await handler.setShuffleEnabled(true);
    await handler.setShuffleEnabled(false);

    expect(handler.currentQueue.map((e) => e.id).toList(), ['q-2']);
    await handler.dispose();
  });

  test('duplicate track IDs survive shuffle ON and OFF without silent loss', () async {
    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      autoRestoreState: false,
    );

    await handler.setQueue([t1, t2, t1], startIndex: 0);
    await handler.setShuffleEnabled(true);
    expect(handler.currentQueue.length, 3);
    expect(handler.currentTrack?.id, 'q-1');
    await handler.setShuffleEnabled(false);
    expect(handler.currentQueue.length, 3);
    await handler.dispose();
  });

  test('concurrent manual skipToNext and completion event do not double-skip a track', () async {
    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      autoRestoreState: false,
    );

    await handler.setQueue([t1, t2, t3], startIndex: 0);
    final skipFut = handler.skipToNext();
    player.emitCompleted();
    await skipFut;
    await Future<void>.delayed(const Duration(milliseconds: 50));

    expect(handler.currentIndex, 1, reason: 'must advance to index 1, never skip to index 2');
    expect(handler.currentTrack?.id, 'q-2');
    await handler.dispose();
  });

  test('reorderQueue clears stale preloaded next track', () async {
    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      autoRestoreState: false,
    );

    await handler.setQueue([t1, t2, t3], startIndex: 0);
    await Future<void>.delayed(const Duration(milliseconds: 60));
    await handler.reorderQueue(2, 1);
    await Future<void>.delayed(const Duration(milliseconds: 60));

    expect(handler.currentQueue.map((e) => e.id).toList(), ['q-1', 'q-3', 'q-2']);
    expect(player.preloadedUrls.last, 'https://example.com/q-3.m4a');
    await handler.dispose();
  });
}
