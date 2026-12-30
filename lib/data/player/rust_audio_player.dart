import 'dart:async';
import 'dart:convert';
import 'dart:ffi';
import 'dart:io';

import 'package:ffi/ffi.dart';
import 'package:flutter/foundation.dart';
import 'package:just_audio/just_audio.dart';
import 'package:path/path.dart' as p;
import 'package:rxdart/rxdart.dart';

import 'softify_audio_player.dart';

typedef _AudioInitNative = Pointer<Void> Function();
typedef _AudioInitDart = Pointer<Void> Function();

typedef _AudioFreeNative = Void Function(Pointer<Void> handle);
typedef _AudioFreeDart = void Function(Pointer<Void> handle);

typedef _AudioFreeStringNative = Void Function(Pointer<Utf8> s);
typedef _AudioFreeStringDart = void Function(Pointer<Utf8> s);

typedef _AudioLoadUrlNative = Int32 Function(
  Pointer<Void> handle,
  Pointer<Utf8> url,
  Pointer<Utf8> headersJson,
  Pointer<Utf8> codecHint,
  Uint64 durationMs,
);
typedef _AudioLoadUrlDart = int Function(
  Pointer<Void> handle,
  Pointer<Utf8> url,
  Pointer<Utf8> headersJson,
  Pointer<Utf8> codecHint,
  int durationMs,
);

typedef _AudioSimpleCmdNative = Int32 Function(Pointer<Void> handle);
typedef _AudioSimpleCmdDart = int Function(Pointer<Void> handle);

typedef _AudioSeekNative = Int32 Function(
  Pointer<Void> handle,
  Uint64 positionMs,
);
typedef _AudioSeekDart = int Function(Pointer<Void> handle, int positionMs);

typedef _AudioSetVolumeNative = Int32 Function(
  Pointer<Void> handle,
  Float volume,
);
typedef _AudioSetVolumeDart = int Function(Pointer<Void> handle, double volume);

typedef _AudioGetSnapshotNative = Pointer<Utf8> Function(Pointer<Void> handle);
typedef _AudioGetSnapshotDart = Pointer<Utf8> Function(Pointer<Void> handle);

typedef _AudioSetEqEnabledNative = Int32 Function(
  Pointer<Void> handle,
  Bool enabled,
);
typedef _AudioSetEqEnabledDart = int Function(
  Pointer<Void> handle,
  bool enabled,
);

typedef _AudioSetEqBandsNative = Int32 Function(
  Pointer<Void> handle,
  Pointer<Float> gainsPtr,
  Size len,
  Float preampDb,
);
typedef _AudioSetEqBandsDart = int Function(
  Pointer<Void> handle,
  Pointer<Float> gainsPtr,
  int len,
  double preampDb,
);

typedef _AudioSetSpatialNative = Int32 Function(
  Pointer<Void> handle,
  Bool wideningEnabled,
  Uint32 widening3dPct,
  Bool eightDEnabled,
  Float eightDSpeedHz,
  Uint32 eightDDepthPct,
  Bool reverbEnabled,
  Uint32 reverbMixPct,
  Uint32 reverbRoomPct,
  Uint32 reverbDampPct,
  Bool monoEnabled,
);
typedef _AudioSetSpatialDart = int Function(
  Pointer<Void> handle,
  bool wideningEnabled,
  int widening3dPct,
  bool eightDEnabled,
  double eightDSpeedHz,
  int eightDDepthPct,
  bool reverbEnabled,
  int reverbMixPct,
  int reverbRoomPct,
  int reverbDampPct,
  bool monoEnabled,
);

typedef _AudioSetVocalSepNative = Int32 Function(
  Pointer<Void> handle,
  Uint32 mode,
  Uint32 vocalLevelPct,
  Uint32 instrumentalLevelPct,
);
typedef _AudioSetVocalSepDart = int Function(
  Pointer<Void> handle,
  int mode,
  int vocalLevelPct,
  int instrumentalLevelPct,
);

typedef _AudioSetMixNative = Int32 Function(
  Pointer<Void> handle,
  Bool gapless,
  Uint32 crossfadeMs,
);
typedef _AudioSetMixDart = int Function(
  Pointer<Void> handle,
  bool gapless,
  int crossfadeMs,
);

typedef _AudioSetLabConfigNative = Int32 Function(
  Pointer<Void> handle,
  Bool bitPerfect,
  Float preampDb,
  Bool loudnessContour,
  Bool loudnessNorm,
  Bool crossfeedEnabled,
  Uint32 crossfeedPct,
  Float pitchSemitones,
);
typedef _AudioSetLabConfigDart = int Function(
  Pointer<Void> handle,
  bool bitPerfect,
  double preampDb,
  bool loudnessContour,
  bool loudnessNorm,
  bool crossfeedEnabled,
  int crossfeedPct,
  double pitchSemitones,
);

/// Production Linux audio engine backed directly by Rust `sfy-audio` (`libsoftify_capi.so`):
/// Symphonia decoder + `rubato` resampler + lock-free `rtrb` ring buffer + `cpal` output +
/// Mochy-spec real-time DSP (8-comb/4-allpass Freeverb, constant-power 8D, 5 ms lookahead
/// PeakLimiter, 14-band peaking biquad EQ, and 3-band Mid/Side vocal separator).
///
/// Replaces `libmpv` completely when `libsoftify_capi.so` is bundled.
class RustSoftifyAudioPlayer implements ISoftifyAudioPlayer {
  static RustSoftifyAudioPlayer? activeInstance;

  static const List<double> _uiFrequencies = [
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

  final Pointer<Void> _handle;
  final _AudioFreeDart _free;
  final _AudioFreeStringDart _freeString;
  final _AudioLoadUrlDart _loadUrl;
  final _AudioLoadUrlDart _queueNextUrl;
  final _AudioSimpleCmdDart _pause;
  final _AudioSimpleCmdDart _resume;
  final _AudioSimpleCmdDart _stop;
  final _AudioSeekDart _seek;
  final _AudioSetVolumeDart _setVolume;
  final _AudioGetSnapshotDart _getSnapshot;
  final _AudioSetEqEnabledDart _setEqEnabled;
  final _AudioSetEqBandsDart _setEqBands;
  final _AudioSetSpatialDart _setSpatial;
  final _AudioSetVocalSepDart _setVocalSep;
  final _AudioSetMixDart _setMix;
  final _AudioSimpleCmdDart? _clearNext;
  final _AudioSetLabConfigDart? _setLabConfig;
  final _AudioGetSnapshotDart? _getTelemetry;

  final BehaviorSubject<PlayerState> _playerStateSubject =
      BehaviorSubject.seeded(PlayerState(false, ProcessingState.idle));
  final BehaviorSubject<PlaybackEvent> _playbackEventSubject =
      BehaviorSubject.seeded(
    PlaybackEvent(
      processingState: ProcessingState.idle,
      updatePosition: Duration.zero,
    ),
  );
  final BehaviorSubject<Duration> _positionSubject =
      BehaviorSubject.seeded(Duration.zero);
  final BehaviorSubject<Duration> _bufferedPositionSubject =
      BehaviorSubject.seeded(Duration.zero);
  final BehaviorSubject<Duration?> _durationSubject =
      BehaviorSubject.seeded(null);
  final BehaviorSubject<double> _speedSubject = BehaviorSubject.seeded(1.0);
  final BehaviorSubject<double> _volumeSubject = BehaviorSubject.seeded(1.0);

  Timer? _pollTimer;
  String? _preloadedSource;
  bool _hasPreloaded = false;
  bool _disposed = false;
  bool _userStopped = true;
  bool _everPlayedCurrent = false;
  bool _eqEnabled = true;
  List<double> _eqGains = List<double>.filled(10, 0.0);
  double _bassBoost = 0.0;
  double _loudnessGain = 0.0;
  Duration? _pendingInitialSeek;
  int _lastTrackSeq = 0;
  bool _autoAdvanced = false;
  DateTime _lastSeekAt = DateTime.fromMillisecondsSinceEpoch(0);

  RustSoftifyAudioPlayer._({
    required Pointer<Void> handle,
    required _AudioFreeDart free,
    required _AudioFreeStringDart freeString,
    required _AudioLoadUrlDart loadUrl,
    required _AudioLoadUrlDart queueNextUrl,
    required _AudioSimpleCmdDart pause,
    required _AudioSimpleCmdDart resume,
    required _AudioSimpleCmdDart stop,
    required _AudioSeekDart seek,
    required _AudioSetVolumeDart setVolume,
    required _AudioGetSnapshotDart getSnapshot,
    required _AudioSetEqEnabledDart setEqEnabled,
    required _AudioSetEqBandsDart setEqBands,
    required _AudioSetSpatialDart setSpatial,
    required _AudioSetVocalSepDart setVocalSep,
    required _AudioSetMixDart setMix,
    _AudioSimpleCmdDart? clearNext,
    _AudioSetLabConfigDart? setLabConfig,
    _AudioGetSnapshotDart? getTelemetry,
  })  : _handle = handle,
        _free = free,
        _freeString = freeString,
        _loadUrl = loadUrl,
        _queueNextUrl = queueNextUrl,
        _pause = pause,
        _resume = resume,
        _stop = stop,
        _seek = seek,
        _setVolume = setVolume,
        _getSnapshot = getSnapshot,
        _setEqEnabled = setEqEnabled,
        _setEqBands = setEqBands,
        _setSpatial = setSpatial,
        _setVocalSep = setVocalSep,
        _setMix = setMix,
        _clearNext = clearNext,
        _setLabConfig = setLabConfig,
        _getTelemetry = getTelemetry {
    activeInstance = this;
  }

  /// Attempts to instantiate the standalone Rust `sfy-audio` engine on Linux.
  /// Returns `null` if `libsoftify_capi.so` is absent or cannot initialize, so
  /// callers fall back cleanly to `JustAudioPlayerAdapter`.
  static RustSoftifyAudioPlayer? tryCreate() {
    if (!Platform.isLinux && !Platform.isAndroid) return null;
    final candidates = <String>[];
    if (Platform.isLinux) {
      final exeDir = p.dirname(Platform.resolvedExecutable);
      candidates.add(p.join(exeDir, 'lib', 'libsoftify_capi.so'));
      candidates.add(p.join(exeDir, 'libsoftify_capi.so'));
    }
    candidates.add('libsoftify_capi.so');
    for (final path in candidates) {
      try {
        final dylib = DynamicLibrary.open(path);
        final initFn =
            dylib.lookupFunction<_AudioInitNative, _AudioInitDart>(
          'sfy_audio_init',
        );
        final handle = initFn();
        if (handle == nullptr) continue;

        final player = RustSoftifyAudioPlayer._(
          handle: handle,
          free: dylib.lookupFunction<_AudioFreeNative, _AudioFreeDart>(
            'sfy_audio_free',
          ),
          freeString:
              dylib.lookupFunction<_AudioFreeStringNative, _AudioFreeStringDart>(
            'sfy_audio_free_string',
          ),
          loadUrl:
              dylib.lookupFunction<_AudioLoadUrlNative, _AudioLoadUrlDart>(
            'sfy_audio_load_url',
          ),
          queueNextUrl:
              dylib.lookupFunction<_AudioLoadUrlNative, _AudioLoadUrlDart>(
            'sfy_audio_queue_next_url',
          ),
          pause: dylib.lookupFunction<_AudioSimpleCmdNative, _AudioSimpleCmdDart>(
            'sfy_audio_pause',
          ),
          resume:
              dylib.lookupFunction<_AudioSimpleCmdNative, _AudioSimpleCmdDart>(
            'sfy_audio_resume',
          ),
          stop: dylib.lookupFunction<_AudioSimpleCmdNative, _AudioSimpleCmdDart>(
            'sfy_audio_stop',
          ),
          seek: dylib.lookupFunction<_AudioSeekNative, _AudioSeekDart>(
            'sfy_audio_seek',
          ),
          setVolume:
              dylib.lookupFunction<_AudioSetVolumeNative, _AudioSetVolumeDart>(
            'sfy_audio_set_volume',
          ),
          getSnapshot:
              dylib.lookupFunction<_AudioGetSnapshotNative, _AudioGetSnapshotDart>(
            'sfy_audio_get_snapshot_json',
          ),
          setEqEnabled: dylib
              .lookupFunction<_AudioSetEqEnabledNative, _AudioSetEqEnabledDart>(
            'sfy_audio_set_eq_enabled',
          ),
          setEqBands:
              dylib.lookupFunction<_AudioSetEqBandsNative, _AudioSetEqBandsDart>(
            'sfy_audio_set_eq_bands',
          ),
          setSpatial:
              dylib.lookupFunction<_AudioSetSpatialNative, _AudioSetSpatialDart>(
            'sfy_audio_set_spatial_config',
          ),
          setVocalSep: dylib
              .lookupFunction<_AudioSetVocalSepNative, _AudioSetVocalSepDart>(
            'sfy_audio_set_vocal_separator',
          ),
          setMix: dylib.lookupFunction<_AudioSetMixNative, _AudioSetMixDart>(
            'sfy_audio_set_mix_config',
          ),
          clearNext: () {
            try {
              return dylib.lookupFunction<_AudioSimpleCmdNative,
                  _AudioSimpleCmdDart>('sfy_audio_clear_next');
            } catch (_) {
              return null;
            }
          }(),
          setLabConfig: () {
            try {
              return dylib.lookupFunction<_AudioSetLabConfigNative,
                  _AudioSetLabConfigDart>('sfy_audio_set_lab_config');
            } catch (_) {
              return null;
            }
          }(),
          getTelemetry: () {
            try {
              return dylib.lookupFunction<_AudioGetSnapshotNative,
                  _AudioGetSnapshotDart>('sfy_audio_get_telemetry_json');
            } catch (_) {
              return null;
            }
          }(),
        );
        debugPrint('[RustSoftifyAudioPlayer] Active via $path');
        return player;
      } catch (e) {
        debugPrint('[RustSoftifyAudioPlayer] Skip $path: $e');
      }
    }
    return null;
  }

  static ISoftifyAudioPlayer createOrFallback() {
    return tryCreate() ?? JustAudioPlayerAdapter();
  }

  void _ensurePolling() {
    if (_disposed || _pollTimer != null) return;
    // Calm ~2.8 Hz (350 ms) poll only while playing/buffering; stops automatically when idle
    _pollTimer = Timer.periodic(const Duration(milliseconds: 350), (_) {
      _pollSnapshot();
    });
  }

  void _stopPolling() {
    _pollTimer?.cancel();
    _pollTimer = null;
  }

  Map<String, dynamic>? _readSnapshot() {
    if (_disposed) return null;
    final ptr = _getSnapshot(_handle);
    if (ptr == nullptr) return null;
    try {
      return jsonDecode(ptr.toDartString()) as Map<String, dynamic>;
    } catch (_) {
      return null;
    } finally {
      _freeString(ptr);
    }
  }

  void _pollSnapshot() {
    final snap = _readSnapshot();
    if (snap == null) return;

    final status = (snap['status'] as String?) ?? 'Stopped';
    final posMs = (snap['position_ms'] as num?)?.toInt() ?? 0;
    final durMs = (snap['duration_ms'] as num?)?.toInt();
    final seq = (snap['track_seq'] as num?)?.toInt() ?? _lastTrackSeq;

    final pos = Duration(milliseconds: posMs);
    final dur = durMs != null && durMs > 0 ? Duration(milliseconds: durMs) : null;

    if (dur != null && _durationSubject.value != dur) {
      _durationSubject.add(dur);
      _bufferedPositionSubject.add(dur);
    }

    if (seq != _lastTrackSeq) {
      final wasPlayingTrack = _lastTrackSeq != 0 || _everPlayedCurrent;
      _lastTrackSeq = seq;
      if (wasPlayingTrack && status == 'Playing' && !_userStopped) {
        // Rust sfy-audio seamlessly auto-advanced via QueueNext!
        // Emit completed so SoftifyAudioHandler updates _currentIndex, artwork, title & lyrics
        // WITHOUT reloading the already-playing stream from 0:00.
        _autoAdvanced = true;
        _everPlayedCurrent = false;
        _playerStateSubject.add(PlayerState(true, ProcessingState.completed));
        _playbackEventSubject.add(
          PlaybackEvent(
            processingState: ProcessingState.completed,
            updatePosition: pos,
            bufferedPosition: dur ?? pos,
            duration: dur ?? _durationSubject.value,
          ),
        );
        return;
      }
      _everPlayedCurrent = false;
    }

    // Ignore stale Stopped/Idle frames for 800ms right after a seek (lyric tap)
    final recentlySeeked =
        DateTime.now().difference(_lastSeekAt).inMilliseconds < 800;

    bool isPlaying = false;
    ProcessingState procState = ProcessingState.idle;
    switch (status) {
      case 'Playing':
        isPlaying = true;
        procState = ProcessingState.ready;
        _everPlayedCurrent = true;
        if (_pendingInitialSeek != null) {
          final seekTarget = _pendingInitialSeek!;
          _pendingInitialSeek = null;
          _seek(_handle, seekTarget.inMilliseconds);
        }
        break;
      case 'Buffering':
        isPlaying = true;
        procState = ProcessingState.buffering;
        break;
      case 'Paused':
        isPlaying = false;
        procState = ProcessingState.ready;
        break;
      case 'Error':
        if (recentlySeeked && !_userStopped) {
          isPlaying = true;
          procState = ProcessingState.buffering;
          break;
        }
        isPlaying = false;
        procState = ProcessingState.idle;
        _stopPolling();
        if (!_userStopped) {
          final errMsg = (snap['last_error'] as String?) ?? 'Native audio playback error';
          _playbackEventSubject.addError(StateError(errMsg));
        }
        break;
      case 'Stopped':
      default:
        if (recentlySeeked && !_userStopped) {
          isPlaying = true;
          procState = ProcessingState.buffering;
          break;
        }
        isPlaying = false;
        if (!_userStopped && _everPlayedCurrent) {
          procState = ProcessingState.completed;
          _everPlayedCurrent = false;
        } else {
          procState = ProcessingState.idle;
        }
        _stopPolling();
        break;
    }

    _positionSubject.add(pos);
    final prevState = _playerStateSubject.value;
    if (prevState.playing != isPlaying ||
        prevState.processingState != procState) {
      _playerStateSubject.add(PlayerState(isPlaying, procState));
    }
    _playbackEventSubject.add(
      PlaybackEvent(
        processingState: procState,
        updatePosition: pos,
        bufferedPosition: dur ?? pos,
        duration: dur ?? _durationSubject.value,
      ),
    );
  }

  String _guessCodecHint(String url) {
    final lower = url.toLowerCase();
    if (lower.contains('.flac')) return 'flac';
    if (lower.contains('.opus') || lower.contains('.webm')) return 'opus';
    if (lower.contains('.ogg')) return 'ogg';
    if (lower.contains('.mp3')) return 'mp3';
    if (lower.contains('.wav')) return 'wav';
    return 'aac';
  }

  Future<Duration?> _loadInternal(
    String url, {
    Map<String, String>? headers,
    Duration? initialPosition,
  }) async {
    _userStopped = false;
    _autoAdvanced = false;
    _everPlayedCurrent = false;
    _pendingInitialSeek =
        (initialPosition != null && initialPosition > Duration.zero)
            ? initialPosition
            : null;
    _positionSubject.add(initialPosition ?? Duration.zero);
    _playerStateSubject.add(PlayerState(true, ProcessingState.loading));

    final urlPtr = url.toNativeUtf8();
    final hdrPtr = jsonEncode(headers ?? const <String, String>{}).toNativeUtf8();
    final hintPtr = _guessCodecHint(url).toNativeUtf8();
    try {
      final rc = _loadUrl(_handle, urlPtr, hdrPtr, hintPtr, 0);
      if (rc != 0) {
        _playerStateSubject.add(PlayerState(false, ProcessingState.idle));
        throw StateError('Native audio engine failed to load stream (rc=$rc)');
      }
    } finally {
      calloc.free(urlPtr);
      calloc.free(hdrPtr);
      calloc.free(hintPtr);
    }

    _ensurePolling();

    // Non-blocking fast metadata warmup: returns immediately so manual track
    // switching feels near-instant instead of stalling up to 2.4s in a poll loop.
    unawaited(Future.delayed(const Duration(milliseconds: 60), () {
      if (!_disposed) _pollSnapshot();
    }));
    unawaited(Future.delayed(const Duration(milliseconds: 180), () {
      if (!_disposed) _pollSnapshot();
    }));
    return _durationSubject.value;
  }

  @override
  Future<void> play() async {
    _userStopped = false;
    _resume(_handle);
    _playerStateSubject.add(PlayerState(true, ProcessingState.ready));
    _ensurePolling();
  }

  @override
  Future<void> pause() async {
    _pause(_handle);
    _playerStateSubject.add(PlayerState(false, ProcessingState.ready));
    _stopPolling();
  }

  @override
  Future<void> stop() async {
    _userStopped = true;
    _autoAdvanced = false;
    _everPlayedCurrent = false;
    _stop(_handle);
    _stopPolling();
    _playerStateSubject.add(PlayerState(false, ProcessingState.idle));
    _positionSubject.add(Duration.zero);
  }

  @override
  Future<void> seek(Duration position) async {
    final wasPlaying = _playerStateSubject.value.playing || !_userStopped;
    _lastSeekAt = DateTime.now();
    final ms = position.inMilliseconds.clamp(0, 1 << 50);
    _seek(_handle, ms);
    if (wasPlaying) {
      _resume(_handle);
      _ensurePolling();
    }
    _positionSubject.add(position);
    _playbackEventSubject.add(
      PlaybackEvent(
        processingState: _playerStateSubject.value.processingState,
        updatePosition: position,
        duration: _durationSubject.value,
      ),
    );
  }

  @override
  Future<Duration?> setUrl(
    String url, {
    Map<String, String>? headers,
    Duration? initialPosition,
  }) =>
      _loadInternal(url, headers: headers, initialPosition: initialPosition);

  @override
  Future<Duration?> setFilePath(String path, {Duration? initialPosition}) =>
      _loadInternal(path, initialPosition: initialPosition);

  @override
  Future<void> preloadNextUrl(
    String url, {
    Map<String, String>? headers,
  }) async {
    final urlPtr = url.toNativeUtf8();
    final hdrPtr = jsonEncode(headers ?? const <String, String>{}).toNativeUtf8();
    final hintPtr = _guessCodecHint(url).toNativeUtf8();
    try {
      final rc = _queueNextUrl(_handle, urlPtr, hdrPtr, hintPtr, 0);
      if (rc == 0) {
        _preloadedSource = url;
        _hasPreloaded = true;
      }
    } finally {
      calloc.free(urlPtr);
      calloc.free(hdrPtr);
      calloc.free(hintPtr);
    }
  }

  @override
  Future<void> preloadNextFilePath(String path) => preloadNextUrl(path);

  @override
  bool get hasPreloadedNext => _hasPreloaded && _preloadedSource != null;

  bool get hasAutoAdvanced => _autoAdvanced;

  @override
  bool get isCrossfading => false;

  @override
  String? get preloadedSource => _preloadedSource;

  @override
  Future<void> playPreloadedNext({Duration crossfade = Duration.zero}) async {
    final src = _preloadedSource;
    final alreadyAdvanced = _autoAdvanced;
    _autoAdvanced = false;
    _preloadedSource = null;
    _hasPreloaded = false;
    if (crossfade > Duration.zero) {
      setMixConfig(gapless: true, crossfadeMs: crossfade.inMilliseconds);
    } else {
      setMixConfig(gapless: true, crossfadeMs: 0);
    }
    if (alreadyAdvanced) {
      // Rust already transitioned seamlessly — just keep polling & stay Playing!
      _everPlayedCurrent = true;
      _playerStateSubject.add(PlayerState(true, ProcessingState.ready));
      _ensurePolling();
      return;
    }
    if (src != null) {
      await _loadInternal(src);
    }
  }

  @override
  void clearPreloadedNext() {
    _preloadedSource = null;
    _hasPreloaded = false;
    _clearNext?.call(_handle);
  }

  @override
  Stream<PlayerState> get playerStateStream => _playerStateSubject.stream;

  @override
  Stream<PlaybackEvent> get playbackEventStream =>
      _playbackEventSubject.stream;

  @override
  Stream<Duration> get positionStream => _positionSubject.stream;

  @override
  Stream<Duration> get bufferedPositionStream =>
      _bufferedPositionSubject.stream;

  @override
  Stream<Duration?> get durationStream => _durationSubject.stream;

  @override
  Duration get position => _positionSubject.value;

  @override
  Duration get bufferedPosition => _bufferedPositionSubject.value;

  @override
  Duration? get duration => _durationSubject.value;

  @override
  double get speed => _speedSubject.value;

  @override
  Stream<double> get speedStream => _speedSubject.stream;

  @override
  Future<void> setSpeed(double speed) async {
    _speedSubject.add(speed.clamp(0.5, 2.0));
  }

  @override
  bool get playing => _playerStateSubject.value.playing;

  @override
  ProcessingState get processingState =>
      _playerStateSubject.value.processingState;

  @override
  Future<void> setVolume(double volume) async {
    final v = volume.clamp(0.0, 1.0);
    _setVolume(_handle, v);
    _volumeSubject.add(v);
  }

  @override
  double get volume => _volumeSubject.value;

  @override
  Stream<double> get volumeStream => _volumeSubject.stream;

  void _pushEq() {
    final bands14 = List<double>.filled(14, 0.0);
    for (var i = 0; i < _eqGains.length && i < 14; i++) {
      bands14[i] = _eqGains[i];
    }
    // Fold bass boost into lowest bands (32 Hz & 64 Hz)
    bands14[0] = (bands14[0] + _bassBoost * 5.0).clamp(-12.0, 12.0);
    bands14[1] = (bands14[1] + _bassBoost * 2.5).clamp(-12.0, 12.0);
    final preampDb = (_loudnessGain * 4.5).clamp(-12.0, 12.0);

    final buf = calloc<Float>(14);
    try {
      for (var i = 0; i < 14; i++) {
        buf[i] = bands14[i];
      }
      _setEqEnabled(_handle, _eqEnabled);
      _setEqBands(_handle, buf, 14, preampDb);
    } finally {
      calloc.free(buf);
    }
  }

  @override
  Future<void> setEqualizerEnabled(bool enabled) async {
    _eqEnabled = enabled;
    _setEqEnabled(_handle, enabled);
  }

  @override
  Future<void> setEqualizerBands(List<double> gains) async {
    _eqGains = List<double>.from(gains);
    _pushEq();
  }

  @override
  Future<void> setLoudnessEnhancerGain(double gain) async {
    _loudnessGain = gain.clamp(0.0, 1.0);
    _pushEq();
  }

  @override
  Future<void> setBassBoost(double boost) async {
    _bassBoost = boost.clamp(0.0, 1.0);
    _pushEq();
  }

  void setSpatialConfig({
    required bool wideningEnabled,
    required int widening3dPct,
    required bool eightDEnabled,
    required double eightDSpeedHz,
    required int eightDDepthPct,
    required bool reverbEnabled,
    required int reverbMixPct,
    required int reverbRoomPct,
    required int reverbDampPct,
    required bool monoEnabled,
  }) {
    _setSpatial(
      _handle,
      wideningEnabled,
      widening3dPct.clamp(0, 100),
      eightDEnabled,
      eightDSpeedHz.clamp(0.05, 1.5),
      eightDDepthPct.clamp(0, 100),
      reverbEnabled,
      reverbMixPct.clamp(0, 80),
      reverbRoomPct.clamp(0, 100),
      reverbDampPct.clamp(0, 100),
      monoEnabled,
    );
  }

  void setVocalSeparator({
    required int mode,
    required int vocalLevelPct,
    required int instrumentalLevelPct,
  }) {
    _setVocalSep(
      _handle,
      mode.clamp(0, 3),
      vocalLevelPct.clamp(0, 150),
      instrumentalLevelPct.clamp(0, 150),
    );
  }

  void setMixConfig({required bool gapless, required int crossfadeMs}) {
    _setMix(_handle, gapless, crossfadeMs.clamp(0, 15000));
  }

  void setLabConfig({
    required bool bitPerfect,
    required double preampDb,
    required bool loudnessContour,
    required bool loudnessNorm,
    required bool crossfeedEnabled,
    required int crossfeedPct,
    required double pitchSemitones,
  }) {
    _setLabConfig?.call(
      _handle,
      bitPerfect,
      preampDb.clamp(-12.0, 12.0),
      loudnessContour,
      loudnessNorm,
      crossfeedEnabled,
      crossfeedPct.clamp(0, 70),
      pitchSemitones.clamp(-6.0, 6.0),
    );
  }

  Map<String, dynamic>? getTelemetry() {
    final fn = _getTelemetry;
    if (fn == null || _disposed) return null;
    final ptr = fn(_handle);
    if (ptr == nullptr) return null;
    try {
      final raw = ptr.toDartString();
      final decoded = jsonDecode(raw);
      return decoded is Map<String, dynamic> ? decoded : null;
    } catch (_) {
      return null;
    } finally {
      _freeString(ptr);
    }
  }

  @override
  Future<List<double>> getBandFrequencies() async => _uiFrequencies;

  @override
  Future<void> dispose() async {
    if (_disposed) return;
    _disposed = true;
    _stopPolling();
    if (identical(activeInstance, this)) {
      activeInstance = null;
    }
    _free(_handle);
    await _playerStateSubject.close();
    await _playbackEventSubject.close();
    await _positionSubject.close();
    await _bufferedPositionSubject.close();
    await _durationSubject.close();
    await _speedSubject.close();
    await _volumeSubject.close();
  }
}
