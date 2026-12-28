import 'dart:convert';
import 'dart:io';

/// Normalized result returned when resolving a music share link from Spotify,
/// Apple Music, Tidal, Deezer, SoundCloud, or YouTube Music.
class ResolvedMusicLink {
  final String title;
  final String artist;
  final String? thumbnailUrl;
  final String sourceUrl;
  final String? resolvedUrl;
  final String? platform;
  final String via; // 'kurl_isrc', 'kurl', 'odesli'
  final Map<String, String> platformLinks;

  const ResolvedMusicLink({
    required this.title,
    required this.artist,
    required this.sourceUrl,
    required this.via,
    this.thumbnailUrl,
    this.resolvedUrl,
    this.platform,
    this.platformLinks = const {},
  });

  String get searchQuery => '$artist $title'.trim();
}

/// Cross-platform music link resolver inspired by Kurl (https://github.com/johnshields/kurl)
/// and Redomi (https://github.com/acszo/Redomi).
///
/// - Uses a user-configured **self-hosted** Kurl server (`POST /api/kurl`) when provided
///   (respects Kurl's policy that `kurl-api.fromlost.com` is for Kurl's own apps only).
/// - Falls back to the public **Odesli / song.link** API (`api.song.link/v1-alpha.1/links`),
///   matching Redomi's architecture.
class KurlLinkResolver {
  static String? _selfHostedKurlBase;

  static void setKurlServer(String? baseUrl) {
    final cleaned = (baseUrl ?? '').trim().replaceAll(RegExp(r'/+$'), '');
    if (cleaned.startsWith('http://') || cleaned.startsWith('https://')) {
      _selfHostedKurlBase = cleaned;
    } else {
      _selfHostedKurlBase = null;
    }
  }

  static String? get kurlServer => _selfHostedKurlBase;

  static bool isSupportedMusicUrl(String raw) {
    final u = Uri.tryParse(raw.trim());
    if (u == null || !u.hasScheme) return false;
    final h = u.host.toLowerCase();
    return h.contains('spotify.com') ||
        h.contains('music.apple.com') ||
        h.contains('youtu.be') ||
        h.contains('youtube.com') ||
        h.contains('tidal.com') ||
        h.contains('deezer.com') ||
        h.contains('soundcloud.com') ||
        h.contains('jiosaavn.com') ||
        h.contains('song.link') ||
        h.contains('odesli.co');
  }

  final HttpClient _client;

  KurlLinkResolver({HttpClient? httpClient})
      : _client = httpClient ??
            (HttpClient()..connectionTimeout = const Duration(seconds: 4));

  Future<ResolvedMusicLink?> resolve(
    String shareUrl, {
    String targetPlatform = 'youtubeMusic',
  }) async {
    final url = shareUrl.trim();
    if (!isSupportedMusicUrl(url)) return null;

    // 1. Optional self-hosted Kurl instance (ISRC/UPC matching)
    final kurlBase = _selfHostedKurlBase;
    if (kurlBase != null) {
      final fromKurl = await _tryKurl(kurlBase, url, targetPlatform);
      if (fromKurl != null) return fromKurl;
    }

    // 2. Public Odesli / song.link API (Redomi-style zero-setup fallback)
    return _tryOdesli(url, targetPlatform);
  }

  Future<ResolvedMusicLink?> _tryKurl(
    String base,
    String url,
    String targetPlatform,
  ) async {
    try {
      final req = await _client
          .postUrl(Uri.parse('$base/api/kurl'))
          .timeout(const Duration(seconds: 4));
      req.headers.set('Content-Type', 'application/json');
      req.headers.set('Accept', 'application/json');
      req.headers.set('User-Agent', 'Softify/5.0');
      req.write(jsonEncode({'url': url, 'target_platform': targetPlatform}));
      final resp = await req.close().timeout(const Duration(seconds: 5));
      if (resp.statusCode != 200) {
        await resp.drain<void>();
        return null;
      }
      final body = await resp.transform(utf8.decoder).join();
      final json = jsonDecode(body);
      if (json is! Map || json['data'] is! Map) return null;
      final d = json['data'] as Map;
      final title = (d['title'] ?? '').toString().trim();
      final artist = (d['artist'] ?? '').toString().trim();
      if (title.isEmpty) return null;
      return ResolvedMusicLink(
        title: title,
        artist: artist,
        sourceUrl: url,
        resolvedUrl: d['resolved_url']?.toString(),
        platform: d['platform']?.toString(),
        via: (d['via']?.toString() == 'isrc') ? 'kurl_isrc' : 'kurl',
      );
    } catch (_) {
      return null;
    }
  }

  Future<ResolvedMusicLink?> _tryOdesli(
    String url,
    String targetPlatform,
  ) async {
    try {
      final uri = Uri.parse('https://api.song.link/v1-alpha.1/links').replace(
        queryParameters: {'url': url},
      );
      final req = await _client.getUrl(uri).timeout(const Duration(seconds: 5));
      req.headers.set('Accept', 'application/json');
      req.headers.set('User-Agent', 'Softify/5.0');
      final resp = await req.close().timeout(const Duration(seconds: 6));
      if (resp.statusCode != 200) {
        await resp.drain<void>();
        return null;
      }
      final body = await resp.transform(utf8.decoder).join();
      final json = jsonDecode(body);
      if (json is! Map) return null;

      String title = '';
      String artist = '';
      String? thumb;

      final entities = json['entitiesByUniqueId'];
      if (entities is Map && entities.isNotEmpty) {
        for (final entry in entities.values) {
          if (entry is! Map) continue;
          final t = (entry['title'] ?? '').toString().trim();
          final a = (entry['artistName'] ?? '').toString().trim();
          if (t.isNotEmpty && title.isEmpty) title = t;
          if (a.isNotEmpty && artist.isEmpty) artist = a;
          thumb ??= entry['thumbnailUrl']?.toString();
          if (title.isNotEmpty && artist.isNotEmpty && thumb != null) break;
        }
      }
      if (title.isEmpty) return null;

      final links = <String, String>{};
      final rawLinks = json['linksByPlatform'];
      if (rawLinks is Map) {
        for (final e in rawLinks.entries) {
          if (e.value is Map && e.value['url'] is String) {
            links[e.key.toString()] = e.value['url'] as String;
          }
        }
      }

      return ResolvedMusicLink(
        title: title,
        artist: artist,
        thumbnailUrl: thumb,
        sourceUrl: url,
        resolvedUrl: links[targetPlatform] ?? links['youtubeMusic'] ?? links['youtube'],
        platform: targetPlatform,
        via: 'odesli',
        platformLinks: links,
      );
    } catch (_) {
      return null;
    }
  }

  void close() => _client.close();
}
