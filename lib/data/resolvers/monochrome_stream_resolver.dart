import 'dart:async';
import 'dart:convert';
import 'dart:io';

import '../../domain/entities/audio_quality_preset.dart';
import '../../domain/entities/stream_info.dart';
import '../../domain/entities/track.dart';
import '../../domain/ports/i_stream_resolver.dart';
import '../../services/interop/redomi_track_matcher.dart';

enum MonochromeServerStatus {
  unknown,
  checking,
  reachable,
  authRequired,
  rateLimited,
  unreachable,
}

/// Lossless FLAC stream resolver compatible with all three Monochrome server kinds:
/// 1. Conductor v2 (`/catalog/search/tracks` -> `/v2/play/{id}?quality=lossless`)
/// 2. Streamer / HiFi API (`/search/?s=...` -> `/track/?id=...&quality=LOSSLESS`)
/// 3. Relay (`/search?q=...` -> `/s/{id}?q=flac`, supporting `X-Relay-Stream`)
///
/// Mirrors Mochy Music's user-configured `servers` list (no hardcoded gated servers,
/// no Cloudflare Turnstile / anti-bot bypasses). If no server is configured or a server
/// returns 401/403/429/error, skips quickly to JioSaavn 320 kbps AAC -> YT Music.
class MonochromeStreamResolver implements IStreamResolver {
  static final List<String> _configuredServers = [];
  static final Map<String, DateTime> _cooldownUntil = {};

  static void setServers(List<String> urls) {
    final cleaned = urls
        .map((u) => u.trim().replaceAll(RegExp(r'/+$'), ''))
        .where((u) => u.startsWith('http://') || u.startsWith('https://'))
        .toSet()
        .toList();
    _configuredServers
      ..clear()
      ..addAll(cleaned);
    _cooldownUntil.clear();
  }

  static List<String> get servers => List.unmodifiable(_configuredServers);

  /// Lightweight reachability probe for Audio Lab UI. Never bypasses auth or Turnstile.
  static Future<MonochromeServerStatus> probeServer(String rawUrl) async {
    final base = rawUrl.trim().replaceAll(RegExp(r'/+$'), '');
    if (!base.startsWith('http://') && !base.startsWith('https://')) {
      return MonochromeServerStatus.unreachable;
    }
    final client = HttpClient()..connectionTimeout = const Duration(milliseconds: 3000);
    try {
      for (final path in const [
        '/catalog/search/tracks?q=test&limit=1',
        '/search/?s=test',
        '/search?q=test&n=1',
      ]) {
        try {
          final req = await client
              .getUrl(Uri.parse('$base$path'))
              .timeout(const Duration(milliseconds: 3000));
          req.headers.set('Accept', 'application/json');
          req.headers.set('User-Agent', 'Softify/5.0');
          final resp = await req.close().timeout(const Duration(milliseconds: 3000));
          await resp.drain<void>();
          if (resp.statusCode == 200) return MonochromeServerStatus.reachable;
          if (resp.statusCode == 401 || resp.statusCode == 403) {
            return MonochromeServerStatus.authRequired;
          }
          if (resp.statusCode == 429) return MonochromeServerStatus.rateLimited;
        } catch (_) {}
      }
      return MonochromeServerStatus.unreachable;
    } finally {
      client.close(force: true);
    }
  }

  final HttpClient _client;

  MonochromeStreamResolver({HttpClient? client})
      : _client = client ??
            (HttpClient()..connectionTimeout = const Duration(milliseconds: 2200));

  @override
  Future<StreamInfo> resolve(
    Track track, {
    AudioQualityPreset quality = AudioQualityPreset.standard,
    bool forceFresh = false,
  }) async {
    if (_configuredServers.isEmpty) {
      throw const HttpException('No Monochrome FLAC server configured');
    }

    final query = Uri.encodeQueryComponent(
      '${track.artist.split(',').first.trim()} ${track.title}'.trim(),
    );

    final now = DateTime.now();
    for (final base in _configuredServers) {
      final cooldown = _cooldownUntil[base];
      if (cooldown != null && now.isBefore(cooldown)) continue;
      try {
        // 1. Conductor v2 API (/catalog/search/tracks -> /v2/play/{id})
        final conductor = await _tryConductor(base, query, track);
        if (conductor != null) {
          _cooldownUntil.remove(base);
          return conductor;
        }

        // 2. Streamer / HiFi API (/search/?s=... -> /track/?id=...&quality=LOSSLESS)
        final streamer = await _tryStreamer(base, query, track);
        if (streamer != null) {
          _cooldownUntil.remove(base);
          return streamer;
        }

        // 3. Relay API (/search?q=... -> /s/{id}?q=flac)
        final relay = await _tryRelay(base, query, track);
        if (relay != null) {
          _cooldownUntil.remove(base);
          return relay;
        }
      } catch (_) {
        _cooldownUntil[base] = now.add(const Duration(seconds: 45));
      }
    }
    throw const HttpException('Track not available in FLAC on configured Monochrome servers');
  }

  Future<StreamInfo?> _tryConductor(String base, String query, Track target) async {
    final searchUri = Uri.parse('$base/catalog/search/tracks?q=$query&limit=5');
    final searchJson = await _getJson(searchUri, base: base);
    if (searchJson == null) return null;

    final trackId = _extractBestTrackId(searchJson, target);
    if (trackId == null) return null;

    final playUri = Uri.parse('$base/v2/play/${Uri.encodeComponent(trackId)}?quality=lossless');
    final playJson = await _getJson(playUri);
    if (playJson == null) return null;

    final streamUrl = _extractUrl(playJson);
    if (streamUrl == null) return null;

    return StreamInfo(
      url: Uri.parse(streamUrl),
      container: 'flac',
      bitrate: 1411000,
      codec: 'flac',
      expiresAt: DateTime.now().add(const Duration(minutes: 25)),
      providerName: 'monochrome',
      headers: const {'User-Agent': 'Softify/5.0'},
    );
  }

  Future<StreamInfo?> _tryStreamer(String base, String query, Track target) async {
    final searchJson = await _getJson(Uri.parse('$base/search/?s=$query'), base: base);
    if (searchJson == null) return null;

    final trackId = _extractBestTrackId(searchJson, target);
    if (trackId == null) return null;

    final trackJson = await _getJson(
      Uri.parse('$base/track/?id=${Uri.encodeComponent(trackId)}&quality=LOSSLESS'),
      base: base,
    );
    if (trackJson == null) return null;

    final streamUrl = _extractStreamerUrl(trackJson);
    if (streamUrl == null) return null;

    return StreamInfo(
      url: Uri.parse(streamUrl),
      container: 'flac',
      bitrate: 1411000,
      codec: 'flac',
      expiresAt: DateTime.now().add(const Duration(minutes: 25)),
      providerName: 'monochrome',
      headers: const {'User-Agent': 'Softify/5.0'},
    );
  }

  Future<StreamInfo?> _tryRelay(String base, String query, Track target) async {
    final searchUri = Uri.parse('$base/search?q=$query&n=5');
    final req = await _client.getUrl(searchUri).timeout(const Duration(milliseconds: 2200));
    req.headers.set('Accept', 'application/json');
    req.headers.set('User-Agent', 'Softify/5.0');
    req.headers.set('X-Relay-Client', 'relay/2');
    final resp = await req.close().timeout(const Duration(milliseconds: 2200));
    if (resp.statusCode == 429 || resp.statusCode == 401 || resp.statusCode == 403) {
      _markCooldownFromStatus(base, resp);
      await resp.drain<void>();
      return null;
    }
    if (resp.statusCode != 200) {
      await resp.drain<void>();
      return null;
    }
    final body = await resp.transform(utf8.decoder).join();
    final json = jsonDecode(body);
    final trackId = _extractBestTrackId(json, target);
    if (trackId == null) return null;

    var streamUri = Uri.parse('$base/s/${Uri.encodeComponent(trackId)}?q=flac');
    try {
      final probeReq = await _client.getUrl(streamUri).timeout(const Duration(milliseconds: 2000));
      probeReq.headers.set('User-Agent', 'Softify/5.0');
      probeReq.headers.set('X-Relay-Client', 'relay/2');
      probeReq.headers.set('Range', 'bytes=0-0');
      final probeResp = await probeReq.close().timeout(const Duration(milliseconds: 2000));
      final forwarded = probeResp.headers.value('x-relay-stream');
      await probeResp.drain<void>();
      final origin = Uri.parse(base).origin;
      if (forwarded != null && forwarded.startsWith('$origin/')) {
        streamUri = Uri.parse(forwarded);
      }
    } catch (_) {}

    return StreamInfo(
      url: streamUri,
      container: 'flac',
      bitrate: 1411000,
      codec: 'flac',
      expiresAt: DateTime.now().add(const Duration(minutes: 25)),
      providerName: 'monochrome',
      headers: const {'User-Agent': 'Softify/5.0', 'X-Relay-Client': 'relay/2'},
    );
  }

  Future<dynamic> _getJson(Uri uri, {String? base}) async {
    final req = await _client.getUrl(uri).timeout(const Duration(milliseconds: 2200));
    req.headers.set('Accept', 'application/json');
    req.headers.set('User-Agent', 'Softify/5.0');
    final resp = await req.close().timeout(const Duration(milliseconds: 2200));
    if (resp.statusCode == 429 || resp.statusCode == 401 || resp.statusCode == 403) {
      if (base != null) _markCooldownFromStatus(base, resp);
      await resp.drain<void>();
      return null;
    }
    if (resp.statusCode != 200) {
      await resp.drain<void>();
      return null;
    }
    final body = await resp.transform(utf8.decoder).join();
    return jsonDecode(body);
  }

  void _markCooldownFromStatus(String base, HttpClientResponse resp) {
    if (resp.statusCode == 429) {
      final retrySec = int.tryParse(resp.headers.value('retry-after') ?? '') ?? 60;
      _cooldownUntil[base] = DateTime.now().add(Duration(seconds: retrySec.clamp(15, 300)));
    } else {
      // Auth/Turnstile required — do not spam or bypass; fall through to JioSaavn.
      _cooldownUntil[base] = DateTime.now().add(const Duration(minutes: 10));
    }
  }

  String? _extractBestTrackId(dynamic data, Track target) {
    final list = switch (data) {
      final List l => l,
      final Map m when m['items'] is List => m['items'] as List,
      final Map m when m['tracks'] is List => m['tracks'] as List,
      final Map m when m['data'] is List => m['data'] as List,
      final Map m when m['data'] is Map && m['data']['items'] is List => m['data']['items'] as List,
      final Map m when m['data'] is Map && m['data']['tracks'] is List => m['data']['tracks'] as List,
      _ => const [],
    };
    String? bestId;
    double bestScore = 0.0;
    for (final item in list) {
      if (item is! Map || item['id'] == null) continue;
      final title = (item['title'] ?? item['name'] ?? '').toString();
      final rawArtist = item['artist'];
      final artist = switch (rawArtist) {
        final String s => s,
        final Map m => (m['name'] ?? '').toString(),
        _ when item['artists'] is List => (item['artists'] as List)
            .map((a) => a is Map ? (a['name'] ?? '').toString() : a.toString())
            .where((s) => s.isNotEmpty)
            .join(', '),
        _ => '',
      };
      final rawDur = item['duration'] ?? item['duration_ms'];
      Duration? dur;
      if (rawDur is num) {
        dur = rawDur > 1000
            ? Duration(milliseconds: rawDur.round())
            : Duration(seconds: rawDur.round());
      }
      final s = RedomiTrackMatcher.scoreRaw(
        targetTitle: target.title,
        targetArtist: target.artist,
        targetDuration: target.duration,
        targetAlbum: target.album,
        candTitle: title,
        candArtist: artist,
        candDuration: dur,
        candIsrc: item['isrc']?.toString(),
      );
      if (s > bestScore) {
        bestScore = s;
        bestId = item['id'].toString();
      }
    }
    return bestScore >= 0.68 ? bestId : null;
  }

  String? _extractStreamerUrl(dynamic data) {
    final direct = _extractUrl(data);
    if (direct != null) return direct;
    if (data is Map && data['data'] is Map) {
      final inner = data['data'] as Map;
      final innerDirect = _extractUrl(inner);
      if (innerDirect != null) return innerDirect;
      final manifestB64 = inner['manifest'];
      if (manifestB64 is String && manifestB64.isNotEmpty) {
        try {
          final decoded = jsonDecode(utf8.decode(base64Decode(manifestB64)));
          if (decoded is Map && decoded['urls'] is List && (decoded['urls'] as List).isNotEmpty) {
            final first = (decoded['urls'] as List).first;
            if (first is String && (first.startsWith('http://') || first.startsWith('https://'))) {
              return first;
            }
          }
        } catch (_) {}
      }
    }
    if (data is List) {
      for (final item in data) {
        final u = _extractUrl(item);
        if (u != null) return u;
      }
    }
    return null;
  }

  String? _extractUrl(dynamic data) {
    if (data is! Map) return null;
    for (final key in const ['url', 'streamUrl', 'stream_url', 'audioUrl', 'OriginalTrackUrl']) {
      final v = data[key];
      if (v is String && (v.startsWith('http://') || v.startsWith('https://'))) {
        return v;
      }
    }
    return null;
  }

  @override
  Future<void> prefetch(
    Track track, {
    AudioQualityPreset quality = AudioQualityPreset.standard,
  }) async {}

  void close() {
    _client.close();
  }
}
