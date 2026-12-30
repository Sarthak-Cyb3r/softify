import 'dart:async';
import 'dart:io';
import 'dart:math';

import 'package:audio_service/audio_service.dart';
import 'package:audio_session/audio_session.dart';
import 'package:flutter/foundation.dart';
import 'package:just_audio/just_audio.dart';
import 'package:rxdart/rxdart.dart';

import '../../core/native/rust_backend_bridge.dart';
import '../../domain/entities/audio_quality_preset.dart';
import '../../domain/entities/audio_repeat_mode.dart';
import '../../domain/entities/stream_info.dart';
import '../../domain/entities/track.dart';
import '../../domain/ports/i_automix_tail_reorderer.dart';
import '../../domain/ports/i_catalog_repository.dart';
import '../../domain/ports/i_download_repository.dart';
import '../../domain/ports/i_event_logger.dart';
import '../../domain/ports/i_library_repository.dart';
import '../../domain/ports/i_stream_resolver.dart';
import '../../domain/ports/i_taste_profile_repository.dart';
import '../../domain/ports/i_lyrics_provider.dart';
import '../../services/audio_clock_service.dart';
import '../../services/voice/voice_search_matcher.dart';
import '../lyrics/spotify_lyrics_synchronizer.dart';

import 'rust_audio_player.dart';
import 'softify_audio_player.dart';

class SoftifyAudioHandler extends BaseAudioHandler
    with SeekHandler, QueueHandler {
  final ISoftifyAudioPlayer _player;
  final IStreamResolver _streamResolver;
  final ILibraryRepository _libraryRepo;
  final IDownloadRepository _downloadRepo;
  final ICatalogRepository? _catalogRepo;
  final IEventLogger? _eventLogger;
  final ITasteProfileRepository? _tasteRepo;
  final IAutomixTailReorderer? _automixTailReorderer;
  final ILyricsProvider? _lyricsProvider;
  ILyricsProvider? get lyricsProvider => _lyricsProvider;
  AudioQualityPreset _qualityPreset;
  AudioQualityPreset get qualityPreset => _qualityPreset;

  Future<void> setQualityPreset(AudioQualityPreset preset, {bool reloadCurrent = true}) async {
    if (_qualityPreset == preset) return;
    _qualityPreset = preset;
    _log('[SoftifyAudioHandler] Audio quality preset changed to: ${preset.name}');

    // Invalidate preloaded next track so standby reloads with the new quality
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;
    _player.clearPreloadedNext();
    unawaited(_prefetchNextTrackStream());

    if (reloadCurrent && currentTrack != null && (playbackState.value.playing || playbackState.value.processingState == AudioProcessingState.ready)) {
      final pos = playbackState.value.position;
      await _playCurrentIndex(initialPosition: pos, forceFresh: true);
    }
  }

  SyncedLyrics? _currentSyncedLyrics;
  String? _lastBroadcastLyric;
  final BehaviorSubject<String?> _activeLyricSubject =
      BehaviorSubject<String?>.seeded(null);
  Stream<String?> get activeLyricStream => _activeLyricSubject.stream;
  String? get activeLyric => _activeLyricSubject.value;

  final List<Track> _queue = [];
  int _currentIndex = -1;
  int _consecutiveFailures = 0;
  AudioRepeatMode _repeatMode = AudioRepeatMode.off;
  bool _shuffleEnabled = false;
  bool _autoPlay = true;
  bool _isTransitioningTrack = false;
  bool _isAdvancingTrack = false;
  bool _isPrefetching = false;
  bool _isPrefetchingRecommendations = false;
  Future<void>? _inFlightRecommendations;
  List<Track> _unshuffledQueue = [];
  String? _currentlyPreloadingTrackId;
  StreamInfo? _preloadedStreamInfo;
  DateTime? _currentTrackStartedAt;
  String _currentTrackSource = 'library';

  int _sessionConsecutiveSkips = 0;

  final BehaviorSubject<Track?> _currentTrackSubject =
      BehaviorSubject<Track?>.seeded(null);
  final BehaviorSubject<List<Track>> _tracksQueueSubject =
      BehaviorSubject<List<Track>>.seeded([]);
  final BehaviorSubject<AudioRepeatMode> _repeatModeSubject =
      BehaviorSubject<AudioRepeatMode>.seeded(AudioRepeatMode.off);
  final BehaviorSubject<bool> _shuffleModeSubject =
      BehaviorSubject<bool>.seeded(false);
  final BehaviorSubject<bool> _autoPlaySubject =
      BehaviorSubject<bool>.seeded(true);
  final BehaviorSubject<StreamInfo?> _currentStreamInfoSubject =
      BehaviorSubject<StreamInfo?>.seeded(null);

  Stream<StreamInfo?> get currentStreamInfoStream => _currentStreamInfoSubject.stream;
  StreamInfo? get currentStreamInfo => _currentStreamInfoSubject.value;

  Timer? _saveQueueDebounceTimer;
  DateTime _lastPersistedAt = DateTime.fromMillisecondsSinceEpoch(0);
  Duration? _pendingResumePosition;
  Timer? _sleepTimer;
  Timer? _sleepTicker;
  DateTime? _sleepTargetTime;
  Duration? _sleepInitialDuration;
  bool _sleepEndOfTrack = false;
  final BehaviorSubject<Duration?> _sleepTimerRemainingSubject =
      BehaviorSubject<Duration?>.seeded(null);
  final BehaviorSubject<bool> _sleepEndOfTrackSubject =
      BehaviorSubject<bool>.seeded(false);
  int _crossfadeSeconds = 0;
  bool _crossfadeSuppressed = false;
  int get crossfadeSeconds => _crossfadeSuppressed ? 0 : _crossfadeSeconds;
  bool get isCrossfadeSuppressed => _crossfadeSuppressed;

  void _syncMixConfigToPlayer() {
    final p = _player;
    if (p is RustSoftifyAudioPlayer) {
      final effectiveSec = _crossfadeSuppressed ? 0 : _crossfadeSeconds;
      p.setMixConfig(gapless: true, crossfadeMs: effectiveSec * 1000);
    }
  }

  void setCrossfadeSuppressed(bool suppressed) {
    _crossfadeSuppressed = suppressed;
    _syncMixConfigToPlayer();
  }
  final BehaviorSubject<int> _crossfadeSecondsSubject =
      BehaviorSubject<int>.seeded(0);
  Stream<int> get crossfadeSecondsStream => _crossfadeSecondsSubject.stream;

  int _activePlayRequestId = 0;
  int _activePrefetchRequestId = 0;

  void setCrossfadeSeconds(int seconds) {
    final clamped = seconds.clamp(0, 12);
    _crossfadeSeconds = clamped;
    _crossfadeSecondsSubject.add(clamped);
    _syncMixConfigToPlayer();
  }

  StreamSubscription? _playerStateSubscription;
  StreamSubscription? _playbackEventSubscription;
  StreamSubscription? _audioSessionSubscription;
  StreamSubscription? _crossfadePositionSubscription;

  SoftifyAudioHandler({
    ISoftifyAudioPlayer? player,
    required IStreamResolver streamResolver,
    required ILibraryRepository libraryRepo,
    required IDownloadRepository downloadRepo,
    ICatalogRepository? catalogRepo,
    IEventLogger? eventLogger,
    ITasteProfileRepository? tasteRepo,
    IAutomixTailReorderer? automixTailReorderer,
    ILyricsProvider? lyricsProvider,
    AudioQualityPreset qualityPreset = AudioQualityPreset.standard,
    bool enableAudioSession = true,
    bool autoRestoreState = true,
  })  : _player = player ??
            ((Platform.isLinux || Platform.isAndroid)
                ? RustSoftifyAudioPlayer.createOrFallback()
                : JustAudioPlayerAdapter()),
        _streamResolver = streamResolver,
        _libraryRepo = libraryRepo,
        _downloadRepo = downloadRepo,
        _catalogRepo = catalogRepo,
        _eventLogger = eventLogger,
        _tasteRepo = tasteRepo,
        _automixTailReorderer = automixTailReorderer,
        _lyricsProvider = lyricsProvider,
        _qualityPreset = qualityPreset {
    _init(
      enableAudioSession: enableAudioSession,
      autoRestoreState: autoRestoreState,
    );
  }

  void _log(String message) {
    if (kDebugMode) {
      debugPrint(message);
    }
  }

  void setTrackSource(String source) {
    _currentTrackSource = source;
  }

  void _logTrackPlayEvent(Track? track, {required bool isCompleted}) {
    if (track == null) return;
    if (_isPrivateSession) return;
    if (_currentTrackSource == 'youtube_link' ||
        _currentTrackSource == 'podcast' ||
        track.isYoutube ||
        track.id.startsWith('yt_') ||
        track.id.startsWith('podcast_') ||
        track.sourceId.startsWith('podcast_')) {
      return;
    }
    final int listenedMs;
    if (isCompleted) {
      listenedMs = track.duration.inMilliseconds;
    } else {
      final now = DateTime.now();
      listenedMs = _currentTrackStartedAt != null
          ? now.difference(_currentTrackStartedAt!).inMilliseconds
          : 0;
    }

    final isStream = listenedMs >= 30000;
    if (isCompleted || isStream) {
      _sessionConsecutiveSkips = 0;
    } else {
      _sessionConsecutiveSkips++;
      final automix = _automixTailReorderer;
      if (_sessionConsecutiveSkips >= 2 &&
          automix != null &&
          _queue.length > _currentIndex + 2) {
        final reordered = automix.reorderTail(
          currentQueue: _queue,
          currentIndex: _currentIndex,
          hasBufferedNext: _player.hasPreloadedNext,
          sessionConsecutiveSkips: _sessionConsecutiveSkips,
        );
        _queue.clear();
        _queue.addAll(reordered);
        _syncQueueState();
      }
    }

    if (_eventLogger != null) {
      _eventLogger.logPlay(
        trackId: track.id,
        source: _currentTrackSource,
        listenedMs: listenedMs,
        durationMs: track.duration.inMilliseconds,
        saved: track.isLiked,
        addedToPlaylist: false,
        rankerVersion: 'v2',
      );
    }

    if (_tasteRepo != null) {
      unawaited(_tasteRepo.updateFromPlay(
        track: track,
        isStream: isStream,
        isEarlySkip: !isStream,
        isSave: track.isLiked,
      ).catchError((_) {}));
    }

    final double ratio = isCompleted
        ? 1.0
        : (track.duration.inMilliseconds > 0
            ? (listenedMs / track.duration.inMilliseconds).clamp(0.0, 1.0)
            : 0.0);
    unawaited(_libraryRepo.recordPlayHistory(track, ratio).catchError((_) {}));
  }

  // ==========================================
  // Public Streams & Getters
  // ==========================================

  Stream<Track?> get currentTrackStream => _currentTrackSubject.stream;
  Stream<List<Track>> get tracksQueueStream => _tracksQueueSubject.stream;
  Stream<AudioRepeatMode> get repeatModeStream => _repeatModeSubject.stream;
  Stream<bool> get shuffleModeStream => _shuffleModeSubject.stream;
  Stream<bool> get autoPlayStream => _autoPlaySubject.stream;

  Stream<Duration> get positionStream => _player.positionStream;
  Stream<Duration> get bufferedPositionStream => _player.bufferedPositionStream;
  Stream<Duration?> get durationStream => _player.durationStream;
  Duration get position => _player.position;

  Stream<Duration?> get sleepTimerRemainingStream =>
      _sleepTimerRemainingSubject.stream;
  Stream<bool> get sleepEndOfTrackStream => _sleepEndOfTrackSubject.stream;
  Duration? get sleepTimerRemaining => _sleepTimerRemainingSubject.value;
  bool get isSleepTimerEndOfTrack => _sleepEndOfTrack;
  bool get isSleepTimerActive =>
      _sleepTimerRemainingSubject.value != null || _sleepEndOfTrack;

  Track? get currentTrack =>
      (_currentIndex >= 0 && _currentIndex < _queue.length)
          ? _queue[_currentIndex]
          : null;
  List<Track> get currentQueue => List.unmodifiable(_queue);
  int get currentIndex => _currentIndex;
  AudioRepeatMode get repeatMode => _repeatMode;
  bool get isShuffleEnabled => _shuffleEnabled;
  bool get isAutoPlayEnabled => _autoPlay;

  // ==========================================
  // Sleep Timer Controls
  // ==========================================

  void setSleepTimer(Duration duration) {
    cancelSleepTimer();
    if (duration <= Duration.zero) {
      unawaited(pause());
      return;
    }
    _sleepInitialDuration = duration;
    _sleepEndOfTrack = false;
    _sleepEndOfTrackSubject.add(false);
    _sleepTargetTime = DateTime.now().add(duration);
    _sleepTimerRemainingSubject.add(duration);

    _sleepTimer = Timer(duration, () {
      final shouldFade = (_sleepInitialDuration?.inSeconds ?? 0) >= 15;
      _triggerSleepTimer(fadeDuration: shouldFade ? const Duration(seconds: 5) : Duration.zero);
    });

    _sleepTicker = Timer.periodic(const Duration(seconds: 1), (timer) {
      if (_sleepTargetTime == null) {
        timer.cancel();
        return;
      }
      final remaining = _sleepTargetTime!.difference(DateTime.now());
      if (remaining <= Duration.zero) {
        timer.cancel();
        final shouldFade = (_sleepInitialDuration?.inSeconds ?? 0) >= 15;
        _triggerSleepTimer(fadeDuration: shouldFade ? const Duration(seconds: 5) : Duration.zero);
      } else {
        _sleepTimerRemainingSubject.add(remaining);
      }
    });
  }

  void setSleepTimerEndOfTrack() {
    cancelSleepTimer();
    _sleepEndOfTrack = true;
    _sleepEndOfTrackSubject.add(true);
  }

  void cancelSleepTimer() {
    _sleepTimer?.cancel();
    _sleepTimer = null;
    _sleepTicker?.cancel();
    _sleepTicker = null;
    _sleepTargetTime = null;
    _sleepInitialDuration = null;
    if (_sleepTimerRemainingSubject.value != null) {
      _sleepTimerRemainingSubject.add(null);
    }
    if (_sleepEndOfTrack) {
      _sleepEndOfTrack = false;
      _sleepEndOfTrackSubject.add(false);
    }
  }

  Future<void> _triggerSleepTimer({Duration fadeDuration = Duration.zero}) async {
    cancelSleepTimer();
    if (_player.playing && fadeDuration > Duration.zero) {
      final initialVolume = _player.volume;
      const steps = 20;
      final stepDelay = Duration(milliseconds: fadeDuration.inMilliseconds ~/ steps);
      for (int i = 1; i <= steps; i++) {
        final progress = i / steps;
        final curve = cos(progress * (pi / 2.0));
        final currentVol = (initialVolume * curve).clamp(0.0, 1.0);
        await _player.setVolume(currentVol);
        await Future.delayed(stepDelay);
      }
      // 800ms silence tail before pause
      await _player.setVolume(0.0);
      await Future.delayed(const Duration(milliseconds: 800));
      await pause();
      await _player.setVolume(initialVolume);
    } else {
      await pause();
    }
  }

  // ==========================================
  // Initialization
  // ==========================================

  Future<void> _init({
    required bool enableAudioSession,
    required bool autoRestoreState,
  }) async {
    if (enableAudioSession) {
      _initAudioSession();
    }

    // Listen to player state events and broadcast to audio_service
    _playbackEventSubscription = _player.playbackEventStream.listen(
      _broadcastPlaybackState,
      onError: (err) {
        _log('[SoftifyAudioHandler] playbackEventStream error: $err');
        if (currentTrack != null && !_isTransitioningTrack) {
          final currentPos = _player.position;
          unawaited(_playCurrentIndex(forceFresh: true, initialPosition: currentPos));
        }
        _broadcastPlaybackState();
      },
    );

    // Listen to completion of tracks and recover from unexpected stream errors
    _playerStateSubscription = _player.playerStateStream.listen(
      (state) {
        if (state.processingState == ProcessingState.completed) {
          _onTrackCompleted();
        }
      },
      onError: (err) {
        _log('[SoftifyAudioHandler] playerStateStream error: $err');
        if (currentTrack != null && !_isTransitioningTrack) {
          final currentPos = _player.position;
          unawaited(_playCurrentIndex(forceFresh: true, initialPosition: currentPos));
        }
      },
    );

    // Listen to position for automatic DJ crossfade, speculative standby pre-warming & resume persistence
    _crossfadePositionSubscription = _player.positionStream.listen((pos) {
      if (_isTransitioningTrack) return;
      if (_player.playing && pos > Duration.zero) {
        final now = DateTime.now();
        if (now.difference(_lastPersistedAt) >= const Duration(seconds: 15)) {
          _lastPersistedAt = now;
          unawaited(_saveQueueStateImmediately());
        }
      }
      final dur = _player.duration ?? currentTrack?.duration;
      if (dur != null) {
        // 1. Eagerly queue the next track early (pos >= 4s) so Rust / standby buffer is ALWAYS hot
        //    before the Crossmix window, preventing accidental hard-skip without vocal overlap.
        if (pos >= const Duration(seconds: 4) &&
            !_player.hasPreloadedNext &&
            !_isPrefetching) {
          unawaited(_prefetchNextTrackStream());
        }

        // 2. On RustSoftifyAudioPlayer, Rust's decode thread performs the exact sample-accurate
        //    equal-power bass-swap vocal-overlap Crossmix natively at EOF — NEVER cut early from Dart!
        if (_player is! RustSoftifyAudioPlayer) {
          final nextTrack = _peekNextTrack();
          final effectiveCrossfade = _computeEffectiveCrossfade(currentTrack, nextTrack);
          if (effectiveCrossfade > Duration.zero &&
              pos >= dur - effectiveCrossfade) {
            if (_player.hasPreloadedNext) {
              final remaining = dur - pos;
              final actualFade = (remaining > Duration.zero && remaining < effectiveCrossfade)
                  ? remaining
                  : effectiveCrossfade;
              _onTrackCompleted(crossfade: actualFade);
            } else if (!_isPrefetching) {
              unawaited(_prefetchNextTrackStream());
            }
          }
        }
      }

      // 3. Real-time synchronized lyrics broadcast for lockscreen & notification panel
      final synced = _currentSyncedLyrics;
      if (synced != null && synced.lines.isNotEmpty) {
        final activeIdx = SpotifyLyricsSynchronizer.findActiveLineIndex(synced.lines, pos);
        final lineText = activeIdx >= 0 ? synced.lines[activeIdx].text.trim() : null;
        if (lineText != _lastBroadcastLyric) {
          _lastBroadcastLyric = lineText;
          _activeLyricSubject.add(lineText);
          final curItem = mediaItem.value;
          if (curItem != null && curItem.id == currentTrack?.id && !Platform.isLinux) {
            final displaySubtitle = (lineText != null && lineText.isNotEmpty)
                ? '♪ $lineText'
                : (currentTrack?.artist ?? '');
            mediaItem.add(curItem.copyWith(
              displaySubtitle: displaySubtitle,
              displayDescription: displaySubtitle,
            ));
          }
        }
      }
    });

    if (autoRestoreState) {
      await restorePersistedState();
    }

    _broadcastPlaybackState();
  }

  Future<void> _initAudioSession() async {
    try {
      final session = await AudioSession.instance;
      await session.configure(const AudioSessionConfiguration.music());
      _audioSessionSubscription = session.becomingNoisyEventStream.listen((_) {
        pause();
      });
    } catch (_) {
      // Non-fatal if audio session is unsupported in environment (e.g. tests)
    }
  }

  Timer? _bufferingWatchdogTimer;
  Duration _lastBufferingPosition = Duration.zero;

  void _checkBufferingWatchdog() {
    if (_player.playing && _player.processingState == ProcessingState.buffering) {
      if (_bufferingWatchdogTimer == null || !_bufferingWatchdogTimer!.isActive) {
        _lastBufferingPosition = _player.position;
        _bufferingWatchdogTimer = Timer(const Duration(seconds: 10), () {
          if (_player.playing &&
              _player.processingState == ProcessingState.buffering &&
              _player.position == _lastBufferingPosition &&
              !_isTransitioningTrack) {
            _log('[SoftifyAudioHandler] Buffering stalled for 10s on mobile connection. Triggering transparent recovery...');
            unawaited(_playCurrentIndex(forceFresh: true));
          }
        });
      }
    } else {
      _bufferingWatchdogTimer?.cancel();
      _bufferingWatchdogTimer = null;
    }
  }

  void _broadcastPlaybackState([PlaybackEvent? _]) {
    _checkBufferingWatchdog();
    final clampedPosition =
        _player.position < Duration.zero ? Duration.zero : _player.position;
    final clampedBuffered = _player.bufferedPosition < clampedPosition
        ? clampedPosition
        : _player.bufferedPosition;
    final playing = _isTransitioningTrack ? true : _player.playing;
    final processingState = _isTransitioningTrack
        ? AudioProcessingState.buffering
        : _mapProcessingState(_player.processingState);

    final durMs =
        (_player.duration ?? currentTrack?.duration)?.inMilliseconds ?? 0;
    AudioClockService.instance.updateAnchor(
      positionMs: clampedPosition.inMilliseconds,
      durationMs: durMs,
      isPaused: !playing,
      isBuffering: processingState == AudioProcessingState.buffering ||
          processingState == AudioProcessingState.loading,
      speed: _player.speed,
    );

    playbackState.add(
      PlaybackState(
        controls: [
          MediaControl.skipToPrevious,
          if (playing) MediaControl.pause else MediaControl.play,
          MediaControl.skipToNext,
          MediaControl.stop,
        ],
        systemActions: const {
          MediaAction.seek,
          MediaAction.seekForward,
          MediaAction.seekBackward,
          MediaAction.skipToPrevious,
          MediaAction.skipToNext,
          MediaAction.play,
          MediaAction.pause,
          MediaAction.stop,
          MediaAction.playPause,
        },
        androidCompactActionIndices: const [0, 1, 2],
        processingState: processingState,
        playing: playing,
        updatePosition: clampedPosition,
        bufferedPosition: clampedBuffered,
        speed: _player.speed,
        queueIndex: _currentIndex >= 0 ? _currentIndex : null,
      ),
    );
  }

  AudioProcessingState _mapProcessingState(ProcessingState state) {
    return switch (state) {
      ProcessingState.idle => AudioProcessingState.idle,
      ProcessingState.loading => AudioProcessingState.loading,
      ProcessingState.buffering => AudioProcessingState.buffering,
      ProcessingState.ready => AudioProcessingState.ready,
      ProcessingState.completed => AudioProcessingState.completed,
    };
  }

  MediaItem _trackToMediaItem(Track track, [String? activeLyric]) {
    final subtitle = (activeLyric != null && activeLyric.isNotEmpty)
        ? '♪ $activeLyric'
        : track.artist;
    return MediaItem(
      id: track.id,
      title: track.title,
      artist: track.artist,
      album: track.album,
      duration: track.duration,
      displayTitle: track.title,
      displaySubtitle: subtitle,
      displayDescription: subtitle,
      artUri: (track.coverUrl != null && track.coverUrl!.isNotEmpty)
          ? Uri.tryParse(track.coverUrl!)
          : Uri.parse('https://raw.githubusercontent.com/Sarthak-Cyb3r/softify/main/assets/logo/logo.png'),
      extras: {
        'sourceId': track.sourceId,
        'isLiked': track.isLiked,
        'currentLyric': activeLyric ?? '',
      },
    );
  }

  void _loadLyricsForCurrentTrack(Track track) {
    _currentSyncedLyrics = null;
    _lastBroadcastLyric = null;
    _activeLyricSubject.add(null);
    final provider = _lyricsProvider;
    if (provider == null) return;

    provider.getLyrics(track).then((synced) {
      if (currentTrack?.id == track.id) {
        _currentSyncedLyrics = synced;
      }
    }).catchError((_) {});
  }

  void _syncQueueState() {
    queue.add(_queue.map(_trackToMediaItem).toList());
    _tracksQueueSubject.add(List.unmodifiable(_queue));

    final cur = currentTrack;
    _currentTrackSubject.add(cur);
    if (cur != null) {
      mediaItem.add(_trackToMediaItem(cur));
    } else {
      mediaItem.add(null);
    }
  }

  // ==========================================
  // Playback Control (Overrides)
  // ==========================================

  @override
  Future<void> play() async {
    if (_queue.isEmpty) return;

    try {
      final session = await AudioSession.instance;
      await session.setActive(true);
    } catch (_) {}

    // pointAtFirstItemIfUnset: If at EOF or past queue bound, rewind to 0
    if (_currentIndex >= _queue.length ||
        _currentIndex < 0 ||
        (_player.processingState == ProcessingState.completed &&
            _currentIndex == _queue.length - 1)) {
      _currentIndex = 0;
      _syncQueueState();
      await _player.seek(Duration.zero);
    }

    if (_player.processingState == ProcessingState.idle ||
        _player.processingState == ProcessingState.completed ||
        (!_player.playing && _player.processingState != ProcessingState.ready)) {
      final resumePos = _pendingResumePosition;
      _pendingResumePosition = null;
      await _playCurrentIndex(initialPosition: resumePos);
    } else {
      await _player.play();
    }
  }

  @override
  Future<void> pause() async {
    _bufferingWatchdogTimer?.cancel();
    _bufferingWatchdogTimer = null;
    await _player.pause();
    await _saveQueueStateImmediately();
    playbackState.add(
      playbackState.value.copyWith(
        playing: false,
        processingState: _player.processingState == ProcessingState.ready
            ? AudioProcessingState.ready
            : AudioProcessingState.idle,
      ),
    );
  }

  @override
  Future<void> onTaskRemoved() async {
    await stop();
  }

  @override
  Future<void> stop() async {
    _isTransitioningTrack = false;
    _bufferingWatchdogTimer?.cancel();
    _bufferingWatchdogTimer = null;
    cancelSleepTimer();
    await _player.pause();
    await _player.stop();
    await _saveQueueStateImmediately();
    playbackState.add(
      playbackState.value.copyWith(
        processingState: AudioProcessingState.idle,
        playing: false,
      ),
    );
  }

  @override
  Future<void> seek(Duration position) async {
    await _player.seek(position);
  }

  Track? _peekNextTrack() {
    if (_queue.isEmpty || _currentIndex < 0) return null;
    if (_currentIndex < _queue.length - 1) {
      return _queue[_currentIndex + 1];
    } else if (_repeatMode == AudioRepeatMode.all && _queue.isNotEmpty) {
      return _queue[0];
    }
    return null;
  }

  Duration _computeEffectiveCrossfade(Track? from, Track? to) {
    if (_crossfadeSuppressed || _crossfadeSeconds <= 0) {
      return Duration.zero;
    }
    return Duration(seconds: _crossfadeSeconds);
  }

  @override
  Future<void> skipToNext({
    bool isNaturalTransition = false,
    Duration? transitionCrossfade,
  }) async {
    if (_queue.isEmpty) return;
    if (_isAdvancingTrack) return;
    _isAdvancingTrack = true;
    try {
      await _skipToNextImpl(
        isNaturalTransition: isNaturalTransition,
        transitionCrossfade: transitionCrossfade,
      );
    } finally {
      _isAdvancingTrack = false;
    }
  }

  Future<void> _skipToNextImpl({
    bool isNaturalTransition = false,
    Duration? transitionCrossfade,
  }) async {
    if (_queue.isEmpty) return;
    final previousTrack = currentTrack;
    if (!_isTransitioningTrack) {
      _logTrackPlayEvent(previousTrack, isCompleted: false);
    }

    if (_currentIndex < _queue.length - 1) {
      final targetNextTrack = _queue[_currentIndex + 1];
      final rustAutoAdv = _player is RustSoftifyAudioPlayer &&
          (_player as RustSoftifyAudioPlayer).hasAutoAdvanced;
      if (rustAutoAdv ||
          (_player.hasPreloadedNext && _currentlyPreloadingTrackId == targetNextTrack.id)) {
        _currentIndex++;
        _syncQueueState();
        final nextTrack = currentTrack;
        _currentlyPreloadingTrackId = null;
        _currentTrackStartedAt = DateTime.now();
        if (nextTrack != null) {
          _loadLyricsForCurrentTrack(nextTrack);
          if (_preloadedStreamInfo != null) {
            _currentStreamInfoSubject.add(_preloadedStreamInfo);
            _preloadedStreamInfo = null;
          }
        }
        final effectiveCrossfade =
            transitionCrossfade ?? _computeEffectiveCrossfade(previousTrack, nextTrack);
        try {
          await _player.playPreloadedNext(
            crossfade: effectiveCrossfade,
          );
        } catch (e) {
          _log('[SoftifyAudioHandler] playPreloadedNext failed: $e, falling back to _playCurrentIndex');
          await _playCurrentIndex(forceFresh: true);
          return;
        }
        if (nextTrack != null && !nextTrack.supportsSpeedPlayback && _player.speed != 1.0) {
          await _player.setSpeed(1.0);
        }
        _consecutiveFailures = 0;
        _debouncedSaveQueue();
        if (nextTrack != null && !_isPrivateSession) {
          unawaited(_libraryRepo.recordPlayHistory(nextTrack, 0.0).catchError((_) {}));
        }
        unawaited(_prefetchNextTrackStream());
        _checkAndPrefetchRecommendations();
        return;
      }

      if (_player.hasPreloadedNext) {
        _player.clearPreloadedNext();
      }
      _currentlyPreloadingTrackId = null;
      _preloadedStreamInfo = null;
      _currentIndex++;
      _syncQueueState();
      await _playCurrentIndex();
      _checkAndPrefetchRecommendations();
    } else if (_repeatMode == AudioRepeatMode.all) {
      if (_queue.isNotEmpty) {
        final targetNextTrack = _queue.first;
        final rustAutoAdv = _player is RustSoftifyAudioPlayer &&
            (_player as RustSoftifyAudioPlayer).hasAutoAdvanced;
        if (rustAutoAdv ||
            (_player.hasPreloadedNext && _currentlyPreloadingTrackId == targetNextTrack.id)) {
          _currentIndex = 0;
          _syncQueueState();
          final nextTrack = currentTrack;
          _currentlyPreloadingTrackId = null;
          _currentTrackStartedAt = DateTime.now();
          if (nextTrack != null) {
            _loadLyricsForCurrentTrack(nextTrack);
            if (_preloadedStreamInfo != null) {
              _currentStreamInfoSubject.add(_preloadedStreamInfo);
              _preloadedStreamInfo = null;
            }
          }
          final effectiveCrossfade =
              transitionCrossfade ?? _computeEffectiveCrossfade(previousTrack, nextTrack);
          try {
            await _player.playPreloadedNext(
              crossfade: effectiveCrossfade,
            );
          } catch (e) {
            _log('[SoftifyAudioHandler] playPreloadedNext failed on repeat all: $e, falling back to _playCurrentIndex');
            await _playCurrentIndex(forceFresh: true);
            return;
          }
          if (nextTrack != null && !nextTrack.supportsSpeedPlayback && _player.speed != 1.0) {
            await _player.setSpeed(1.0);
          }
          _consecutiveFailures = 0;
          _debouncedSaveQueue();
          if (nextTrack != null && !_isPrivateSession) {
            unawaited(_libraryRepo.recordPlayHistory(nextTrack, 0.0).catchError((_) {}));
          }
          unawaited(_prefetchNextTrackStream());
          _checkAndPrefetchRecommendations();
          return;
        }

        if (_player.hasPreloadedNext) {
          _player.clearPreloadedNext();
        }
        _currentlyPreloadingTrackId = null;
        _preloadedStreamInfo = null;
        _currentIndex = 0;
        _syncQueueState();
        await _playCurrentIndex();
        _checkAndPrefetchRecommendations();
      }
    } else {
      final seedTrack = currentTrack ?? previousTrack;
      if (_autoPlay && _catalogRepo != null && seedTrack != null) {
        await _fetchAndPlayRecommendations(seedTrack);
      } else {
        await stop();
      }
    }
  }

  @override
  Future<void> skipToPrevious() async {
    if (_queue.isEmpty) return;

    // If played more than 3 seconds, restart current track
    if (_player.position.inSeconds > 3) {
      await seek(Duration.zero);
      return;
    }

    final previousTrack = currentTrack;
    _logTrackPlayEvent(previousTrack, isCompleted: false);

    if (_currentIndex > 0) {
      _currentIndex--;
      _syncQueueState();
      await _playCurrentIndex();
    } else if (_repeatMode == AudioRepeatMode.all) {
      _currentIndex = _queue.length - 1;
      _syncQueueState();
      await _playCurrentIndex();
    } else {
      await seek(Duration.zero);
    }
  }

  @override
  Future<void> skipToQueueItem(int index) async {
    if (index < 0 || index >= _queue.length) return;
    final previousTrack = currentTrack;
    _logTrackPlayEvent(previousTrack, isCompleted: false);
    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;
    _currentIndex = index;
    _syncQueueState();
    unawaited(_prefetchNextTrackStream());
    await _playCurrentIndex();
    _checkAndPrefetchRecommendations();
  }

  @override
  Future<void> playFromSearch(String query, [Map<String, dynamic>? extras]) async {
    final effectiveQuery = query.trim().isNotEmpty
        ? query.trim()
        : (extras?['query'] as String? ??
            extras?['android.intent.extra.title'] as String? ??
            extras?['android.intent.extra.artist'] as String? ??
            extras?['android.intent.extra.album'] as String? ??
            '').trim();

    if (effectiveQuery.isEmpty) return;

    final intent = VoiceSearchMatcher.parseIntent(effectiveQuery);
    final focus = extras?['android.intent.extra.focus'] as String?;
    final isShuffleRequested = intent.isShuffle ||
        extras?['shuffle'] == true ||
        focus == 'vnd.android.cursor.item/playlist';

    // 1. Album Intent
    if (intent.type == VoiceIntentType.playAlbum || focus == 'vnd.android.cursor.item/album') {
      final albumName = intent.albumName ?? effectiveQuery;
      final artistName = intent.artistName ?? extras?['android.intent.extra.artist'] as String?;
      List<Track> albumTracks = [];

      if (_catalogRepo != null && artistName != null && artistName.isNotEmpty) {
        try {
          albumTracks = await _catalogRepo.getAlbumTracks(albumName, artistName);
        } catch (_) {}
      }

      if (albumTracks.isEmpty) {
        final localTracks = await _libraryRepo.searchLocalTracks(albumName, limit: 30);
        albumTracks = localTracks
            .where((t) => t.album?.trim().toLowerCase() == albumName.toLowerCase())
            .toList();
      }

      if (albumTracks.isNotEmpty) {
        if (isShuffleRequested) {
          await setShuffleEnabled(true);
        }
        await setQueue(albumTracks, startIndex: 0);
        return;
      }
    }

    // 2. Shuffle / Play Artist Intent
    if (intent.type == VoiceIntentType.shuffleArtist ||
        intent.type == VoiceIntentType.playArtist ||
        focus == 'vnd.android.cursor.item/artist') {
      final artistName = intent.artistName ?? effectiveQuery;
      List<Track> artistTracks = [];

      if (_catalogRepo != null) {
        try {
          artistTracks = await _catalogRepo.getArtistTracks(artistName, limit: 30);
        } catch (_) {}
      }

      final localTracks = await _libraryRepo.searchLocalTracks(artistName, limit: 30);
      final combined = <Track>[];
      final seenIds = <String>{};

      for (final t in [...localTracks, ...artistTracks]) {
        if (seenIds.add(t.id)) {
          combined.add(t);
        }
      }

      if (combined.isNotEmpty) {
        if (isShuffleRequested) {
          await setShuffleEnabled(true);
        }
        await setQueue(combined, startIndex: 0);
        return;
      }
    }

    // 3. Track / Natural Query Voice Search
    final candidates = <Track>[];
    final seenIds = <String>{};

    try {
      final local = await _libraryRepo.searchLocalTracks(effectiveQuery, limit: 30);
      for (final t in local) {
        if (seenIds.add(t.id)) candidates.add(t);
      }
    } catch (_) {}

    if (_catalogRepo != null) {
      try {
        final online = await _catalogRepo.search(effectiveQuery, limit: 20);
        for (final t in online) {
          if (seenIds.add(t.id)) candidates.add(t);
        }
      } catch (_) {}
    }

    // Fallback: If no candidate found and intent parsed a track title, search title
    if (candidates.isEmpty && intent.trackTitle != null && intent.trackTitle!.isNotEmpty) {
      final fallbackQuery = intent.trackTitle!;
      try {
        final local = await _libraryRepo.searchLocalTracks(fallbackQuery, limit: 30);
        for (final t in local) {
          if (seenIds.add(t.id)) candidates.add(t);
        }
      } catch (_) {}

      if (_catalogRepo != null) {
        try {
          final online = await _catalogRepo.search(fallbackQuery, limit: 20);
          for (final t in online) {
            if (seenIds.add(t.id)) candidates.add(t);
          }
        } catch (_) {}
      }
    }

    if (candidates.isEmpty) return;

    // Rank candidates using VoiceSearchMatcher
    final ranked = VoiceSearchMatcher.rankAll(effectiveQuery, candidates);
    final best = VoiceSearchMatcher.findBest(effectiveQuery, candidates);

    final targetTrack = best ?? (ranked.isNotEmpty ? ranked.first.track : candidates.first);
    final queue = ranked.isNotEmpty ? ranked.map((s) => s.track).toList() : candidates;
    final startIndex = queue.indexWhere((t) => t.id == targetTrack.id);

    if (isShuffleRequested) {
      await setShuffleEnabled(true);
    }

    await playTrack(targetTrack, queue: queue, startIndex: startIndex >= 0 ? startIndex : 0);
  }

  // ==========================================
  // Custom Playback Operations
  // ==========================================

  Future<void> playTrack(Track track, {List<Track>? queue, int? startIndex}) async {
    if (queue != null && queue.isNotEmpty) {
      final index = startIndex ?? queue.indexWhere((t) => t.id == track.id);
      await setQueue(queue, startIndex: index >= 0 ? index : 0);
      return;
    }
    if (!track.isYoutube && _currentTrackSource == 'youtube_link') {
      _currentTrackSource = 'catalog';
    }
    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;
    _queue.clear();
    _queue.add(track);
    _unshuffledQueue = [track];
    _currentIndex = 0;
    _syncQueueState();
    await _playCurrentIndex();
    _checkAndPrefetchRecommendations();
  }

  Future<void> setQueue(List<Track> tracks, {int startIndex = 0}) async {
    final firstTrack = tracks.isNotEmpty ? tracks[startIndex.clamp(0, tracks.length - 1)] : null;
    if (firstTrack != null && !firstTrack.isYoutube && _currentTrackSource == 'youtube_link') {
      _currentTrackSource = 'catalog';
    }
    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;
    _queue.clear();
    _queue.addAll(tracks);
    _unshuffledQueue = List.from(tracks);
    _currentIndex =
        (startIndex >= 0 && startIndex < tracks.length) ? startIndex : 0;
    _syncQueueState();
    unawaited(_prefetchNextTrackStream());
    await _playCurrentIndex();
    _checkAndPrefetchRecommendations();
  }

  Future<void> addToQueue(Track track) async {
    _queue.add(track);
    _unshuffledQueue.add(track);
    if (_currentIndex == -1) {
      _currentIndex = 0;
    }
    _syncQueueState();
    _debouncedSaveQueue();
    if (_currentIndex >= 0 && _queue.length - 1 == _currentIndex + 1) {
      unawaited(_prefetchNextTrackStream());
    }
  }

  Future<void> playNext(Track track) async {
    if (_queue.isEmpty || _currentIndex == -1) {
      await playTrack(track);
      return;
    }

    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;
    _queue.insert(_currentIndex + 1, track);
    _unshuffledQueue.add(track);
    _syncQueueState();
    _debouncedSaveQueue();
    unawaited(_prefetchNextTrackStream());
  }

  void updateTrackLikedState(String trackId, bool isLiked) {
    bool changed = false;
    for (int i = 0; i < _queue.length; i++) {
      if (_queue[i].id == trackId || _queue[i].sourceId == trackId) {
        _queue[i] = _queue[i].copyWith(isLiked: isLiked);
        changed = true;
      }
    }
    for (int i = 0; i < _unshuffledQueue.length; i++) {
      if (_unshuffledQueue[i].id == trackId || _unshuffledQueue[i].sourceId == trackId) {
        _unshuffledQueue[i] = _unshuffledQueue[i].copyWith(isLiked: isLiked);
      }
    }
    if (_currentIndex >= 0 && _currentIndex < _queue.length) {
      final cur = _queue[_currentIndex];
      if (cur.id == trackId || cur.sourceId == trackId) {
        _currentTrackSubject.add(cur);
        if (mediaItem.value != null) {
          final extras = Map<String, dynamic>.from(mediaItem.value!.extras ?? {});
          extras['isLiked'] = isLiked;
          mediaItem.add(mediaItem.value!.copyWith(extras: extras));
        }
      }
    }
    if (changed) {
      _syncQueueState();
      _debouncedSaveQueue();
    }
  }

  void updateTrackMetadata(Track updatedTrack) {
    bool changed = false;
    for (int i = 0; i < _queue.length; i++) {
      if (_queue[i].id == updatedTrack.id || _queue[i].sourceId == updatedTrack.sourceId) {
        _queue[i] = updatedTrack.copyWith(
          isLiked: _queue[i].isLiked,
        );
        changed = true;
      }
    }
    for (int i = 0; i < _unshuffledQueue.length; i++) {
      if (_unshuffledQueue[i].id == updatedTrack.id || _unshuffledQueue[i].sourceId == updatedTrack.sourceId) {
        _unshuffledQueue[i] = updatedTrack.copyWith(
          isLiked: _unshuffledQueue[i].isLiked,
        );
      }
    }
    if (changed) {
      _syncQueueState();
      _debouncedSaveQueue();
    }
  }

  Future<void> reorderQueue(int oldIndex, int newIndex) async {
    if (oldIndex < 0 ||
        oldIndex >= _queue.length ||
        newIndex < 0 ||
        newIndex >= _queue.length) {
      return;
    }

    final item = _queue.removeAt(oldIndex);
    _queue.insert(newIndex, item);

    if (_currentIndex == oldIndex) {
      _currentIndex = newIndex;
    } else if (oldIndex < _currentIndex && newIndex >= _currentIndex) {
      _currentIndex--;
    } else if (oldIndex > _currentIndex && newIndex <= _currentIndex) {
      _currentIndex++;
    }

    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;
    _syncQueueState();
    _debouncedSaveQueue();
    unawaited(_prefetchNextTrackStream());
  }

  @override
  Future<void> removeQueueItemAt(int index) async {
    if (index < 0 || index >= _queue.length) return;

    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;

    if (index == _currentIndex) {
      _queue.removeAt(index);
      if (_currentIndex >= _queue.length) {
        _currentIndex = _queue.length - 1;
      }
      _syncQueueState();
      if (_currentIndex >= 0) {
        await _playCurrentIndex();
      } else {
        await stop();
      }
    } else {
      if (index < _currentIndex) {
        _currentIndex--;
      }
      _queue.removeAt(index);
      _syncQueueState();
    }

    _debouncedSaveQueue();
    unawaited(_prefetchNextTrackStream());
  }

  Future<void> clearQueue() async {
    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;
    _queue.clear();
    _unshuffledQueue.clear();
    _currentIndex = -1;
    _syncQueueState();
    await _player.stop();
    await _libraryRepo.clearQueueState();
  }

  /// Clears upcoming tracks in the queue while keeping currently playing song active.
  Future<void> clearUpcomingQueue() async {
    if (_queue.isEmpty) return;

    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;

    if (_currentIndex < 0) {
      _queue.clear();
      _unshuffledQueue.clear();
    } else if (_currentIndex < _queue.length - 1) {
      _queue.removeRange(_currentIndex + 1, _queue.length);
      final currentTrackId = _queue[_currentIndex].id;
      final unIdx = _unshuffledQueue.indexWhere((t) => t.id == currentTrackId);
      if (unIdx >= 0 && unIdx < _unshuffledQueue.length - 1) {
        _unshuffledQueue.removeRange(unIdx + 1, _unshuffledQueue.length);
      }
    } else {
      return;
    }

    _syncQueueState();
    _debouncedSaveQueue();
  }

  /// Shuffles upcoming tracks only without touching the currently playing track or history.
  Future<void> shuffleUpcomingOnly() async {
    if (_queue.isEmpty) return;

    final startIndex = _currentIndex >= 0 ? _currentIndex + 1 : 0;
    final upcomingCount = _queue.length - startIndex;
    if (upcomingCount <= 1) return;

    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;

    final upcoming = _queue.sublist(startIndex);
    upcoming.shuffle(Random());
    _queue.removeRange(startIndex, _queue.length);
    _queue.addAll(upcoming);

    _syncQueueState();
    _debouncedSaveQueue();
    unawaited(_prefetchNextTrackStream());
  }

  /// Reverses upcoming tracks only without touching the currently playing track.
  Future<void> reverseUpcomingOnly() async {
    if (_queue.isEmpty) return;

    final startIndex = _currentIndex >= 0 ? _currentIndex + 1 : 0;
    final upcomingCount = _queue.length - startIndex;
    if (upcomingCount <= 1) return;

    _player.clearPreloadedNext();
    _currentlyPreloadingTrackId = null;
    _preloadedStreamInfo = null;

    final upcoming = _queue.sublist(startIndex);
    final reversed = upcoming.reversed.toList();
    _queue.removeRange(startIndex, _queue.length);
    _queue.addAll(reversed);

    _syncQueueState();
    _debouncedSaveQueue();
    unawaited(_prefetchNextTrackStream());
  }

  @override
  Future<void> setRepeatMode(AudioServiceRepeatMode repeatMode) async {
    final mode = switch (repeatMode) {
      AudioServiceRepeatMode.none => AudioRepeatMode.off,
      AudioServiceRepeatMode.all => AudioRepeatMode.all,
      AudioServiceRepeatMode.one => AudioRepeatMode.one,
      _ => AudioRepeatMode.off,
    };
    await setAudioRepeatMode(mode);
  }

  Future<void> setAudioRepeatMode(AudioRepeatMode mode) async {
    _repeatMode = mode;
    _repeatModeSubject.add(mode);
    if (mode == AudioRepeatMode.all) {
      unawaited(_prefetchNextTrackStream());
    } else if (mode == AudioRepeatMode.off) {
      _checkAndPrefetchRecommendations();
    }
  }

  @override
  Future<void> setShuffleMode(AudioServiceShuffleMode shuffleMode) async {
    final enabled = shuffleMode == AudioServiceShuffleMode.all ||
        shuffleMode == AudioServiceShuffleMode.group;
    await setShuffleEnabled(enabled);
  }

  Future<void> setShuffleEnabled(bool enabled) async {
    if (_shuffleEnabled == enabled) return;
    _shuffleEnabled = enabled;
    _shuffleModeSubject.add(enabled);

    if (enabled) {
      if (_queue.isNotEmpty && _currentIndex >= 0) {
        final current = _queue[_currentIndex];
        final remaining = <Track>[];
        for (int i = 0; i < _queue.length; i++) {
          if (i != _currentIndex) remaining.add(_queue[i]);
        }
        remaining.shuffle(Random());
        _queue.clear();
        _queue.add(current);
        _queue.addAll(remaining);
        _currentIndex = 0;
      }
    } else {
      if (_unshuffledQueue.isNotEmpty && currentTrack != null) {
        final current = currentTrack!;
        final queueKeys = _queue.map((t) => t.id).toSet();
        final restored = _unshuffledQueue
            .where((t) => queueKeys.contains(t.id))
            .toList();
        if (restored.isNotEmpty) {
          final newIdx = restored.indexWhere((t) => t.id == current.id);
          _queue.clear();
          _queue.addAll(restored);
          _currentIndex = newIdx != -1 ? newIdx : 0;
        }
      }
    }

    _syncQueueState();
    _debouncedSaveQueue();
  }

  Future<void> setVolume(double volume) => _player.setVolume(volume);
  double get volume => _player.volume;
  Stream<double> get volumeStream => _player.volumeStream;

  @override
  Future<void> setSpeed(double speed) async {
    await _player.setSpeed(speed);
    _broadcastPlaybackState(PlaybackEvent());
  }

  double get speed => _player.speed;
  Stream<double> get speedStream => _player.speedStream;

  // Private Listening Session (Incognito)
  bool _isPrivateSession = false;
  bool get isPrivateSession => _isPrivateSession;
  set isPrivateSession(bool value) => _isPrivateSession = value;
  void setPrivateSession(bool enabled) => _isPrivateSession = enabled;

  // Equalizer API
  Future<void> setEqualizerEnabled(bool enabled) => _player.setEqualizerEnabled(enabled);
  Future<void> setEqualizerBands(List<double> gains) => _player.setEqualizerBands(gains);
  Future<void> setLoudnessEnhancerGain(double gain) => _player.setLoudnessEnhancerGain(gain);
  Future<void> setBassBoost(double boost) => _player.setBassBoost(boost);
  Future<List<double>> getBandFrequencies() => _player.getBandFrequencies();

  // ==========================================
  // JIT Resolution & Offline-First Playback
  // ==========================================

  Future<void> _playCurrentIndex({
    bool forceFresh = false,
    Duration? initialPosition,
  }) async {
    final requestId = ++_activePlayRequestId;

    if (_queue.isEmpty || _currentIndex < 0 || _currentIndex >= _queue.length) {
      return;
    }

    final track = _queue[_currentIndex];
    _syncQueueState();
    _currentTrackStartedAt = DateTime.now();
    _loadLyricsForCurrentTrack(track);

    // Reset playback speed to 1.0x asynchronously so manual track switching is instant
    if (!track.supportsSpeedPlayback && _player.speed != 1.0) {
      unawaited(_player.setSpeed(1.0));
    }
    if (requestId != _activePlayRequestId) return;

    try {
      // 1. Check offline download or local device file first (D7: zero network data usage)
      String? downloadedFilePath =
          await _downloadRepo.getDownloadedFilePath(track.id);
      if (requestId != _activePlayRequestId) return;

      final isPathLike = track.sourceId.startsWith('/') ||
          track.sourceId.startsWith('file://');
      final isLocalTrack = track.id.startsWith('local_') ||
          (isPathLike && await File(track.sourceId).exists());

      if (downloadedFilePath == null && isLocalTrack && isPathLike) {
        if (await File(track.sourceId).exists()) {
          downloadedFilePath = track.sourceId;
        }
      }

      if (downloadedFilePath != null) {
        try {
          if (requestId != _activePlayRequestId) return;
          await _player.setFilePath(
            downloadedFilePath,
            initialPosition: initialPosition,
          );
          if (requestId != _activePlayRequestId) return;
          _currentStreamInfoSubject.add(
            StreamInfo(
              url: Uri.file(downloadedFilePath),
              container: downloadedFilePath.endsWith('.flac')
                  ? 'flac'
                  : (downloadedFilePath.endsWith('.mp3') ? 'mp3' : 'm4a'),
              bitrate: downloadedFilePath.endsWith('.flac') ? 1411000 : 320000,
              codec: downloadedFilePath.endsWith('.flac') ? 'flac' : 'aac',
              expiresAt: DateTime.now().add(const Duration(days: 365)),
              providerName: isLocalTrack ? 'local_audio' : 'offline_cached',
            ),
          );
          await _player.play();
          if (requestId != _activePlayRequestId) return;
          _consecutiveFailures = 0;
          _debouncedSaveQueue();
          if (!_isPrivateSession) {
            unawaited(_libraryRepo.recordPlayHistory(track, 0.0).catchError((_) {}));
          }
          unawaited(_prefetchNextTrackStream());
          return;
        } catch (downloadErr) {
          if (requestId != _activePlayRequestId) return;
          _log('[SoftifyAudioHandler] Local file playback failed ($downloadErr)');
          if (track.id.startsWith('local_')) {
            rethrow;
          }
        }
      } else if (track.id.startsWith('local_')) {
        _log('[SoftifyAudioHandler] Local track file not found on disk: ${track.sourceId}');
        throw FileSystemException('Local file not found on device', track.sourceId);
      }

      // 2. JIT Stream URL Resolution (D5)
      _log('[SoftifyAudioHandler] Resolving stream for "${track.title}" (${track.artist})...');
      final streamInfo = await _streamResolver.resolve(
        track,
        quality: _qualityPreset,
        forceFresh: forceFresh,
      );
      if (requestId != _activePlayRequestId) return;

      _currentStreamInfoSubject.add(streamInfo);
      _log('[SoftifyAudioHandler] Resolved stream: ${streamInfo.providerName}, container=${streamInfo.container}');

      await _player.setUrl(
        streamInfo.url.toString(),
        headers: streamInfo.headers,
        initialPosition: initialPosition,
      );
      if (requestId != _activePlayRequestId) return;

      _log('[SoftifyAudioHandler] Player setUrl completed, calling play()...');
      await _player.play();
      if (requestId != _activePlayRequestId) return;

      _log('[SoftifyAudioHandler] Player play() called successfully!');
      _consecutiveFailures = 0;
      _debouncedSaveQueue();
      if (!_isPrivateSession) {
        unawaited(_libraryRepo.recordPlayHistory(track, 0.0).catchError((_) {}));
      }
      unawaited(_prefetchNextTrackStream());
      _checkAndPrefetchRecommendations();
    } catch (e, st) {
      if (requestId != _activePlayRequestId) {
        // Superseded by newer track selection; discard cleanly without retry or error.
        return;
      }
      _log('[SoftifyAudioHandler] ERROR playing "${track.title}": $e\n$st');
      // HTTP 403 Forbidden / Expired URL: Trigger transparent JIT re-resolution.
      // Preserve initialPosition (never leak previous track's _player.position onto a new song).
      if (!forceFresh) {
        return _playCurrentIndex(
          forceFresh: true,
          initialPosition: initialPosition,
        );
      }

      // Track failed after fresh resolution
      _consecutiveFailures++;
      if (_currentTrackSource == 'youtube_link') {
        rethrow;
      }
      if (_consecutiveFailures < 3) {
        await _libraryRepo.markTrackUnavailable(track.id, true);
        _isAdvancingTrack = false;
        await skipToNext();
      } else {
        // Exhausted fallbacks: Stop playback after N = 3 consecutive failures
        _consecutiveFailures = 0;
        await stop();
      }
    }
  }

  Future<void> _onTrackCompleted({Duration? crossfade}) async {
    if (_isTransitioningTrack) return;
    _isTransitioningTrack = true;

    try {
      final completed = currentTrack;
      if (completed != null) {
        _logTrackPlayEvent(completed, isCompleted: true);
        _currentTrackStartedAt = null;
        if (!_isPrivateSession) {
          unawaited(_libraryRepo.recordPlayHistory(completed, 1.0).catchError((_) {}));
        }
      }

      if (_sleepEndOfTrack) {
        cancelSleepTimer();
        await pause();
        return;
      }

      if (_repeatMode == AudioRepeatMode.one) {
        await seek(Duration.zero);
        await play();
        return;
      }

      await skipToNext(isNaturalTransition: true, transitionCrossfade: crossfade);
    } finally {
      _isTransitioningTrack = false;
    }
  }

  Future<void> _prefetchNextTrackStream() async {
    if (_queue.isEmpty || _currentIndex < 0) return;

    final int nextIdx;
    if (_currentIndex < _queue.length - 1) {
      nextIdx = _currentIndex + 1;
    } else if (_repeatMode == AudioRepeatMode.all && _queue.isNotEmpty) {
      nextIdx = 0;
    } else {
      return;
    }

    // 1. Pre-warm only the single immediate next track (avoids saturating network/UI on slow links)
    final nextTrack = _queue[nextIdx];
    if (_currentlyPreloadingTrackId == nextTrack.id && _player.hasPreloadedNext) {
      return;
    }
    if (_isPrefetching) return;
    _isPrefetching = true;
    _currentlyPreloadingTrackId = nextTrack.id;
    final prefetchId = ++_activePrefetchRequestId;

    try {
      await () async {
        // 1. Check if next track is downloaded offline or local file (skip stat for remote URLs/IDs)
        final nextIsPathLike = nextTrack.sourceId.startsWith('/') ||
            nextTrack.sourceId.startsWith('file://');
        final isLocalTrack = nextTrack.id.startsWith('local_') ||
            (nextIsPathLike && await File(nextTrack.sourceId).exists());

        String? downloadedPath =
            await _downloadRepo.getDownloadedFilePath(nextTrack.id);
        if (prefetchId != _activePrefetchRequestId) return;

        if (downloadedPath == null && isLocalTrack) {
          if (await File(nextTrack.sourceId).exists()) {
            downloadedPath = nextTrack.sourceId;
          }
        }
        if (downloadedPath != null) {
          if (_currentlyPreloadingTrackId == nextTrack.id && prefetchId == _activePrefetchRequestId) {
            _preloadedStreamInfo = StreamInfo(
              url: Uri.file(downloadedPath),
              container: downloadedPath.endsWith('.flac') ? 'flac' : (downloadedPath.endsWith('.mp3') ? 'mp3' : 'm4a'),
              bitrate: downloadedPath.endsWith('.flac') ? 1411000 : 320000,
              codec: downloadedPath.endsWith('.flac') ? 'flac' : 'aac',
              expiresAt: DateTime.now().add(const Duration(days: 365)),
              providerName: isLocalTrack ? 'local_audio' : 'offline_cached',
            );
            await _player.preloadNextFilePath(downloadedPath);
          }
          return;
        }

        // 2. Resolve network stream URL in background
        final streamInfo = await _streamResolver.resolve(
          nextTrack,
          quality: _qualityPreset,
          forceFresh: false,
        );
        if (prefetchId != _activePrefetchRequestId) return;

        if (_currentlyPreloadingTrackId == nextTrack.id && prefetchId == _activePrefetchRequestId) {
          _preloadedStreamInfo = streamInfo;
          await _player.preloadNextUrl(
            streamInfo.url.toString(),
            headers: streamInfo.headers,
          );
        }
      }().timeout(const Duration(seconds: 12));
    } catch (_) {
      // Best-effort prefetch; clear lock and player standby buffer so no stale audio lingers
      if (_currentlyPreloadingTrackId == nextTrack.id) {
        _player.clearPreloadedNext();
        _currentlyPreloadingTrackId = null;
        _preloadedStreamInfo = null;
      }
    } finally {
      _isPrefetching = false;
    }
  }

  Future<void> setAutoPlayEnabled(bool enabled) async {
    if (_autoPlay == enabled) return;
    _autoPlay = enabled;
    _autoPlaySubject.add(enabled);
    if (enabled) {
      _checkAndPrefetchRecommendations();
    }
  }

  void _checkAndPrefetchRecommendations() {
    final activeTrack = currentTrack;
    if (activeTrack != null &&
        (activeTrack.id.startsWith('podcast_') ||
         activeTrack.sourceId.startsWith('podcast_'))) {
      return;
    }
    if (_currentTrackSource == 'podcast') {
      if (activeTrack != null &&
          !activeTrack.id.startsWith('podcast_') &&
          !activeTrack.sourceId.startsWith('podcast_')) {
        _currentTrackSource = 'catalog';
      } else {
        return;
      }
    }
    if (_repeatMode != AudioRepeatMode.off) return; // Never append autoplay recommendations when repeat is active
    if (!_autoPlay || _catalogRepo == null || _isPrefetchingRecommendations) return;
    if (_queue.isEmpty || _currentIndex < 0) return;

    final remaining = _queue.length - 1 - _currentIndex;
    if (remaining <= 1) {
      final seedTrack = _queue.last;
      if (seedTrack.id.startsWith('podcast_') ||
          seedTrack.sourceId.startsWith('podcast_')) {
        return;
      }
      _prefetchQueueRecommendations(seedTrack);
    }
  }

  Future<List<Track>> _resolveRecommendedTracks(Track seedTrack) async {
    final existingIds = <String>{
      for (final t in _queue) ...[t.id, t.sourceId],
      seedTrack.id,
      seedTrack.sourceId,
    };

    // 1. Prefer Rust RecommendationEngine when libsoftify_capi.so is active
    final rustRecs = RustBackendBridge.instance.recommendTracks(
      seed: seedTrack,
      existingQueue: List<Track>.from(_queue),
      limit: 12,
    );
    if (rustRecs != null && rustRecs.isNotEmpty) {
      final rustFresh = rustRecs
          .where((t) => !existingIds.contains(t.id) && !existingIds.contains(t.sourceId))
          .toList();
      if (rustFresh.isNotEmpty) {
        return rustFresh;
      }
    }

    // 2. Fallback to ICatalogRepository (used in pure-Dart tests or when Rust returns empty)
    if (_catalogRepo == null) return const [];
    final related = await _catalogRepo
        .getRelatedTracks(seedTrack)
        .timeout(const Duration(seconds: 10), onTimeout: () => <Track>[])
        .catchError((_) => <Track>[]);
    var fresh = related
        .where((t) => !existingIds.contains(t.id) && !existingIds.contains(t.sourceId))
        .toList();

    if (fresh.isEmpty && seedTrack.artist.isNotEmpty && seedTrack.artist != 'Unknown') {
      try {
        final artistResults = await _catalogRepo
            .search(seedTrack.artist, limit: 15)
            .timeout(const Duration(seconds: 8), onTimeout: () => <Track>[]);
        fresh = artistResults
            .where((t) => !existingIds.contains(t.id) && !existingIds.contains(t.sourceId))
            .toList();
      } catch (_) {}
    }
    return fresh;
  }

  Future<void> _prefetchQueueRecommendations(Track seedTrack) async {
    if (_isPrefetchingRecommendations) return;
    _isPrefetchingRecommendations = true;
    final future = () async {
      try {
        _log('[SoftifyAudioHandler] Autoplay pre-fetching similar tracks for "${seedTrack.title}" in background...');
        final fresh = await _resolveRecommendedTracks(seedTrack);
        if (fresh.isNotEmpty) {
          final currentIds = <String>{
            for (final t in _queue) ...[t.id, t.sourceId],
          };
          final deduped = fresh
              .where((t) => !currentIds.contains(t.id) && !currentIds.contains(t.sourceId))
              .toList();
          if (deduped.isNotEmpty) {
            final neededNextPrefetch = _currentIndex == _queue.length - 1;
            _queue.addAll(deduped);
            _unshuffledQueue.addAll(deduped);
            _syncQueueState();
            _debouncedSaveQueue();
            if (neededNextPrefetch) {
              unawaited(_prefetchNextTrackStream());
            }
            _log('[SoftifyAudioHandler] Appended ${deduped.length} recommended tracks to queue.');
          }
        }
      } catch (e) {
        _log('[SoftifyAudioHandler] Background pre-fetch recommendations error: $e');
      } finally {
        _isPrefetchingRecommendations = false;
        _inFlightRecommendations = null;
      }
    }();
    _inFlightRecommendations = future;
    await future;
  }

  Future<void> _fetchAndPlayRecommendations(Track seedTrack) async {
    if (seedTrack.id.startsWith('podcast_') ||
        seedTrack.sourceId.startsWith('podcast_')) {
      await stop();
      return;
    }

    // Wait for any in-flight background recommendation fetch first to avoid racing & premature stop()
    if (_inFlightRecommendations != null) {
      try {
        await _inFlightRecommendations!.timeout(const Duration(seconds: 6));
      } catch (_) {}
    }

    // If the queue already got new items (e.g. from background prefetch):
    if (_currentIndex < _queue.length - 1) {
      _currentIndex++;
      _syncQueueState();
      await _playCurrentIndex();
      _checkAndPrefetchRecommendations();
      return;
    }

    try {
      _log('[SoftifyAudioHandler] End of queue reached. Autoplay fetching recommendations for "${seedTrack.title}" (${seedTrack.artist})...');
      final fresh = await _resolveRecommendedTracks(seedTrack);

      // Re-check: did the queue get more tracks while awaiting?
      if (_currentIndex < _queue.length - 1) {
        _currentIndex++;
        _syncQueueState();
        await _playCurrentIndex();
        _checkAndPrefetchRecommendations();
        return;
      }

      if (fresh.isNotEmpty) {
        final currentIds = <String>{
          for (final t in _queue) ...[t.id, t.sourceId],
        };
        final deduped = fresh
            .where((t) => !currentIds.contains(t.id) && !currentIds.contains(t.sourceId))
            .toList();
        if (deduped.isNotEmpty) {
          _queue.addAll(deduped);
          _unshuffledQueue.addAll(deduped);
          _currentIndex++;
          _syncQueueState();
          await _playCurrentIndex();
          _checkAndPrefetchRecommendations();
          return;
        }
      }
    } catch (e) {
      _log('[SoftifyAudioHandler] Failed to load autoplay recommendations: $e');
    }
    await stop();
  }

  // ==========================================
  // State Persistence
  // ==========================================

  void _debouncedSaveQueue() {
    _saveQueueDebounceTimer?.cancel();
    _saveQueueDebounceTimer = Timer(const Duration(seconds: 2), () {
      _saveQueueStateImmediately();
    });
  }

  Future<void> _saveQueueStateImmediately() async {
    if (_queue.isNotEmpty && _currentIndex >= 0) {
      final posToSave = (_player.position > Duration.zero)
          ? _player.position
          : (_pendingResumePosition ?? Duration.zero);
      await _libraryRepo.saveQueueState(
        _queue,
        _currentIndex,
        posToSave,
      );
    }
  }

  Future<void> restorePersistedState() async {
    try {
      final state = await _libraryRepo.getQueueState();
      if (state.tracks.isNotEmpty) {
        _queue.clear();
        _queue.addAll(state.tracks);
        _unshuffledQueue = List.from(state.tracks);
        _currentIndex = state.currentIndex.clamp(0, _queue.length - 1);
        _pendingResumePosition =
            state.position > Duration.zero ? state.position : null;
        _syncQueueState();

        // Expose saved position immediately so UI shows real timestamp instead of 0:00
        if (state.position > Duration.zero) {
          playbackState.add(
            playbackState.value.copyWith(
              updatePosition: state.position,
              bufferedPosition: state.position,
            ),
          );
        }

        // Pre-seek without auto-playing for downloaded tracks
        if (currentTrack != null) {
          final downloadedFilePath =
              await _downloadRepo.getDownloadedFilePath(currentTrack!.id);
          if (downloadedFilePath != null) {
            await _player.setFilePath(
              downloadedFilePath,
              initialPosition: state.position,
            );
            _pendingResumePosition = null;
          }
        }
      }
    } catch (_) {}
  }

  Future<void> dispose() async {
    cancelSleepTimer();
    _saveQueueDebounceTimer?.cancel();
    await _playerStateSubscription?.cancel();
    await _playbackEventSubscription?.cancel();
    await _audioSessionSubscription?.cancel();
    await _crossfadePositionSubscription?.cancel();
    await _currentTrackSubject.close();
    await _tracksQueueSubject.close();
    await _repeatModeSubject.close();
    await _shuffleModeSubject.close();
    await _autoPlaySubject.close();
    await _sleepTimerRemainingSubject.close();
    await _sleepEndOfTrackSubject.close();
    await _crossfadeSecondsSubject.close();
    await _player.dispose();
  }
}
