import 'dart:async';

import 'package:just_audio/just_audio.dart';
import 'package:rxdart/rxdart.dart';
import 'package:softify/data/player/softify_audio_player.dart';
import 'package:softify/domain/entities/audio_quality_preset.dart';
import 'package:softify/domain/entities/download_item.dart';
import 'package:softify/domain/entities/stream_info.dart';
import 'package:softify/domain/entities/track.dart';
import 'package:softify/domain/ports/i_catalog_repository.dart';
import 'package:softify/domain/ports/i_download_repository.dart';
import 'package:softify/domain/ports/i_stream_resolver.dart';

class AdversarialFakePlayer implements ISoftifyAudioPlayer {
  final List<String> loadedUrls = [];
  final List<Duration?> loadedInitialPositions = [];
  final List<String> preloadedUrls = [];
  bool _playing = false;
  ProcessingState _state = ProcessingState.idle;
  Duration _position = Duration.zero;
  Duration? _duration = const Duration(seconds: 180);
  double _volume = 1.0;
  double _speed = 1.0;
  String? _preloaded;

  final _stateCtrl =
      BehaviorSubject<PlayerState>.seeded(PlayerState(false, ProcessingState.idle));
  final _eventCtrl = PublishSubject<PlaybackEvent>();
  final _posCtrl = BehaviorSubject<Duration>.seeded(Duration.zero);
  final _bufCtrl = BehaviorSubject<Duration>.seeded(Duration.zero);
  final _durCtrl = BehaviorSubject<Duration?>.seeded(const Duration(seconds: 180));
  final _volCtrl = BehaviorSubject<double>.seeded(1.0);
  final _spdCtrl = BehaviorSubject<double>.seeded(1.0);

  void emitCompleted() {
    _state = ProcessingState.completed;
    _stateCtrl.add(PlayerState(_playing, ProcessingState.completed));
  }

  void setFakePosition(Duration pos) {
    _position = pos;
    _posCtrl.add(pos);
  }

  @override
  bool get playing => _playing;
  @override
  ProcessingState get processingState => _state;
  @override
  Duration get position => _position;
  @override
  Duration get bufferedPosition => _position;
  @override
  Duration? get duration => _duration;
  @override
  double get speed => _speed;
  @override
  double get volume => _volume;
  @override
  bool get hasPreloadedNext => _preloaded != null;
  @override
  bool get isCrossfading => false;
  @override
  String? get preloadedSource => _preloaded;

  @override
  Stream<PlayerState> get playerStateStream => _stateCtrl.stream;
  @override
  Stream<PlaybackEvent> get playbackEventStream => _eventCtrl.stream;
  @override
  Stream<Duration> get positionStream => _posCtrl.stream;
  @override
  Stream<Duration> get bufferedPositionStream => _bufCtrl.stream;
  @override
  Stream<Duration?> get durationStream => _durCtrl.stream;
  @override
  Stream<double> get speedStream => _spdCtrl.stream;
  @override
  Stream<double> get volumeStream => _volCtrl.stream;

  @override
  Future<Duration?> setUrl(
    String url, {
    Map<String, String>? headers,
    Duration? initialPosition,
  }) async {
    loadedUrls.add(url);
    loadedInitialPositions.add(initialPosition);
    _position = initialPosition ?? Duration.zero;
    _posCtrl.add(_position);
    _state = ProcessingState.ready;
    _stateCtrl.add(PlayerState(_playing, _state));
    return _duration;
  }

  @override
  Future<Duration?> setFilePath(String path, {Duration? initialPosition}) =>
      setUrl(path, initialPosition: initialPosition);

  @override
  Future<void> play() async {
    _playing = true;
    _state = ProcessingState.ready;
    _stateCtrl.add(PlayerState(true, _state));
  }

  @override
  Future<void> pause() async {
    _playing = false;
    _stateCtrl.add(PlayerState(false, _state));
  }

  @override
  Future<void> stop() async {
    _playing = false;
    _state = ProcessingState.idle;
    _position = Duration.zero;
    _stateCtrl.add(PlayerState(false, _state));
  }

  @override
  Future<void> seek(Duration position) async {
    _position = position;
    _posCtrl.add(position);
  }

  @override
  Future<void> setSpeed(double speed) async {
    _speed = speed;
    _spdCtrl.add(speed);
  }

  @override
  Future<void> setVolume(double volume) async {
    _volume = volume;
    _volCtrl.add(volume);
  }

  @override
  Future<void> preloadNextUrl(String url, {Map<String, String>? headers}) async {
    _preloaded = url;
    preloadedUrls.add(url);
  }

  @override
  Future<void> preloadNextFilePath(String path) => preloadNextUrl(path);

  @override
  Future<void> playPreloadedNext({Duration crossfade = Duration.zero}) async {
    final src = _preloaded;
    _preloaded = null;
    if (src != null) await setUrl(src);
    await play();
  }

  @override
  void clearPreloadedNext() => _preloaded = null;

  @override
  Future<void> setEqualizerEnabled(bool enabled) async {}
  @override
  Future<void> setEqualizerBands(List<double> gains) async {}
  @override
  Future<void> setLoudnessEnhancerGain(double gain) async {}
  @override
  Future<void> setBassBoost(double boost) async {}
  @override
  Future<List<double>> getBandFrequencies() async =>
      const [60, 230, 910, 3600, 14000];

  @override
  Future<void> dispose() async {
    await _stateCtrl.close();
    await _eventCtrl.close();
    await _posCtrl.close();
    await _bufCtrl.close();
    await _durCtrl.close();
    await _volCtrl.close();
    await _spdCtrl.close();
  }
}

class ProgrammableStreamResolver implements IStreamResolver {
  Future<StreamInfo> Function(Track track, bool forceFresh)? onResolve;
  final List<(String id, bool forceFresh)> calls = [];

  @override
  Future<StreamInfo> resolve(
    Track track, {
    AudioQualityPreset quality = AudioQualityPreset.standard,
    bool forceFresh = false,
  }) async {
    calls.add((track.id, forceFresh));
    if (onResolve != null) return onResolve!(track, forceFresh);
    return StreamInfo(
      url: Uri.parse('https://example.com/${track.id}.m4a'),
      container: 'm4a',
      bitrate: 320000,
      codec: 'aac',
      expiresAt: DateTime.now().add(const Duration(hours: 2)),
      providerName: 'fake',
    );
  }

  @override
  Future<void> prefetch(
    Track track, {
    AudioQualityPreset quality = AudioQualityPreset.standard,
  }) async {}
}

class EmptyDownloadRepo implements IDownloadRepository {
  @override
  Future<void> queueDownload(
    Track track, {
    AudioQualityPreset quality = AudioQualityPreset.standard,
  }) async {}
  @override
  Future<void> pauseDownload(String trackId) async {}
  @override
  Future<void> resumeDownload(String trackId) async {}
  @override
  Future<void> cancelDownload(String trackId) async {}
  @override
  Future<void> deleteDownload(String trackId) async {}
  @override
  Stream<List<DownloadItem>> watchDownloads() => Stream.value(const []);
  @override
  Stream<DownloadItem?> watchDownload(String trackId) => const Stream.empty();
  @override
  Future<DownloadItem?> getDownload(String trackId) async => null;
  @override
  Future<bool> isDownloaded(String trackId) async => false;
  @override
  Future<String?> getDownloadedFilePath(String trackId) async => null;
  @override
  Future<({int verified, int pruned})> verifyAndRepairDownloads() async =>
      (verified: 0, pruned: 0);
  @override
  Future<void> dispose() async {}
}

class ProgrammableCatalogRepo implements ICatalogRepository {
  Future<List<Track>> Function(Track track)? onRelated;
  Future<List<Track>> Function(String query)? onSearch;
  int relatedCalls = 0;
  int searchCalls = 0;

  @override
  Future<List<Track>> getRelatedTracks(Track track, {int limit = 15}) async {
    relatedCalls++;
    if (onRelated != null) return onRelated!(track);
    return const [];
  }

  @override
  Future<List<Track>> search(String query, {int limit = 20}) async {
    searchCalls++;
    if (onSearch != null) return onSearch!(query);
    return const [];
  }

  @override
  Future<List<Track>> getTrendingTracks({int limit = 30}) async => const [];
  @override
  Future<List<String>> getSearchSuggestions(String query) async => const [];
  @override
  Future<List<Track>> getArtistTracks(String artist, {int limit = 25}) async => const [];
  @override
  Future<List<Track>> getAlbumTracks(String album, String artist, {int limit = 25}) async => const [];
}
