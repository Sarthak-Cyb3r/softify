import 'dart:convert';
import 'dart:ffi';
import 'dart:io';

import 'package:ffi/ffi.dart';
import 'package:flutter/foundation.dart';
import 'package:path/path.dart' as p;

typedef _InitNative = Pointer<Void> Function(Pointer<Utf8> dataDir);
typedef _InitDart = Pointer<Void> Function(Pointer<Utf8> dataDir);

typedef _FreeNative = Void Function(Pointer<Void> handle);
typedef _FreeDart = void Function(Pointer<Void> handle);

typedef _FreeStringNative = Void Function(Pointer<Utf8> s);
typedef _FreeStringDart = void Function(Pointer<Utf8> s);

typedef _GetStateJsonNative = Pointer<Utf8> Function(Pointer<Void> handle);
typedef _GetStateJsonDart = Pointer<Utf8> Function(Pointer<Void> handle);

typedef _SearchJsonNative = Pointer<Utf8> Function(
  Pointer<Void> handle,
  Pointer<Utf8> query,
  Uint32 limit,
);
typedef _SearchJsonDart = Pointer<Utf8> Function(
  Pointer<Void> handle,
  Pointer<Utf8> query,
  int limit,
);

typedef _PlayTrackJsonNative = Int32 Function(
  Pointer<Void> handle,
  Pointer<Utf8> trackJson,
);
typedef _PlayTrackJsonDart = int Function(
  Pointer<Void> handle,
  Pointer<Utf8> trackJson,
);

typedef _SimpleCmdNative = Int32 Function(Pointer<Void> handle);
typedef _SimpleCmdDart = int Function(Pointer<Void> handle);

typedef _SeekNative = Int32 Function(Pointer<Void> handle, Uint64 positionMs);
typedef _SeekDart = int Function(Pointer<Void> handle, int positionMs);

typedef _SetEqEnabledNative = Int32 Function(
  Pointer<Void> handle,
  Bool enabled,
);
typedef _SetEqEnabledDart = int Function(Pointer<Void> handle, bool enabled);

typedef _SetEqBandsNative = Int32 Function(
  Pointer<Void> handle,
  Pointer<Float> gainsPtr,
  Size len,
  Float preampDb,
);
typedef _SetEqBandsDart = int Function(
  Pointer<Void> handle,
  Pointer<Float> gainsPtr,
  int len,
  double preampDb,
);

typedef _SetSpatialNative = Int32 Function(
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
typedef _SetSpatialDart = int Function(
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

typedef _SetVocalSepNative = Int32 Function(
  Pointer<Void> handle,
  Uint32 mode,
  Uint32 vocalLevelPct,
  Uint32 instrumentalLevelPct,
);
typedef _SetVocalSepDart = int Function(
  Pointer<Void> handle,
  int mode,
  int vocalLevelPct,
  int instrumentalLevelPct,
);

typedef _SetMixConfigNative = Int32 Function(
  Pointer<Void> handle,
  Bool gapless,
  Uint32 crossfadeMs,
);
typedef _SetMixConfigDart = int Function(
  Pointer<Void> handle,
  bool gapless,
  int crossfadeMs,
);

typedef _SetQualityModeNative = Int32 Function(
  Pointer<Void> handle,
  Pointer<Utf8> mode,
);
typedef _SetQualityModeDart = int Function(
  Pointer<Void> handle,
  Pointer<Utf8> mode,
);

/// Singleton `dart:ffi` bridge to `libsoftify_capi.so` (`crates/sfy-capi`).
///
/// Degrades gracefully (`isAvailable == false`) if the native library has not
/// yet been bundled in the current build so the Flutter UI never crashes.
class SoftifyRustCore {
  SoftifyRustCore._();

  static final SoftifyRustCore instance = SoftifyRustCore._();

  DynamicLibrary? _lib;
  Pointer<Void> _handle = nullptr;
  bool _loadAttempted = false;

  _InitDart? _init;
  _FreeDart? _free;
  _FreeStringDart? _freeString;
  _GetStateJsonDart? _getStateJson;
  _SearchJsonDart? _searchJson;
  _PlayTrackJsonDart? _playTrackJson;
  _SimpleCmdDart? _pause;
  _SimpleCmdDart? _resume;
  _SeekDart? _seek;
  _SimpleCmdDart? _next;
  _SimpleCmdDart? _prev;
  _SetEqEnabledDart? _setEqEnabled;
  _SetEqBandsDart? _setEqBands;
  _SetSpatialDart? _setSpatial;
  _SetVocalSepDart? _setVocalSep;
  _SetMixConfigDart? _setMixConfig;
  _SetQualityModeDart? _setQualityMode;

  bool get isAvailable => _handle != nullptr && _lib != null;

  DynamicLibrary? get library => _lib;
  Pointer<Void> get coreHandle => _handle;
  void freeNativeString(Pointer<Utf8> ptr) => _freeString?.call(ptr);

  bool get isLibraryLoaded {
    _ensureLibrary();
    return _lib != null;
  }

  void _ensureLibrary() {
    if (_loadAttempted) return;
    _loadAttempted = true;

    final candidates = <String>[];
    if (Platform.isLinux) {
      final exeDir = p.dirname(Platform.resolvedExecutable);
      candidates.add(p.join(exeDir, 'lib', 'libsoftify_capi.so'));
      candidates.add(p.join(exeDir, 'libsoftify_capi.so'));
      candidates.add('libsoftify_capi.so');
    } else if (Platform.isAndroid) {
      candidates.add('libsoftify_capi.so');
    } else {
      return;
    }

    for (final path in candidates) {
      try {
        final dylib = DynamicLibrary.open(path);
        _init = dylib.lookupFunction<_InitNative, _InitDart>('sfy_core_init');
        _free = dylib.lookupFunction<_FreeNative, _FreeDart>('sfy_core_free');
        _freeString =
            dylib.lookupFunction<_FreeStringNative, _FreeStringDart>(
          'sfy_core_free_string',
        );
        _getStateJson =
            dylib.lookupFunction<_GetStateJsonNative, _GetStateJsonDart>(
          'sfy_core_get_state_json',
        );
        _searchJson =
            dylib.lookupFunction<_SearchJsonNative, _SearchJsonDart>(
          'sfy_core_search_json',
        );
        _playTrackJson =
            dylib.lookupFunction<_PlayTrackJsonNative, _PlayTrackJsonDart>(
          'sfy_core_play_track_json',
        );
        _pause =
            dylib.lookupFunction<_SimpleCmdNative, _SimpleCmdDart>(
          'sfy_core_pause',
        );
        _resume =
            dylib.lookupFunction<_SimpleCmdNative, _SimpleCmdDart>(
          'sfy_core_resume',
        );
        _seek =
            dylib.lookupFunction<_SeekNative, _SeekDart>('sfy_core_seek');
        _next =
            dylib.lookupFunction<_SimpleCmdNative, _SimpleCmdDart>(
          'sfy_core_next',
        );
        _prev =
            dylib.lookupFunction<_SimpleCmdNative, _SimpleCmdDart>(
          'sfy_core_prev',
        );
        _setEqEnabled =
            dylib.lookupFunction<_SetEqEnabledNative, _SetEqEnabledDart>(
          'sfy_core_set_eq_enabled',
        );
        _setEqBands =
            dylib.lookupFunction<_SetEqBandsNative, _SetEqBandsDart>(
          'sfy_core_set_eq_bands',
        );
        _setSpatial =
            dylib.lookupFunction<_SetSpatialNative, _SetSpatialDart>(
          'sfy_core_set_spatial_config',
        );
        _setVocalSep =
            dylib.lookupFunction<_SetVocalSepNative, _SetVocalSepDart>(
          'sfy_core_set_vocal_separator',
        );
        _setMixConfig =
            dylib.lookupFunction<_SetMixConfigNative, _SetMixConfigDart>(
          'sfy_core_set_mix_config',
        );
        _setQualityMode =
            dylib.lookupFunction<_SetQualityModeNative, _SetQualityModeDart>(
          'sfy_core_set_quality_mode',
        );
        _lib = dylib;
        debugPrint('[SoftifyRustCore] Loaded native library from $path');
        return;
      } catch (_) {
        // Try next candidate path.
      }
    }
    debugPrint('[SoftifyRustCore] libsoftify_capi.so not found; using fallback');
  }

  bool init(String dataDir) {
    if (_handle != nullptr) return true;
    _ensureLibrary();
    final fn = _init;
    if (fn == null) return false;

    final dirPtr = dataDir.toNativeUtf8();
    try {
      final h = fn(dirPtr);
      if (h == nullptr) return false;
      _handle = h;
      return true;
    } finally {
      calloc.free(dirPtr);
    }
  }

  void dispose() {
    final fn = _free;
    if (_handle != nullptr && fn != null) {
      fn(_handle);
      _handle = nullptr;
    }
  }

  Map<String, dynamic>? getState() {
    final fn = _getStateJson;
    final freeStr = _freeString;
    if (!isAvailable || fn == null || freeStr == null) return null;
    final ptr = fn(_handle);
    if (ptr == nullptr) return null;
    try {
      return jsonDecode(ptr.toDartString()) as Map<String, dynamic>;
    } catch (_) {
      return null;
    } finally {
      freeStr(ptr);
    }
  }

  List<Map<String, dynamic>> search(String query, {int limit = 25}) {
    final fn = _searchJson;
    final freeStr = _freeString;
    if (!isAvailable || fn == null || freeStr == null) return const [];
    final qPtr = query.toNativeUtf8();
    try {
      final ptr = fn(_handle, qPtr, limit);
      if (ptr == nullptr) return const [];
      try {
        final decoded = jsonDecode(ptr.toDartString()) as List<dynamic>;
        return decoded.cast<Map<String, dynamic>>();
      } finally {
        freeStr(ptr);
      }
    } catch (_) {
      return const [];
    } finally {
      calloc.free(qPtr);
    }
  }

  bool playTrackJson(Map<String, dynamic> track) {
    final fn = _playTrackJson;
    if (!isAvailable || fn == null) return false;
    final jsonPtr = jsonEncode(track).toNativeUtf8();
    try {
      return fn(_handle, jsonPtr) == 0;
    } finally {
      calloc.free(jsonPtr);
    }
  }

  bool pause() => isAvailable && (_pause?.call(_handle) == 0);
  bool resume() => isAvailable && (_resume?.call(_handle) == 0);
  bool seek(int positionMs) =>
      isAvailable && (_seek?.call(_handle, positionMs.clamp(0, 1 << 50)) == 0);
  bool next() => isAvailable && (_next?.call(_handle) == 0);
  bool prev() => isAvailable && (_prev?.call(_handle) == 0);

  bool setEqEnabled(bool enabled) {
    final fn = _setEqEnabled;
    if (!isAvailable || fn == null) return false;
    return fn(_handle, enabled) == 0;
  }

  bool setEqBands(List<double> gainsDb, double preampDb) {
    final fn = _setEqBands;
    if (!isAvailable || fn == null) return false;
    final buf = calloc<Float>(gainsDb.length);
    try {
      for (var i = 0; i < gainsDb.length; i++) {
        buf[i] = gainsDb[i];
      }
      return fn(_handle, buf, gainsDb.length, preampDb) == 0;
    } finally {
      calloc.free(buf);
    }
  }

  bool setSpatialConfig({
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
    final fn = _setSpatial;
    if (!isAvailable || fn == null) return false;
    return fn(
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
        ) ==
        0;
  }

  bool setVocalSeparator({
    required int mode,
    required int vocalLevelPct,
    required int instrumentalLevelPct,
  }) {
    final fn = _setVocalSep;
    if (!isAvailable || fn == null) return false;
    return fn(
          _handle,
          mode.clamp(0, 3),
          vocalLevelPct.clamp(0, 150),
          instrumentalLevelPct.clamp(0, 150),
        ) ==
        0;
  }

  bool setMixConfig({required bool gapless, required int crossfadeMs}) {
    final fn = _setMixConfig;
    if (!isAvailable || fn == null) return false;
    return fn(_handle, gapless, crossfadeMs.clamp(0, 15000)) == 0;
  }

  bool setQualityMode(String mode) {
    final fn = _setQualityMode;
    if (!isAvailable || fn == null) return false;
    final ptr = mode.toNativeUtf8();
    try {
      return fn(_handle, ptr) == 0;
    } finally {
      calloc.free(ptr);
    }
  }
}
