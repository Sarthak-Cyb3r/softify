import 'dart:async';
import 'dart:convert';
import 'dart:io';

import '../../domain/entities/audio_quality_preset.dart';
import '../../domain/entities/stream_info.dart';
import '../../domain/entities/track.dart';
import '../../domain/ports/i_stream_resolver.dart';

/// Lossless FLAC stream resolver compatible with Monochrome Conductor v2,
/// Streamer, and Relay server APIs (https://github.com/monochrome-music/monochrome).
///
/// Respects server access controls: no anti-bot / Turnstile bypasses.
/// Add any unauthenticated / self-hosted Monochrome server via [setServers].
/// Wired #1 (above JioSaavn) in [HybridStreamResolver]; if no server is configured
/// or reachable, throws quickly so playback falls through to JioSaavn 320 kbps AAC.
class MonochromeStreamResolver implements IStreamResolver {
  static final List<String> _configuredServers = [];

  static void setServers(List<String> urls) {
    _configuredServers
      ..clear()
      ..addAll(urls
          .map((u) => u.trim().replaceAll(RegExp(r'/+$'), ''))
          .where((u) => u.startsWith('http://') || u.startsWith('https://')));
  }

  static List<String> get servers => List.unmodifiable(_configuredServers);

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

    for (final base in _configuredServers) {
      try {
        // 1. Try Conductor v2 API (/catalog/search/tracks -> /v2/play/{id})
        final conductor = await _tryConductor(base, query);
        if (conductor != null) return conductor;

        // 2. Try Streamer / Relay fallback (/search -> /s/{id}?q=flac)
        final relay = await _tryRelay(base, query);
        if (relay != null) return relay;
      } catch (_) {
        // Try next configured server
      }
    }
    throw const HttpException('Track not available in FLAC on configured Monochrome servers');
  }

  Future<StreamInfo?> _tryConductor(String base, String query) async {
    final searchUri = Uri.parse('$base/catalog/search/tracks?q=$query&limit=5');
    final searchJson = await _getJson(searchUri);
    if (searchJson == null) return null;

    final trackId = _extractFirstTrackId(searchJson);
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

  Future<StreamInfo?> _tryRelay(String base, String query) async {
    final searchUri = Uri.parse('$base/search?q=$query&n=5');
    final req = await _client.getUrl(searchUri).timeout(const Duration(milliseconds: 2200));
    req.headers.set('Accept', 'application/json');
    req.headers.set('User-Agent', 'Softify/5.0');
    req.headers.set('X-Relay-Client', 'relay/2');
    final resp = await req.close().timeout(const Duration(milliseconds: 2200));
    if (resp.statusCode != 200) return null;
    final body = await resp.transform(utf8.decoder).join();
    final json = jsonDecode(body);
    final trackId = _extractFirstTrackId(json);
    if (trackId == null) return null;

    return StreamInfo(
      url: Uri.parse('$base/s/${Uri.encodeComponent(trackId)}?q=flac'),
      container: 'flac',
      bitrate: 1411000,
      codec: 'flac',
      expiresAt: DateTime.now().add(const Duration(minutes: 25)),
      providerName: 'monochrome',
      headers: const {'User-Agent': 'Softify/5.0', 'X-Relay-Client': 'relay/2'},
    );
  }

  Future<dynamic> _getJson(Uri uri) async {
    final req = await _client.getUrl(uri).timeout(const Duration(milliseconds: 2200));
    req.headers.set('Accept', 'application/json');
    req.headers.set('User-Agent', 'Softify/5.0');
    final resp = await req.close().timeout(const Duration(milliseconds: 2200));
    if (resp.statusCode != 200) return null;
    final body = await resp.transform(utf8.decoder).join();
    return jsonDecode(body);
  }

  String? _extractFirstTrackId(dynamic data) {
    final list = switch (data) {
      final List l => l,
      final Map m when m['items'] is List => m['items'] as List,
      final Map m when m['tracks'] is List => m['tracks'] as List,
      final Map m when m['data'] is List => m['data'] as List,
      _ => const [],
    };
    if (list.isEmpty) return null;
    final first = list.first;
    if (first is Map && first['id'] != null) {
      return first['id'].toString();
    }
    return null;
  }

  String? _extractUrl(dynamic data) {
    if (data is! Map) return null;
    for (final key in const ['url', 'streamUrl', 'stream_url', 'audioUrl']) {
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
