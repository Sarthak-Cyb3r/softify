import 'dart:convert';
import 'dart:ffi';

import 'package:ffi/ffi.dart';

import '../../domain/entities/stream_info.dart';
import '../../domain/entities/track.dart';
import '../../domain/ports/i_lyrics_provider.dart';
import 'softify_rust_core.dart';

typedef _RecommendJsonNative = Pointer<Utf8> Function(
  Pointer<Void> handle,
  Pointer<Utf8> seedTrackJson,
  Pointer<Utf8> existingQueueJson,
  Uint32 limit,
);
typedef _RecommendJsonDart = Pointer<Utf8> Function(
  Pointer<Void> handle,
  Pointer<Utf8> seedTrackJson,
  Pointer<Utf8> existingQueueJson,
  int limit,
);

typedef _TrackJsonCallNative = Pointer<Utf8> Function(
  Pointer<Void> handle,
  Pointer<Utf8> trackJson,
);
typedef _TrackJsonCallDart = Pointer<Utf8> Function(
  Pointer<Void> handle,
  Pointer<Utf8> trackJson,
);

/// Thin FFI bridge to Rust-owned backend APIs in `crates/sfy-capi/src/backend_api.rs`:
/// autoplay recommendations, lyrics fetching, and stream resolution.
///
/// Degrades cleanly to `null` when `libsoftify_capi.so` is absent (e.g. pure-Dart test runners).
class RustBackendBridge {
  RustBackendBridge._();

  static final RustBackendBridge instance = RustBackendBridge._();

  bool _bound = false;
  _RecommendJsonDart? _recommendJson;
  _TrackJsonCallDart? _lyricsJson;
  _TrackJsonCallDart? _resolveStreamJson;

  bool get isReady {
    final core = SoftifyRustCore.instance;
    if (!core.isAvailable || core.library == null) return false;
    if (!_bound) {
      _bound = true;
      final dylib = core.library!;
      try {
        _recommendJson = dylib.lookupFunction<_RecommendJsonNative, _RecommendJsonDart>(
          'sfy_core_recommend_json',
        );
      } catch (_) {}
      try {
        _lyricsJson = dylib.lookupFunction<_TrackJsonCallNative, _TrackJsonCallDart>(
          'sfy_core_lyrics_json',
        );
      } catch (_) {}
      try {
        _resolveStreamJson =
            dylib.lookupFunction<_TrackJsonCallNative, _TrackJsonCallDart>(
          'sfy_core_resolve_stream_json',
        );
      } catch (_) {}
    }
    return _recommendJson != null || _lyricsJson != null || _resolveStreamJson != null;
  }

  static Map<String, dynamic> trackToMetaJson(Track t) {
    final provider = t.sourceId.startsWith('ytm_') || t.id.startsWith('ytm_')
        ? 'ytmusic'
        : (t.sourceId.startsWith('yt_') || t.id.startsWith('yt_') ? 'ytmusic' : 'jiosaavn');
    final rawId = t.sourceId
        .replaceFirst(RegExp(r'^(ytm_|yt_|saavn_|spotify_)'), '')
        .trim();
    final artists = t.artist
        .split(RegExp(r'[,&/]+'))
        .map((s) => s.trim())
        .where((s) => s.isNotEmpty)
        .map((name) => {'id': null, 'name': name})
        .toList();
    return {
      'provider': provider,
      'provider_track_id': rawId.isNotEmpty ? rawId : t.id,
      'title': t.title,
      'artists': artists,
      'album': t.album,
      'album_id': null,
      'duration_ms': t.duration > Duration.zero ? t.duration.inMilliseconds : null,
      'artwork_url': t.coverUrl,
      'explicit': false,
      'isrc': null,
    };
  }

  static Track? trackFromMetaJson(Map<String, dynamic> m) {
    final provider = (m['provider'] ?? 'jiosaavn').toString();
    final pid = (m['provider_track_id'] ?? '').toString().trim();
    final title = (m['title'] ?? '').toString().trim();
    if (pid.isEmpty || title.isEmpty) return null;
    final artistsList = (m['artists'] as List<dynamic>?)
            ?.map((a) => ((a as Map<String, dynamic>)['name'] ?? '').toString().trim())
            .where((s) => s.isNotEmpty)
            .toList() ??
        const <String>[];
    final prefix = provider == 'ytmusic' ? 'ytm_' : 'saavn_';
    final durMs = (m['duration_ms'] as num?)?.toInt() ?? 0;
    return Track(
      id: '$prefix$pid',
      sourceId: '$prefix$pid',
      title: title,
      artist: artistsList.isEmpty ? 'Unknown' : artistsList.join(', '),
      album: m['album'] as String?,
      duration: durMs > 0 ? Duration(milliseconds: durMs) : Duration.zero,
      coverUrl: m['artwork_url'] as String?,
      matchConfidence: 1.0,
    );
  }

  List<Track>? recommendTracks({
    required Track seed,
    required List<Track> existingQueue,
    int limit = 10,
  }) {
    if (!isReady || _recommendJson == null) return null;
    final core = SoftifyRustCore.instance;
    final seedPtr = jsonEncode(trackToMetaJson(seed)).toNativeUtf8();
    final queuePtr =
        jsonEncode(existingQueue.map(trackToMetaJson).toList()).toNativeUtf8();
    try {
      final resPtr = _recommendJson!(core.coreHandle, seedPtr, queuePtr, limit);
      if (resPtr == nullptr) return null;
      try {
        final raw = jsonDecode(resPtr.toDartString()) as List<dynamic>;
        final out = <Track>[];
        for (final item in raw) {
          if (item is Map<String, dynamic>) {
            final t = trackFromMetaJson(item);
            if (t != null) out.add(t);
          }
        }
        return out;
      } finally {
        core.freeNativeString(resPtr);
      }
    } catch (_) {
      return null;
    } finally {
      calloc.free(seedPtr);
      calloc.free(queuePtr);
    }
  }

  SyncedLyrics? fetchLyrics(Track track) {
    if (!isReady || _lyricsJson == null) return null;
    final core = SoftifyRustCore.instance;
    final ptr = jsonEncode(trackToMetaJson(track)).toNativeUtf8();
    try {
      final resPtr = _lyricsJson!(core.coreHandle, ptr);
      if (resPtr == nullptr) return null;
      try {
        final doc = jsonDecode(resPtr.toDartString()) as Map<String, dynamic>;
        final rawLines = (doc['lines'] as List<dynamic>?) ?? const [];
        final lines = <LyricLine>[];
        for (final l in rawLines) {
          if (l is! Map<String, dynamic>) continue;
          final tsMs = (l['timestamp_ms'] as num?)?.toInt();
          final text = (l['text'] ?? '').toString();
          if (tsMs != null && tsMs >= 0 && text.trim().isNotEmpty) {
            lines.add(LyricLine(timestamp: Duration(milliseconds: tsMs), text: text));
          }
        }
        final plain = (doc['plain_text'] as String?)?.trim();
        final syncedLrc = (doc['synced_lrc'] as String?)?.trim();
        final isSynced = syncedLrc != null && syncedLrc.isNotEmpty && lines.isNotEmpty;
        if (!isSynced && (plain == null || plain.isEmpty)) return null;
        return SyncedLyrics(
          trackId: track.id,
          lines: isSynced ? lines : const [],
          plainLyrics: plain,
          rawLrc: isSynced ? syncedLrc : null,
          syncType: isSynced ? 'LINE_SYNCED' : 'UNSYNCED',
          providerName: 'rust:${doc['source'] ?? 'sfy-lyrics'}',
        );
      } finally {
        core.freeNativeString(resPtr);
      }
    } catch (_) {
      return null;
    } finally {
      calloc.free(ptr);
    }
  }

  StreamInfo? resolveStream(Track track) {
    if (!isReady || _resolveStreamJson == null) return null;
    final core = SoftifyRustCore.instance;
    final ptr = jsonEncode(trackToMetaJson(track)).toNativeUtf8();
    try {
      final resPtr = _resolveStreamJson!(core.coreHandle, ptr);
      if (resPtr == nullptr) return null;
      try {
        final data = jsonDecode(resPtr.toDartString()) as Map<String, dynamic>;
        final urlStr = (data['url'] as String?)?.trim() ?? '';
        if (urlStr.isEmpty) return null;
        final hdrs = (data['headers'] as Map<String, dynamic>?)
            ?.map((k, v) => MapEntry(k, v.toString()));
        final kbps = (data['bitrate_kbps'] as num?)?.toInt() ?? 160;
        final container = (data['container'] as String?) ?? 'mp4';
        final codec = (data['codec'] as String?) ?? 'aac';
        return StreamInfo(
          url: Uri.parse(urlStr),
          container: container == 'mp4' ? 'm4a' : container,
          bitrate: kbps * 1000,
          codec: codec,
          expiresAt: DateTime.now().add(const Duration(hours: 4)),
          providerName: 'rust:${data['provider_id'] ?? 'router'}',
          headers: (hdrs != null && hdrs.isNotEmpty) ? hdrs : null,
        );
      } finally {
        core.freeNativeString(resPtr);
      }
    } catch (_) {
      return null;
    } finally {
      calloc.free(ptr);
    }
  }
}
