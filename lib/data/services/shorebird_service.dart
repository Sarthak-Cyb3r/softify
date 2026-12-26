import 'dart:io';

import 'package:shorebird_code_push/shorebird_code_push.dart';

/// Thin, fail-safe wrapper around [ShorebirdUpdater] for Android/iOS OTA patches.
/// On Linux or debug builds (or before `shorebird init` sets a real `app_id`),
/// every operation safely becomes a no-op.
class ShorebirdService {
  final ShorebirdUpdater _updater;

  ShorebirdService({ShorebirdUpdater? updater})
      : _updater = updater ?? ShorebirdUpdater();

  bool get isSupportedPlatform => Platform.isAndroid || Platform.isIOS;

  bool get isAvailable {
    if (!isSupportedPlatform) return false;
    try {
      return _updater.isAvailable;
    } catch (_) {
      return false;
    }
  }

  Future<int?> readCurrentPatchNumber() async {
    if (!isAvailable) return null;
    try {
      final patch = await _updater.readCurrentPatch();
      return patch?.number;
    } catch (_) {
      return null;
    }
  }

  /// Checks for a Shorebird patch on [track] and downloads it in the background
  /// if outdated. Returns the resulting [UpdateStatus], or `null` if unavailable.
  Future<UpdateStatus?> checkAndDownloadUpdate({
    UpdateTrack track = UpdateTrack.stable,
  }) async {
    if (!isAvailable) return null;
    try {
      final status = await _updater.checkForUpdate(track: track);
      if (status == UpdateStatus.outdated) {
        await _updater.update(track: track);
        return UpdateStatus.restartRequired;
      }
      return status;
    } catch (_) {
      return null;
    }
  }
}
