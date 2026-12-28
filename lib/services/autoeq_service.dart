import 'dart:convert';
import 'dart:io';

import 'package:path/path.dart' as p;
import 'package:path_provider/path_provider.dart';

/// A single measured headphone target from the official AutoEq database
/// (https://github.com/jaakkopasanen/AutoEq — inspired by Mochy Music's AutoEqRepository).
class AutoEqEntry {
  final String name;
  final String source;
  final String path;

  const AutoEqEntry({
    required this.name,
    required this.source,
    required this.path,
  });
}

/// Fetches, caches locally (7-day index TTL), searches 5,000+ real headphone
/// AutoEq profiles, and maps `ParametricEQ.txt` curves to Softify's 10-band EQ.
class AutoEqService {
  AutoEqService._();
  static final AutoEqService instance = AutoEqService._();

  static const _resultsBase =
      'https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results';
  static const _indexMaxAge = Duration(days: 7);
  static const _bandFreqs = <double>[
    31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000,
  ];

  final HttpClient _client = HttpClient()
    ..connectionTimeout = const Duration(seconds: 10);

  List<AutoEqEntry>? _cachedEntries;
  Future<List<AutoEqEntry>>? _inFlightIndex;

  Future<Directory> _cacheDir() async {
    final base = await getApplicationSupportDirectory();
    final dir = Directory(p.join(base.path, 'autoeq'));
    if (!await dir.exists()) await dir.create(recursive: true);
    return dir;
  }

  Future<List<AutoEqEntry>> loadIndex({bool refresh = false}) async {
    if (!refresh && _cachedEntries != null) return _cachedEntries!;
    if (_inFlightIndex != null) return _inFlightIndex!;
    _inFlightIndex = _loadIndexInternal(refresh: refresh);
    try {
      return await _inFlightIndex!;
    } finally {
      _inFlightIndex = null;
    }
  }

  Future<List<AutoEqEntry>> _loadIndexInternal({required bool refresh}) async {
    final dir = await _cacheDir();
    final file = File(p.join(dir.path, 'INDEX.md'));
    String? text;

    final exists = await file.exists();
    final stale = !exists ||
        DateTime.now().difference(await file.lastModified()) > _indexMaxAge;

    if (!refresh && exists && !stale) {
      text = await file.readAsString();
    } else {
      try {
        text = await _download('$_resultsBase/INDEX.md');
        await file.writeAsString(text);
      } catch (_) {
        if (exists) text = await file.readAsString();
      }
    }

    if (text == null || text.isEmpty) return const [];
    final entries = _parseIndex(text);
    _cachedEntries = entries;
    return entries;
  }

  List<AutoEqEntry> _parseIndex(String md) {
    final out = <AutoEqEntry>[];
    final lineRe = RegExp(r'^- \[([^\]]+)\]\(\./([^)]+)\)\s+by\s+(.+)$');
    for (final raw in md.split('\n')) {
      final line = raw.trim();
      final m = lineRe.firstMatch(line);
      if (m == null) continue;
      final name = m.group(1)!.trim();
      final decodedPath = Uri.decodeComponent(m.group(2)!.trim());
      final source = m.group(3)!.trim();
      out.add(AutoEqEntry(name: name, source: source, path: decodedPath));
    }
    return out;
  }

  Future<List<AutoEqEntry>> search(String query, {int limit = 30}) async {
    final all = await loadIndex();
    final q = query.trim().toLowerCase();
    if (q.isEmpty) return all.take(limit).toList();
    final tokens = q.split(RegExp(r'\s+')).where((t) => t.isNotEmpty).toList();
    final matches = all.where((e) {
      final name = e.name.toLowerCase();
      return tokens.every((t) => name.contains(t));
    }).toList();
    matches.sort((a, b) {
      final aStarts = a.name.toLowerCase().startsWith(q) ? 0 : 1;
      final bStarts = b.name.toLowerCase().startsWith(q) ? 0 : 1;
      if (aStarts != bStarts) return aStarts - bStarts;
      return a.name.compareTo(b.name);
    });
    return matches.take(limit).toList();
  }

  /// Fetches (and permanently caches) the headphone's `ParametricEQ.txt`,
  /// mapping its filter bands to Softify's 10-band graphic EQ (`31 Hz .. 16 kHz`).
  Future<List<double>?> fetch10BandCurve(AutoEqEntry entry) async {
    final dir = await _cacheDir();
    final cacheFile = File(p.join(dir.path, '${entry.path.hashCode.toUnsigned(32).toRadixString(16)}.txt'));
    String? txt;
    if (await cacheFile.exists() && await cacheFile.length() > 0) {
      txt = await cacheFile.readAsString();
    } else {
      try {
        final folder = entry.path.split('/').last;
        final encodedDir = entry.path.split('/').map(Uri.encodeComponent).join('/');
        final encodedFile = Uri.encodeComponent('$folder ParametricEQ.txt');
        txt = await _download('$_resultsBase/$encodedDir/$encodedFile');
        await cacheFile.writeAsString(txt);
      } catch (_) {
        return null;
      }
    }
    return _mapParametricTo10Band(txt);
  }

  List<double> _mapParametricTo10Band(String txt) {
    final gains = List<double>.filled(10, 0.0);
    final re = RegExp(
      r'Filter\s+\d+:\s+ON\s+(?:PK|LS|HS|LSC|HSC)\s+Fc\s+([\d.]+)\s+Hz\s+Gain\s+([-\d.]+)\s+dB',
      caseSensitive: false,
    );
    for (final m in re.allMatches(txt)) {
      final fc = double.tryParse(m.group(1) ?? '');
      final g = double.tryParse(m.group(2) ?? '');
      if (fc == null || g == null) continue;
      // Find nearest octave band in logarithmic frequency space
      var bestIdx = 0;
      var bestDist = double.infinity;
      for (var i = 0; i < _bandFreqs.length; i++) {
        final dist = (fc / _bandFreqs[i]).clamp(1e-6, 1e6);
        final logDist = (dist < 1.0 ? 1.0 / dist : dist);
        if (logDist < bestDist) {
          bestDist = logDist;
          bestIdx = i;
        }
      }
      gains[bestIdx] = (gains[bestIdx] + g).clamp(-12.0, 12.0);
    }
    return gains.map((v) => double.parse(v.toStringAsFixed(1))).toList();
  }

  Future<String> _download(String url) async {
    final req = await _client.getUrl(Uri.parse(url)).timeout(const Duration(seconds: 12));
    req.headers.set('User-Agent', 'Softify/5.0');
    final resp = await req.close().timeout(const Duration(seconds: 15));
    if (resp.statusCode != 200) {
      throw HttpException('AutoEq HTTP ${resp.statusCode}');
    }
    return resp.transform(utf8.decoder).join();
  }
}
