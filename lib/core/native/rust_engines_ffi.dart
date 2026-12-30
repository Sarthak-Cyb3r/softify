import 'dart:ffi';
import 'dart:io';

import 'package:ffi/ffi.dart';
import 'package:path/path.dart' as p;

typedef _ScoreNative = Float Function(
  Pointer<Utf8>, Pointer<Utf8>, Uint64, Pointer<Utf8>, Pointer<Utf8>,
  Pointer<Utf8>, Pointer<Utf8>, Uint64, Pointer<Utf8>, Pointer<Utf8>,
);
typedef _ScoreDart = double Function(
  Pointer<Utf8>, Pointer<Utf8>, int, Pointer<Utf8>, Pointer<Utf8>,
  Pointer<Utf8>, Pointer<Utf8>, int, Pointer<Utf8>, Pointer<Utf8>,
);

typedef _OrderNative = Pointer<Utf8> Function(Pointer<Utf8>);
typedef _OrderDart = Pointer<Utf8> Function(Pointer<Utf8>);

typedef _RecordNative = Int32 Function(Pointer<Utf8>, Bool, Uint64, Bool);
typedef _RecordDart = int Function(Pointer<Utf8>, bool, int, bool);

typedef _FreeStrNative = Void Function(Pointer<Utf8>);
typedef _FreeStrDart = void Function(Pointer<Utf8>);

typedef _CalibrateNative = Float Function(Float);
typedef _CalibrateDart = double Function(double);

/// Shared FFI handle to Softify's pure-Rust utility engines inside `libsoftify_capi.so`:
/// - `sfy_match_track_score` (`crates/sfy-domain/src/matcher.rs`)
/// - `sfy_client_health_order_json` / `sfy_client_health_record` (`crates/sfy-domain/src/client_health.rs`)
/// - `sfy_deepmix_calibrate_beat` (`crates/sfy-dsp/src/lib.rs`)
///
/// Degrades gracefully to `null` inside unit tests or platforms where `.so` isn't bundled.
class RustEnginesFfi {
  RustEnginesFfi._();
  static final RustEnginesFfi instance = RustEnginesFfi._();

  bool _loaded = false;
  _ScoreDart? scoreTrack;
  _OrderDart? orderClients;
  _RecordDart? recordClient;
  _FreeStrDart? freeString;
  _CalibrateDart? calibrateBeat;

  void ensureLoaded() {
    if (_loaded) return;
    _loaded = true;
    if (!Platform.isLinux && !Platform.isAndroid) return;

    final candidates = <String>[];
    if (Platform.isLinux) {
      final exeDir = p.dirname(Platform.resolvedExecutable);
      candidates.add(p.join(exeDir, 'lib', 'libsoftify_capi.so'));
      candidates.add(p.join(exeDir, 'libsoftify_capi.so'));
    }
    candidates.add('libsoftify_capi.so');

    for (final path in candidates) {
      try {
        final dylib = DynamicLibrary.open(path);
        try {
          scoreTrack = dylib.lookupFunction<_ScoreNative, _ScoreDart>(
            'sfy_match_track_score',
          );
        } catch (_) {}
        try {
          orderClients = dylib.lookupFunction<_OrderNative, _OrderDart>(
            'sfy_client_health_order_json',
          );
        } catch (_) {}
        try {
          recordClient = dylib.lookupFunction<_RecordNative, _RecordDart>(
            'sfy_client_health_record',
          );
        } catch (_) {}
        try {
          freeString = dylib.lookupFunction<_FreeStrNative, _FreeStrDart>(
            'sfy_audio_free_string',
          );
        } catch (_) {}
        try {
          calibrateBeat = dylib.lookupFunction<_CalibrateNative, _CalibrateDart>(
            'sfy_deepmix_calibrate_beat',
          );
        } catch (_) {}
        return;
      } catch (_) {}
    }
  }
}
