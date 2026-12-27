import 'dart:async';
import 'dart:collection';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:just_audio_media_kit/just_audio_media_kit.dart';
import 'package:just_audio_platform_interface/just_audio_platform_interface.dart';
import 'package:media_kit/media_kit.dart';

class _AppLogger {
  final String name;
  const _AppLogger(this.name);
  void fine(String msg) {}
  void finest(String msg) {}
  void info(String msg) {}
  void severe(String msg) {}
}

/// Linux desktop audio backend managing libmpv DSP filters for parametric 10-band equalizer and bass boost.
class SoftifyLinuxAudioBackend {
  static final Map<String, Player> _players = HashMap<String, Player>();
  static final Map<String, String> _lastAppliedFilter = HashMap<String, String>();

  static List<double> _currentGains = [0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0];
  static double _currentBassBoost = 0.0;
  static double _currentLoudnessGain = 0.0;
  static bool _currentEnabled = true;

  // Spatial & FX DSP state
  static bool _reverbEnabled = false;
  static double _reverbMix = 0.35; // 0.0..1.0
  static bool _eightDEnabled = false;
  static double _eightDSpeedHz = 0.18; // 0.05..0.60
  static double _eightDDepth = 0.9; // 0.2..1.0
  static bool _dolbyAtmosEnabled = false;
  static bool _spatial3dEnabled = false;
  static double _spatial3dWidth = 0.65; // 0.0..1.0
  static bool _monoEnabled = false;

  static const List<double> frequencies = [
    31.0,
    62.0,
    125.0,
    250.0,
    500.0,
    1000.0,
    2000.0,
    4000.0,
    8000.0,
    16000.0,
  ];

  static void registerPlayer(String id, Player player) {
    _players[id] = player;
    unawaited(_applyToPlayer(player));
  }

  static void unregisterPlayer(String id) {
    _players.remove(id);
    _lastAppliedFilter.remove(id);
  }

  static Future<void> applyEqualizer({
    required List<double> gains,
    required double bassBoost,
    double loudnessGain = 0.0,
    required bool enabled,
  }) async {
    _currentGains = List.from(gains);
    _currentBassBoost = bassBoost;
    _currentLoudnessGain = loudnessGain;
    _currentEnabled = enabled;

    for (final player in _players.values) {
      await _applyToPlayer(player);
    }
  }

  static Future<void> applySpatialFx({
    required bool reverbEnabled,
    required double reverbMix,
    required bool eightDEnabled,
    required double eightDSpeedHz,
    required double eightDDepth,
    required bool dolbyAtmosEnabled,
    required bool spatial3dEnabled,
    required double spatial3dWidth,
    required bool monoEnabled,
  }) async {
    _reverbEnabled = reverbEnabled;
    _reverbMix = reverbMix.clamp(0.0, 1.0);
    _eightDEnabled = eightDEnabled;
    _eightDSpeedHz = eightDSpeedHz.clamp(0.05, 0.8);
    _eightDDepth = eightDDepth.clamp(0.1, 1.0);
    _dolbyAtmosEnabled = dolbyAtmosEnabled;
    _spatial3dEnabled = spatial3dEnabled;
    _spatial3dWidth = spatial3dWidth.clamp(0.0, 1.0);
    _monoEnabled = monoEnabled;

    for (final player in _players.values) {
      await _applyToPlayer(player);
    }
  }

  static Future<void> _applyToPlayer(Player player) async {
    if (player.platform is! NativePlayer) return;
    final nativePlayer = player.platform as NativePlayer;
    final key = _players.entries
        .firstWhere((e) => identical(e.value, player), orElse: () => MapEntry('', player))
        .key;

    final filterString = buildFilterString(
      gains: _currentGains,
      bassBoost: _currentBassBoost,
      loudnessGain: _currentLoudnessGain,
      enabled: _currentEnabled,
      reverbEnabled: _reverbEnabled,
      reverbMix: _reverbMix,
      eightDEnabled: _eightDEnabled,
      eightDSpeedHz: _eightDSpeedHz,
      eightDDepth: _eightDDepth,
      dolbyAtmosEnabled: _dolbyAtmosEnabled,
      spatial3dEnabled: _spatial3dEnabled,
      spatial3dWidth: _spatial3dWidth,
      monoEnabled: _monoEnabled,
    );

    if (key.isNotEmpty && _lastAppliedFilter[key] == filterString) {
      return;
    }

    try {
      await nativePlayer.setProperty('af', filterString);
      if (key.isNotEmpty) _lastAppliedFilter[key] = filterString;
    } catch (_) {}
  }

  static String buildFilterString({
    required List<double> gains,
    required double bassBoost,
    double loudnessGain = 0.0,
    required bool enabled,
    bool reverbEnabled = false,
    double reverbMix = 0.35,
    bool eightDEnabled = false,
    double eightDSpeedHz = 0.18,
    double eightDDepth = 0.9,
    bool dolbyAtmosEnabled = false,
    bool spatial3dEnabled = false,
    double spatial3dWidth = 0.65,
    bool monoEnabled = false,
  }) {
    final filters = <String>[];
    final hasSpatialFx = reverbEnabled ||
        eightDEnabled ||
        dolbyAtmosEnabled ||
        spatial3dEnabled ||
        monoEnabled;

    if (enabled) {
      bool hasNonZeroGain = bassBoost > 0.001;
      final eqFilters = <String>[];
      for (int i = 0; i < frequencies.length; i++) {
        double g = (i < gains.length) ? gains[i] : 0.0;
        if (i == 0) g += bassBoost * 5.0;
        if (i == 1) g += bassBoost * 2.5;
        if (g.abs() > 0.01) hasNonZeroGain = true;
        final clampedGain = g.clamp(-15.0, 15.0);
        eqFilters.add(
          'equalizer=f=${frequencies[i].toInt()}:width_type=o:width=1:g=${clampedGain.toStringAsFixed(2)}',
        );
      }
      if (hasNonZeroGain) {
        filters.addAll(eqFilters);
      }
    }

    if (loudnessGain > 0.01) {
      final gainDb = (loudnessGain * 6.0).toStringAsFixed(2);
      filters.add('volume=${gainDb}dB');
    }

    // Gentle headroom trim before spatial stages to prevent clipping/tearing
    if (hasSpatialFx) {
      filters.add('volume=-3.0dB');
    }

    // 1. Dolby Atmos-style virtual surround tone (warm sub + silky air)
    if (dolbyAtmosEnabled) {
      filters.add('bass=g=2.6:f=85:w=0.7');
      filters.add('treble=g=2.0:f=9500:w=0.7');
    }

    // 2. Unified stereo widening (never stack two extrastereo filters!)
    if (dolbyAtmosEnabled || (spatial3dEnabled && spatial3dWidth > 0.01)) {
      final double slev = dolbyAtmosEnabled && spatial3dEnabled
          ? (1.28 + spatial3dWidth * 0.55).clamp(1.1, 1.85)
          : (spatial3dEnabled
              ? (1.15 + spatial3dWidth * 0.70).clamp(1.1, 1.85)
              : 1.38);
      filters.add('stereotools=mlev=0.96:slev=${slev.toStringAsFixed(2)}');
    }

    // 3. Mochy-inspired diffused studio reverb BEFORE 8D so the reverb tail orbits cleanly
    //    12ms pre-delay + 4 prime-spaced taps (37/67/113/173 ms) + warmth damping lowpass
    if (reverbEnabled && reverbMix > 0.01) {
      final m = reverbMix.clamp(0.05, 0.90);
      final d1 = (0.14 + m * 0.24).clamp(0.05, 0.42).toStringAsFixed(2);
      final d2 = (0.11 + m * 0.20).clamp(0.04, 0.36).toStringAsFixed(2);
      final d3 = (0.08 + m * 0.16).clamp(0.03, 0.28).toStringAsFixed(2);
      final d4 = (0.05 + m * 0.12).clamp(0.02, 0.22).toStringAsFixed(2);
      final outGain = (0.82 - m * 0.10).clamp(0.68, 0.88).toStringAsFixed(2);
      filters.add('adelay=12|12');
      filters.add('aecho=0.80:$outGain:37|67|113|173:$d1|$d2|$d3|$d4');
      filters.add('lowpass=f=7600');
    }

    // 4. Mochy-spec constant-power 180-deg 8D orbital auto-panning (smooth L <-> R orbit)
    if (eightDEnabled) {
      final hz = eightDSpeedHz.clamp(0.05, 0.50).toStringAsFixed(2);
      final amt = eightDDepth.clamp(0.35, 1.0).toStringAsFixed(2);
      filters.add('apulsator=mode=sine:hz=$hz:amount=$amt:offset_l=0:offset_r=0.5:width=1.0');
    }

    // 5. Mono audio downmix (applied last before limiter for true mono output)
    if (monoEnabled) {
      filters.add('pan=stereo|c0=0.5*c0+0.5*c1|c1=0.5*c0+0.5*c1');
    }

    // 6. Mochy-spec -1 dB (0.89) peak limiter: 5ms attack, 150ms release, level=disabled (zero pumping/tearing!)
    if (hasSpatialFx || filters.isNotEmpty) {
      filters.add('alimiter=limit=0.89:attack=5:release=150:level=disabled');
    }

    if (filters.isEmpty) {
      return '';
    }
    return 'lavfi=[${filters.join(',')}]';
  }
}

/// Custom JustAudioPlatform for Linux desktop exposing active libmpv Player instances.
class SoftifyLinuxMediaKit extends JustAudioPlatform {
  SoftifyLinuxMediaKit();

  static const _logger = _AppLogger('SoftifyLinuxMediaKit');
  final _players = HashMap<String, SoftifyMediaKitPlayer>();
  final _disposingPlayers = HashMap<String, Future<void>>();

  static void ensureInitialized({String? libmpv}) {
    if (Platform.isLinux) {
      JustAudioPlatform.instance = SoftifyLinuxMediaKit();
      MediaKit.ensureInitialized(libmpv: libmpv);
    }
  }

  @override
  Future<AudioPlayerPlatform> init(InitRequest request) async {
    if (_players.containsKey(request.id)) {
      throw PlatformException(
          code: 'error', message: 'Player ${request.id} already exists!');
    }

    _logger.fine('instantiating softify player ${request.id}');
    final player = SoftifyMediaKitPlayer(request.id);
    _players[request.id] = player;
    SoftifyLinuxAudioBackend.registerPlayer(request.id, player.player);
    await player.ready();
    return player;
  }

  @override
  Future<DisposePlayerResponse> disposePlayer(
      DisposePlayerRequest request) async {
    _logger.fine('disposing softify player ${request.id}');
    if (_disposingPlayers.containsKey(request.id)) {
      await _disposingPlayers[request.id]!;
      return DisposePlayerResponse();
    }

    if (!_players.containsKey(request.id)) {
      throw PlatformException(
          code: 'error', message: 'Player ${request.id} doesn\'t exist.');
    }

    SoftifyLinuxAudioBackend.unregisterPlayer(request.id);
    final future = _players[request.id]!.release();
    _players.remove(request.id);
    _disposingPlayers[request.id] = future;
    await future;
    _disposingPlayers.remove(request.id);

    return DisposePlayerResponse();
  }

  @override
  Future<DisposeAllPlayersResponse> disposeAllPlayers(
      DisposeAllPlayersRequest request) async {
    _logger.fine('disposing all softify players');
    if (_players.isNotEmpty) {
      for (final id in _players.keys) {
        SoftifyLinuxAudioBackend.unregisterPlayer(id);
      }
      await Future.wait(_players.values.map((e) => e.release()));
      _players.clear();
    }
    return DisposeAllPlayersResponse();
  }
}

/// Implementation of AudioPlayerPlatform wrapping media_kit's Player and exposing it for native audio filtering.
class SoftifyMediaKitPlayer extends AudioPlayerPlatform {
  static const kErrorCode = 1;

  late final Player _player;
  Player get player => _player;

  late final List<StreamSubscription> _streamSubscriptions;
  final _readyCompleter = Completer<void>();

  Future<void> ready() => _readyCompleter.future;

  static const _logger = _AppLogger('SoftifyMediaKitPlayer');

  final _eventController = StreamController<PlaybackEventMessage>.broadcast();
  final _dataController = StreamController<PlayerDataMessage>.broadcast();

  ProcessingStateMessage _processingState = ProcessingStateMessage.idle;
  Duration _bufferedPosition = Duration.zero;
  Duration _position = Duration.zero;
  Duration? _duration;
  bool _playing = false;
  bool _mediaOpened = false;
  int? _errorCode;
  String? _errorMessage;
  Completer<Duration?>? _loadCompleter;

  int _currentIndex = 0;
  Duration? _setPosition;
  DateTime _lastPositionEmit = DateTime.fromMillisecondsSinceEpoch(0);

  Media? get _currentMedia {
    var medias = _player.state.playlist.medias;
    if (medias.isEmpty) return null;
    return medias[_player.state.playlist.index];
  }

  SoftifyMediaKitPlayer(super.id) {
    _player = Player(
      configuration: PlayerConfiguration(
        pitch: JustAudioMediaKit.pitch,
        protocolWhitelist: JustAudioMediaKit.protocolWhitelist,
        title: JustAudioMediaKit.title,
        bufferSize: 16 * 1024 * 1024,
        logLevel: MPVLogLevel.error,
        ready: () {
          _configureLightweightMpv();
          _readyCompleter.complete();
        },
      ),
    );

    _streamSubscriptions = [
      _player.stream.duration.listen((duration) {
        if (_currentMedia?.extras?['overrideDuration'] != null) return;

        if (_setPosition != null && duration.inSeconds > 0) {
          unawaited(_player.seek(_setPosition!));
          _setPosition = null;
        }
        _updateDuration(duration);
        if (_loadCompleter?.isCompleted != true && duration > Duration.zero) {
          _loadCompleter?.complete(_duration);
        }
        _updatePlaybackEvent();
      }),
      _player.stream.position.listen((position) {
        _position = position;
        final start = _currentMedia?.start;
        if (start != null) _position -= start;
        if (_position < Duration.zero) _position = Duration.zero;
        // Throttle high-frequency mpv ticks to 4 Hz (250 ms) to stop flooding UI & MPRIS D-Bus
        final now = DateTime.now();
        if (now.difference(_lastPositionEmit).inMilliseconds >= 250) {
          _lastPositionEmit = now;
          _updatePlaybackEvent();
        }
      }),
      _player.stream.buffering.listen((isBuffering) {
        final start = _currentMedia?.start;
        if (!isBuffering && start != null && _bufferedPosition <= start) {
          return;
        }
        if (_processingState == ProcessingStateMessage.loading) {
          if (!isBuffering && _mediaOpened) {
            _processingState = ProcessingStateMessage.ready;
            if (_loadCompleter?.isCompleted != true) {
              _loadCompleter?.complete(_duration);
            }
          }
        } else if (_processingState != ProcessingStateMessage.completed ||
            isBuffering) {
          _processingState = isBuffering
              ? ProcessingStateMessage.buffering
              : ProcessingStateMessage.ready;
          if (_duration == null) {
            _updateDuration(_player.state.duration);
          }
        }
        _errorCode = null;
        _errorMessage = null;
        _updatePlaybackEvent();
      }),
      _player.stream.buffer.listen((buffer) {
        _bufferedPosition = buffer;
        final start = _currentMedia?.start;
        if (!_player.state.buffering &&
            _mediaOpened &&
            start != null &&
            _bufferedPosition > start) {
          _processingState = ProcessingStateMessage.ready;
          if (_loadCompleter?.isCompleted != true) {
            _loadCompleter?.complete(_duration);
          }
        }
        _updatePlaybackEvent();
      }),
      _player.stream.volume.listen((volume) {
        _dataController.add(PlayerDataMessage(volume: volume / 100.0));
      }),
      _player.stream.completed.listen((completed) {
        _bufferedPosition = _position = Duration.zero;
        if (completed &&
            _currentIndex == _player.state.playlist.medias.length - 1 &&
            _player.state.playlistMode == PlaylistMode.none) {
          _processingState = ProcessingStateMessage.completed;
        }
        _errorCode = null;
        _errorMessage = null;
        _updatePlaybackEvent();
      }),
      _player.stream.error.listen((error) {
        final errorUri = RegExp(r'Failed to open (.*)\.').firstMatch(error)?[1];
        if (errorUri == null || errorUri == _currentMedia?.uri) {
          _processingState = ProcessingStateMessage.idle;
          _errorCode = kErrorCode;
          _errorMessage = error;
          _updatePlaybackEvent();
        }
        if (_loadCompleter?.isCompleted != true) {
          _loadCompleter?.complete(null);
        }
        _logger.severe('ERROR OCCURRED: $error');
      }),
      _player.stream.playlist.listen((playlist) {
        if (_currentIndex != playlist.index) {
          _bufferedPosition = _position = Duration.zero;
          _currentIndex = playlist.index;
        }
        _duration = _currentMedia?.extras?['overrideDuration'];
        _updatePlaybackEvent();
      }),
      _player.stream.playlistMode.listen((playlistMode) {
        _dataController.add(
            PlayerDataMessage(loopMode: _playlistModeToLoopMode(playlistMode)));
      }),
      _player.stream.pitch.listen((pitch) {
        _dataController.add(PlayerDataMessage(pitch: pitch));
      }),
      _player.stream.rate.listen((rate) {
        _dataController.add(PlayerDataMessage(speed: rate));
      }),
    ];
  }

  void _configureLightweightMpv() {
    if (_player.platform is! NativePlayer) return;
    final np = _player.platform as NativePlayer;
    // Strip video/GPU pipeline & cap RAM/log usage so Softify never slows down other Linux apps
    unawaited(np.setProperty('vid', 'no'));
    unawaited(np.setProperty('audio-display', 'no'));
    unawaited(np.setProperty('hwdec', 'no'));
    unawaited(np.setProperty('cache', 'yes'));
    unawaited(np.setProperty('cache-secs', '20'));
    unawaited(np.setProperty('demuxer-max-bytes', '16MiB'));
    unawaited(np.setProperty('demuxer-max-back-bytes', '4MiB'));
    unawaited(np.setProperty('audio-buffer', '0.25'));
    unawaited(np.setProperty('msg-level', 'all=no'));
  }

  void _updateDuration(Duration duration) {
    final start = _currentMedia?.start;
    final end = _currentMedia?.end;
    if (end != null) duration = end;
    if (start != null) duration -= start;
    _duration = duration;
  }

  PlaylistMode _loopModeToPlaylistMode(LoopModeMessage loopMode) {
    return switch (loopMode) {
      LoopModeMessage.off => PlaylistMode.none,
      LoopModeMessage.one => PlaylistMode.single,
      LoopModeMessage.all => PlaylistMode.loop,
    };
  }

  LoopModeMessage _playlistModeToLoopMode(PlaylistMode playlistMode) {
    return switch (playlistMode) {
      PlaylistMode.none => LoopModeMessage.off,
      PlaylistMode.single => LoopModeMessage.one,
      PlaylistMode.loop => LoopModeMessage.all,
    };
  }

  @override
  Stream<PlaybackEventMessage> get playbackEventMessageStream =>
      _eventController.stream;

  @override
  Stream<PlayerDataMessage> get playerDataMessageStream =>
      _dataController.stream;

  void _updatePlaybackEvent() {
    _eventController.add(PlaybackEventMessage(
      processingState: _processingState,
      updateTime: DateTime.now(),
      updatePosition: _position,
      bufferedPosition: _bufferedPosition,
      duration: _duration,
      icyMetadata: null,
      currentIndex: _currentIndex,
      androidAudioSessionId: null,
      errorCode: _errorCode,
      errorMessage: _errorMessage,
    ));
  }

  @override
  Future<LoadResponse> load(LoadRequest request) async {
    _logger.finest('load(${request.toMap()})');
    _mediaOpened = false;
    _loadCompleter = Completer();
    _currentIndex = request.initialIndex ?? 0;
    _bufferedPosition = Duration.zero;
    _position = Duration.zero;
    _duration = null;
    _processingState = ProcessingStateMessage.loading;
    _errorCode = null;
    _errorMessage = null;
    _updatePlaybackEvent();

    if (request.audioSourceMessage is ConcatenatingAudioSourceMessage) {
      final audioSource =
          request.audioSourceMessage as ConcatenatingAudioSourceMessage;
      final playable = Playlist(
          audioSource.children.map(_convertAudioSourceIntoMediaKit).toList(),
          index: _currentIndex);

      await _player.open(playable, play: _playing);
    } else {
      final playable =
          _convertAudioSourceIntoMediaKit(request.audioSourceMessage);
      _logger.finest('playable is ${playable.toString()}');
      await _player.open(playable, play: _playing);
    }
    _mediaOpened = true;

    if (request.initialPosition != null) {
      _setPosition = _position = request.initialPosition!;
    }

    _updatePlaybackEvent();
    Duration? duration;
    try {
      duration = await _loadCompleter?.future.timeout(
        const Duration(milliseconds: 3500),
        onTimeout: () => _duration,
      );
    } catch (_) {
      duration = _duration;
    }
    return LoadResponse(duration: duration ?? _duration);
  }

  @override
  Future<PlayResponse> play(PlayRequest request) async {
    _playing = true;
    if (_mediaOpened) {
      await _player.play();
    }
    return PlayResponse();
  }

  @override
  Future<PauseResponse> pause(PauseRequest request) async {
    _playing = false;
    if (_mediaOpened) {
      await _player.pause();
    }
    return PauseResponse();
  }

  @override
  Future<SetVolumeResponse> setVolume(SetVolumeRequest request) {
    return _player
        .setVolume(request.volume * 100.0)
        .then((value) => SetVolumeResponse());
  }

  @override
  Future<SetSpeedResponse> setSpeed(SetSpeedRequest request) {
    return _player.setRate(request.speed).then((_) => SetSpeedResponse());
  }

  @override
  Future<SetPitchResponse> setPitch(SetPitchRequest request) =>
      _player.setPitch(request.pitch).then((_) => SetPitchResponse());

  @override
  Future<SetLoopModeResponse> setLoopMode(SetLoopModeRequest request) async {
    await _player.setPlaylistMode(_loopModeToPlaylistMode(request.loopMode));
    return SetLoopModeResponse();
  }

  @override
  Future<SetShuffleModeResponse> setShuffleMode(
      SetShuffleModeRequest request) async {
    bool shuffling = request.shuffleMode != ShuffleModeMessage.none;
    await _player.setShuffle(shuffling);

    _dataController.add(PlayerDataMessage(
        shuffleMode:
            shuffling ? ShuffleModeMessage.all : ShuffleModeMessage.none));
    return SetShuffleModeResponse();
  }

  @override
  Future<SetAutomaticallyWaitsToMinimizeStallingResponse>
      setAutomaticallyWaitsToMinimizeStalling(
          SetAutomaticallyWaitsToMinimizeStallingRequest request) async {
    return SetAutomaticallyWaitsToMinimizeStallingResponse();
  }

  @override
  Future<SetCanUseNetworkResourcesForLiveStreamingWhilePausedResponse>
      setCanUseNetworkResourcesForLiveStreamingWhilePaused(
          SetCanUseNetworkResourcesForLiveStreamingWhilePausedRequest
              request) async {
    return SetCanUseNetworkResourcesForLiveStreamingWhilePausedResponse();
  }

  @override
  Future<SetPreferredPeakBitRateResponse> setPreferredPeakBitRate(
      SetPreferredPeakBitRateRequest request) async {
    return SetPreferredPeakBitRateResponse();
  }

  @override
  Future<SeekResponse> seek(SeekRequest request) async {
    _logger.finest('seek(${request.toMap()})');
    if (request.index != null) {
      await _player.jump(request.index!);
      if (!_playing) await _player.pause();
    }

    final position = request.position;
    if (position != null) {
      _position = position;

      final start = _currentMedia?.start;
      var nativePosition = position;
      if (start != null) nativePosition += start;
      if (_player.state.duration.inSeconds > 0) {
        await _player.seek(nativePosition);
      } else {
        _setPosition = nativePosition;
      }
    } else {
      _position = Duration.zero;
    }

    _updatePlaybackEvent();
    return SeekResponse();
  }

  @override
  Future<ConcatenatingInsertAllResponse> concatenatingInsertAll(
      ConcatenatingInsertAllRequest request) async {
    for (final source in request.children) {
      await _player.add(_convertAudioSourceIntoMediaKit(source));

      final length = _player.state.playlist.medias.length;

      if (length == 0 || length == 1) continue;

      if (request.index < (length - 1) && request.index >= 0) {
        await _player.move(length, request.index);
      }
    }

    return ConcatenatingInsertAllResponse();
  }

  @override
  Future<ConcatenatingRemoveRangeResponse> concatenatingRemoveRange(
      ConcatenatingRemoveRangeRequest request) async {
    for (var i = request.startIndex; i < request.endIndex; i++) {
      await _player.remove(request.startIndex);
    }

    return ConcatenatingRemoveRangeResponse();
  }

  @override
  Future<ConcatenatingMoveResponse> concatenatingMove(
      ConcatenatingMoveRequest request) {
    return _player
        .move(
            request.currentIndex,
            request.currentIndex > request.newIndex
                ? request.newIndex
                : request.newIndex + 1)
        .then((_) => ConcatenatingMoveResponse());
  }

  Future<void> release() async {
    _logger.info('releasing player resources');
    _mediaOpened = false;
    await _player.dispose();
    for (final StreamSubscription subscription in _streamSubscriptions) {
      unawaited(subscription.cancel());
    }
    _streamSubscriptions.clear();
  }

  Media _convertAudioSourceIntoMediaKit(AudioSourceMessage audioSource) {
    switch (audioSource) {
      case final UriAudioSourceMessage uriSource:
        return Media(uriSource.uri, httpHeaders: audioSource.headers);

      case final ClippingAudioSourceMessage clippingSource:
        return Media(clippingSource.child.uri,
            start: clippingSource.start, end: clippingSource.end);

      default:
        throw UnsupportedError(
            '${audioSource.runtimeType} is currently not supported');
    }
  }
}
