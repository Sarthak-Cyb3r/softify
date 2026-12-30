import 'dart:async';

import '../../domain/entities/audio_quality_preset.dart';
import '../../domain/entities/stream_info.dart';
import '../../domain/entities/track.dart';
import '../../domain/ports/i_stream_resolver.dart';
import '../../features/podcasts/data/podcast_rss_resolver.dart';
import 'monochrome_stream_resolver.dart';
import 'saavn_stream_resolver.dart';
import 'youtube_stream_resolver.dart';

class HybridStreamResolver implements IStreamResolver {
  final MonochromeStreamResolver _monochromeResolver;
  final SaavnStreamResolver _saavnResolver;
  final YoutubeStreamResolver _ytResolver;
  final PodcastRssResolver _podcastResolver;
  final Map<String, StreamInfo> _cache = {};
  final Map<String, Future<StreamInfo>> _inFlight = {};

  HybridStreamResolver({
    MonochromeStreamResolver? monochromeResolver,
    SaavnStreamResolver? saavnResolver,
    YoutubeStreamResolver? ytResolver,
    PodcastRssResolver? podcastResolver,
  })  : _monochromeResolver = monochromeResolver ?? MonochromeStreamResolver(),
        _saavnResolver = saavnResolver ?? SaavnStreamResolver(),
        _ytResolver = ytResolver ?? YoutubeStreamResolver(),
        _podcastResolver = podcastResolver ??
            PodcastRssResolver(ytResolver: ytResolver ?? YoutubeStreamResolver());

  PodcastRssResolver get podcastResolver => _podcastResolver;

  @override
  Future<StreamInfo> resolve(
    Track track, {
    AudioQualityPreset quality = AudioQualityPreset.standard,
    bool forceFresh = false,
  }) async {
    final cacheKey = '${track.id}_${track.sourceId}_${quality.name}';
    final idKey = '${track.id}_${quality.name}';

    if (!forceFresh) {
      if (_cache.containsKey(cacheKey) && !_cache[cacheKey]!.isExpired) {
        return _cache[cacheKey]!;
      }
      if (_cache.containsKey(idKey) && !_cache[idKey]!.isExpired) {
        return _cache[idKey]!;
      }
      if (_inFlight.containsKey(cacheKey)) {
        return await _inFlight[cacheKey]!;
      }
      if (_inFlight.containsKey(idKey)) {
        return await _inFlight[idKey]!;
      }
    }

    final future = _resolveInternal(track, quality: quality, forceFresh: forceFresh);
    _inFlight[cacheKey] = future;
    _inFlight[idKey] = future;

    try {
      final info = await future;
      if (_cache.length >= 100) {
        _cache.remove(_cache.keys.first);
      }
      _cache[cacheKey] = info;
      _cache[idKey] = info;
      return info;
    } finally {
      _inFlight.remove(cacheKey);
      _inFlight.remove(idKey);
    }
  }

  Future<StreamInfo> _resolveInternal(
    Track track, {
    required AudioQualityPreset quality,
    required bool forceFresh,
  }) async {
    // Podcast tracks route to PodcastRssResolver
    if (track.sourceId.startsWith('podcast_')) {
      return await _podcastResolver.resolve(
        track,
        quality: quality,
        forceFresh: forceFresh,
      );
    }

    // Priority #1: Monochrome Lossless FLAC (above JioSaavn when server(s) configured)
    if (MonochromeStreamResolver.servers.isNotEmpty) {
      try {
        return await _monochromeResolver.resolve(
          track,
          quality: quality,
          forceFresh: forceFresh,
        );
      } catch (_) {
        // Fall through cleanly to JioSaavn / YT Music
      }
    }

    // Direct YouTube / YouTube Music link tracks bypass Saavn to avoid wasted lookup
    if (track.sourceId.startsWith('yt_') ||
        track.sourceId.startsWith('ytm_') ||
        track.id.startsWith('ytm_')) {
      return await _ytResolver.resolve(
        track,
        quality: quality,
        forceFresh: forceFresh,
      );
    }

    // Priority #2: JioSaavn Studio Audio Master (320kbps / 160kbps CD-quality AAC).
    // Tight 3.2s timeout prevents manual song switching from stalling before YT fallback.
    try {
      return await _saavnResolver
          .resolve(
            track,
            quality: quality,
            forceFresh: forceFresh,
          )
          .timeout(const Duration(milliseconds: 3200));
    } catch (_) {
      // Secondary fallback: YouTube Explode with enhanced studio scoring
      return await _ytResolver.resolve(
        track,
        quality: quality,
        forceFresh: forceFresh,
      );
    }
  }

  @override
  Future<void> prefetch(
    Track track, {
    AudioQualityPreset quality = AudioQualityPreset.standard,
  }) async {
    try {
      await resolve(track, quality: quality, forceFresh: false);
    } catch (_) {}
  }

  void close() {
    _monochromeResolver.close();
    _ytResolver.close();
    _podcastResolver.close();
  }
}
