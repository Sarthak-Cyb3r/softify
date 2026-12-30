import 'dart:async';

import 'package:drift/native.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:softify/data/database/app_database.dart';
import 'package:softify/data/player/softify_audio_handler.dart';
import 'package:softify/data/repositories/drift_library_repository.dart';
import 'package:softify/domain/entities/audio_repeat_mode.dart';
import 'package:softify/domain/entities/track.dart';

import 'test_fakes.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  late AppDatabase db;
  late DriftLibraryRepository repo;
  late AdversarialFakePlayer player;
  late ProgrammableStreamResolver resolver;
  late EmptyDownloadRepo downloads;

  const t1 = Track(id: 'id-1', sourceId: 'src-1', title: 'Song One', artist: 'Artist A', duration: Duration(seconds: 180));
  const t2 = Track(id: 'id-2', sourceId: 'src-2', title: 'Song Two', artist: 'Artist B', duration: Duration(seconds: 200));
  const t3 = Track(id: 'id-3', sourceId: 'src-3', title: 'Song Three', artist: 'Artist C', duration: Duration(seconds: 210));
  const pod = Track(id: 'podcast_1', sourceId: 'podcast_1', title: 'Ep 1', artist: 'Host', duration: Duration(seconds: 1800));

  setUp(() {
    db = AppDatabase(NativeDatabase.memory());
    repo = DriftLibraryRepository(db);
    player = AdversarialFakePlayer();
    resolver = ProgrammableStreamResolver();
    downloads = EmptyDownloadRepo();
  });

  tearDown(() async => db.close());

  test('background prefetch appends autoplay tracks AND preloads next stream', () async {
    final catalog = ProgrammableCatalogRepo()
      ..onRelated = (_) async => [t2, t3];

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      catalogRepo: catalog,
      autoRestoreState: false,
    );

    await handler.playTrack(t1);
    await Future<void>.delayed(const Duration(milliseconds: 120));

    expect(handler.currentQueue.map((e) => e.id).toList(), ['id-1', 'id-2', 'id-3']);
    expect(player.preloadedUrls, contains('https://example.com/id-2.m4a'));
    await handler.dispose();
  });

  test('EOF awaits in-flight background recommendation fetch instead of double-fetching or stopping', () async {
    final completer = Completer<List<Track>>();
    final requestedIds = <String>[];
    final catalog = ProgrammableCatalogRepo();
    catalog.onRelated = (t) {
      requestedIds.add(t.id);
      if (t.id == 'id-1') return completer.future;
      return Future.value(const []);
    };

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      catalogRepo: catalog,
      autoRestoreState: false,
    );

    await handler.playTrack(t1);
    await Future<void>.delayed(const Duration(milliseconds: 30));

    final advanceFut = handler.skipToNext();
    await Future<void>.delayed(const Duration(milliseconds: 30));
    completer.complete([t2]);
    await advanceFut;

    expect(
      requestedIds.where((id) => id == 'id-1').length,
      1,
      reason: 'must reuse in-flight recommendation request for seed track id-1',
    );
    expect(handler.currentTrack?.id, 'id-2');
    expect(player.playing, isTrue);
    await handler.dispose();
  });

  test('getRelatedTracks failure falls back to artist search without stopping', () async {
    final catalog = ProgrammableCatalogRepo();
    catalog.onRelated = (_) async => throw Exception('upstream 503');
    catalog.onSearch = (_) async => [t1, t2];

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      catalogRepo: catalog,
      autoRestoreState: false,
    );

    await handler.playTrack(t1);
    await handler.skipToNext();

    expect(catalog.searchCalls, greaterThanOrEqualTo(1));
    expect(handler.currentTrack?.id, 'id-2');
    expect(player.playing, isTrue);
    await handler.dispose();
  });

  test('both getRelatedTracks and search failing stops cleanly without hanging', () async {
    final catalog = ProgrammableCatalogRepo();
    catalog.onRelated = (_) async => throw Exception('timeout');
    catalog.onSearch = (_) async => throw Exception('offline');

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      catalogRepo: catalog,
      autoRestoreState: false,
    );

    await handler.playTrack(t1);
    await handler.skipToNext();

    expect(player.playing, isFalse);
    await handler.dispose();
  });

  test('dedups autoplay tracks by both id and sourceId', () async {
    const dupId = Track(id: 'id-1', sourceId: 'different-src', title: 'Song One Dup', artist: 'Artist A', duration: Duration(seconds: 180));
    const dupSrc = Track(id: 'different-id', sourceId: 'src-1', title: 'Song One Dup 2', artist: 'Artist A', duration: Duration(seconds: 180));
    final catalog = ProgrammableCatalogRepo()
      ..onRelated = (_) async => [dupId, dupSrc, t2];

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      catalogRepo: catalog,
      autoRestoreState: false,
    );

    await handler.playTrack(t1);
    await Future<void>.delayed(const Duration(milliseconds: 100));

    expect(handler.currentQueue.map((e) => e.id).toList(), ['id-1', 'id-2']);
    await handler.dispose();
  });

  test('turning repeat off on last track triggers autoplay prefetch', () async {
    final catalog = ProgrammableCatalogRepo()
      ..onRelated = (_) async => [t2];

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      catalogRepo: catalog,
      autoRestoreState: false,
    );

    await handler.setAudioRepeatMode(AudioRepeatMode.one);
    await handler.playTrack(t1);
    await Future<void>.delayed(const Duration(milliseconds: 60));
    expect(handler.currentQueue.length, 1);

    await handler.setAudioRepeatMode(AudioRepeatMode.off);
    await Future<void>.delayed(const Duration(milliseconds: 100));
    expect(handler.currentQueue.map((e) => e.id).toList(), ['id-1', 'id-2']);
    await handler.dispose();
  });

  test('addToQueue on a multi-track queue prefetches next track when added at currentIndex + 1', () async {
    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      autoRestoreState: false,
    );

    await handler.setQueue([t1, t2], startIndex: 1);
    player.preloadedUrls.clear();
    await handler.addToQueue(t3);
    await Future<void>.delayed(const Duration(milliseconds: 80));

    expect(player.preloadedUrls, contains('https://example.com/id-3.m4a'));
    await handler.dispose();
  });

  test('podcast track never triggers music autoplay', () async {
    final catalog = ProgrammableCatalogRepo()
      ..onRelated = (_) async => [t2];

    final handler = SoftifyAudioHandler(
      player: player,
      streamResolver: resolver,
      libraryRepo: repo,
      downloadRepo: downloads,
      catalogRepo: catalog,
      autoRestoreState: false,
    );

    await handler.playTrack(pod);
    await Future<void>.delayed(const Duration(milliseconds: 80));
    expect(catalog.relatedCalls, 0);
    await handler.skipToNext();
    expect(player.playing, isFalse);
    await handler.dispose();
  });
}
