import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;
import 'package:path_provider/path_provider.dart';

import 'shorebird_service.dart';

/// Silent background updater service.
/// Uses Shorebird Code Push on Android/iOS when available, and checks
/// GitHub Releases (including pre-releases) for binary updates.
class AutoUpdateService {
  final http.Client _client;
  final ShorebirdService _shorebird;
  static const String _releasesEndpoint =
      'https://api.github.com/repos/Sarthak-Cyb3r/softify/releases?per_page=10';

  AutoUpdateService({http.Client? client, ShorebirdService? shorebird})
      : _client = client ?? http.Client(),
        _shorebird = shorebird ?? ShorebirdService();

  /// Silently checks for and downloads background updates.
  /// Runs fully headless without blocking the user interface.
  Future<void> runSilentBackgroundUpdateCheck() async {
    try {
      // On Android/iOS, prefer Shorebird OTA patches when configured.
      if (_shorebird.isAvailable) {
        await _shorebird.checkAndDownloadUpdate();
      }

      final res = await _client.get(
        Uri.parse(_releasesEndpoint),
        headers: {
          'Accept': 'application/vnd.github.v3+json',
          'User-Agent': 'Softify-AutoUpdater/1.0',
        },
      ).timeout(const Duration(seconds: 8));

      if (res.statusCode != 200) return;

      final list = jsonDecode(utf8.decode(res.bodyBytes)) as List<dynamic>;
      if (list.isEmpty) return;
      final data = list.first as Map<String, dynamic>;
      final assets = data['assets'] as List<dynamic>? ?? [];

      if (Platform.isLinux) {
        final linuxAsset = assets.firstWhere(
          (a) => (a['name'] as String? ?? '').endsWith('.tar.gz') ||
              (a['name'] as String? ?? '').contains('linux'),
          orElse: () => null,
        );
        if (linuxAsset != null) {
          final downloadUrl = linuxAsset['browser_download_url'] as String?;
          if (downloadUrl != null) {
            await _stageLinuxUpdate(downloadUrl);
          }
        }
      } else if (Platform.isAndroid) {
        final apkAsset = assets.firstWhere(
          (a) => (a['name'] as String? ?? '').endsWith('.apk'),
          orElse: () => null,
        );
        if (apkAsset != null) {
          final downloadUrl = apkAsset['browser_download_url'] as String?;
          if (downloadUrl != null) {
            await _stageAndroidUpdate(downloadUrl);
          }
        }
      }
    } catch (_) {
      // Headless fail-safe: never crash or bother the user
    }
  }

  static bool _isValidUpdateUrl(String url) {
    final uri = Uri.tryParse(url);
    if (uri == null || uri.scheme != 'https') return false;
    final host = uri.host.toLowerCase();
    return host == 'github.com' ||
        host.endsWith('.github.com') ||
        host == 'githubusercontent.com' ||
        host.endsWith('.githubusercontent.com');
  }

  Future<void> _stageLinuxUpdate(String url) async {
    if (!_isValidUpdateUrl(url)) return;
    try {
      final dir = await getApplicationSupportDirectory();
      final targetFile = File('${dir.path}/update_staged.bin');
      final res = await _client.get(Uri.parse(url)).timeout(const Duration(seconds: 45));
      if (res.statusCode == 200) {
        await targetFile.writeAsBytes(res.bodyBytes);
      }
    } catch (_) {}
  }

  Future<void> _stageAndroidUpdate(String url) async {
    if (!_isValidUpdateUrl(url)) return;
    try {
      final dir = await getTemporaryDirectory();
      final targetFile = File('${dir.path}/softify_update.apk');
      final res = await _client.get(Uri.parse(url)).timeout(const Duration(seconds: 60));
      if (res.statusCode == 200) {
        await targetFile.writeAsBytes(res.bodyBytes);
      }
    } catch (_) {}
  }
}
